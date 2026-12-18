package com.sadashiv.cricscore

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sadashiv.cricscore.data.RoomScoreRepository
import com.sadashiv.cricscore.data.ScoreDatabase
import com.sadashiv.cricscore.data.CloudScoreRepository
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.sadashiv.cricscore.presentation.ScoreApp
import com.sadashiv.cricscore.presentation.ScoreViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val local = RoomScoreRepository(ScoreDatabase.get(this).scores(), applicationContext)
        val repository = if (FirebaseApp.getApps(this).isEmpty()) local
            else CloudScoreRepository(FirebaseFirestore.getInstance(), FirebaseAuth.getInstance(),
                applicationContext, local)
        val demo = if (repository === local) DemoMode.create() else null
        val factory = ScoreViewModel.Factory(repository, local, demo)
        setContent {
            val viewModel: ScoreViewModel = viewModel(factory = factory)
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Color(0xFF176B58),
                onPrimary = Color.White,
                secondary = Color(0xFF526B63),
                background = Color(0xFFF2F5F3),
                surface = Color(0xFFF9FBF9),
                surfaceVariant = Color(0xFFDEE8E2),
                surfaceContainerHigh = Color(0xFFE2E9E5),
                surfaceContainerHighest = Color(0xFFD8E2DC)
            )) {
                Surface(modifier = Modifier.fillMaxSize()) { ScoreApp(viewModel) }
            }
        }
    }
}
