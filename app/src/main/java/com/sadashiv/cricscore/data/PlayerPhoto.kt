package com.sadashiv.cricscore.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Size
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

internal object PlayerPhoto {
    private const val MAX_EDGE = 1024

    fun decode(context: Context, uri: Uri): Bitmap {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = if (uri.scheme == "file") ImageDecoder.createSource(File(checkNotNull(uri.path)))
                else ImageDecoder.createSource(resolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val size = fit(info.size.width, info.size.height)
                decoder.setTargetSize(size.width, size.height)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        fun open() = checkNotNull(resolver.openInputStream(uri)) { "Could not open the selected photo." }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        check(bounds.outWidth > 0 && bounds.outHeight > 0) { "The selected file is not a supported image." }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_EDGE) sample *= 2
        return checkNotNull(open().use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }) { "Could not decode the selected photo." }
    }

    fun jpeg(context: Context, uri: Uri): ByteArray {
        val bitmap = decode(context, uri)
        try {
            val output = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output)) { "Could not prepare the selected photo." }
            return output.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private fun fit(width: Int, height: Int): Size {
        val scale = (MAX_EDGE.toDouble() / maxOf(width, height)).coerceAtMost(1.0)
        return Size((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
    }
}
