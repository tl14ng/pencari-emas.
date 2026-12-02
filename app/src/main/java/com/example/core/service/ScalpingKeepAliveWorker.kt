package com.example.core.service

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.repository.isTransientFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.TimeUnit

/**
 * Periodic + expedited recovery WorkManager watchdog ensuring 24/7 XAUUSD bot monitoring,
 * daily drawdown Risk Guard checks, and trade settlement across Android 15+ 6-hour dataSync FGS
 * quotas, Doze maintenance windows, process kills, and device reboots.
 */
class ScalpingKeepAliveWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (FirebaseApp.getApps(applicationContext).isEmpty()) {
            FirebaseApp.initializeApp(applicationContext)
        }
        if (FirebaseApp.getApps(applicationContext).isEmpty()) {
            Log.w(TAG, "FirebaseApp unavailable in WorkManager worker; skipping background sync pulse")
            return Result.success()
        }
        val uid = Firebase.auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            cancelAll(applicationContext)
            return Result.success()
        }

        return try {
            val outcome = ScalpingRuntimeManager.runBackgroundSyncPulse(applicationContext, uid)
            outcome.fold(
                onSuccess = { botActive ->
                    if (!botActive) {
                        cancelAll(applicationContext)
                    }
                    Result.success()
                },
                onFailure = { err ->
                    if (isTransientFirestoreError(err) && runAttemptCount < MAX_RETRIES) {
                        Log.w(TAG, "Transient sync error in WorkManager watchdog; scheduling retry", err)
                        Result.retry()
                    } else {
                        Log.e(TAG, "Background sync pulse failed in WorkManager watchdog", err)
                        Result.failure()
                    }
                }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.e(TAG, "Recovered unexpected error in WorkManager watchdog", t)
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val TAG = "ScalpingKeepAliveWorker"
        private const val MAX_RETRIES = 4
        const val UNIQUE_PERIODIC_NAME = "aurum_scalp_247_watchdog"
        const val UNIQUE_RECOVERY_NAME = "aurum_scalp_247_recovery"

        private val _isWatchdogScheduled = MutableStateFlow(false)
        val isWatchdogScheduled: StateFlow<Boolean> = _isWatchdogScheduled.asStateFlow()

        fun schedulePeriodic(context: Context) {
            runCatching {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

                val request = PeriodicWorkRequestBuilder<ScalpingKeepAliveWorker>(
                    15L, TimeUnit.MINUTES,
                    5L, TimeUnit.MINUTES
                )
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
                    .addTag(UNIQUE_PERIODIC_NAME)
                    .build()

                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    UNIQUE_PERIODIC_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
                _isWatchdogScheduled.value = true
            }.onFailure {
                Log.w(TAG, "Unable to schedule WorkManager periodic watchdog: ${it.message}")
            }
        }

        fun enqueueImmediateRecovery(context: Context) {
            runCatching {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

                val request = OneTimeWorkRequestBuilder<ScalpingKeepAliveWorker>()
                    .setConstraints(constraints)
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.SECONDS)
                    .addTag(UNIQUE_RECOVERY_NAME)
                    .build()

                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    UNIQUE_RECOVERY_NAME,
                    ExistingWorkPolicy.REPLACE,
                    request
                )
            }.onFailure {
                Log.w(TAG, "Unable to enqueue WorkManager immediate recovery: ${it.message}")
            }
        }

        fun cancelAll(context: Context) {
            _isWatchdogScheduled.value = false
            runCatching {
                val wm = WorkManager.getInstance(context.applicationContext)
                wm.cancelUniqueWork(UNIQUE_PERIODIC_NAME)
                wm.cancelUniqueWork(UNIQUE_RECOVERY_NAME)
            }.onFailure {
                Log.w(TAG, "Unable to cancel WorkManager watchdog: ${it.message}")
            }
        }
    }
}
