package com.sadashiv.cricscore.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

internal class PendingMatchSyncWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            if (FirebaseApp.getApps(applicationContext).isEmpty()) return Result.retry()
            val database = ScoreDatabase.get(applicationContext)
            val repository = CloudScoreRepository(
                FirebaseFirestore.getInstance(),
                FirebaseAuth.getInstance(),
                applicationContext,
                RoomScoreRepository(database.scores())
            )
            if (repository.syncPendingMatches()) Result.retry() else Result.success()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "pending-cloud-match-sync"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<PendingMatchSyncWorker>()
                .setConstraints(Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
