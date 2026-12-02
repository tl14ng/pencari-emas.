package com.example.core.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.core.i18n.stringsFor
import com.example.core.notifications.TradeNotificationHelper
import com.example.data.model.AppLanguage
import com.example.data.model.BotConfig
import com.example.data.repository.TradingRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

class ScalpingBotForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var notificationUpdateJob: Job? = null
    private var lastNotificationBody: String = ""

    override fun onCreate() {
        super.onCreate()
        TradeNotificationHelper.ensureChannels(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Call startForeground immediately to satisfy Android's 5-second FGS start SLA
        val initialStrings = stringsFor(ScalpingRuntimeManager.currentLanguage)
        startForegroundSafe(
            title = initialStrings.serviceRunningTitle,
            body = "XAUUSD • Cloud Sync & Risk Guard",
            pauseLabel = initialStrings.pauseBotNotifAction
        )

        if (intent?.action == ACTION_PAUSE_BOT) {
            pauseBotFromNotification()
            return START_NOT_STICKY
        }

        val uid = Firebase.auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        ScalpingRuntimeManager.ensureSession(applicationContext, uid)
        ScalpingRuntimeManager.setForegroundServiceActive(true)
        startNotificationUpdater(uid)
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "dataSync foreground service timeout reached (startId=$startId, type=$fgsType); handing off to WorkManager 24/7 watchdog.")
        val strings = stringsFor(ScalpingRuntimeManager.currentLanguage)
        ScalpingKeepAliveWorker.schedulePeriodic(applicationContext)
        ScalpingKeepAliveWorker.enqueueImmediateRecovery(applicationContext)
        TradeNotificationHelper.sendNotification(
            context = applicationContext,
            channelId = TradeNotificationHelper.CHANNEL_REMINDERS,
            notificationId = TIMEOUT_NOTIFICATION_ID,
            title = strings.fgsTimeoutTitle,
            body = strings.fgsTimeoutBody
        )
        stopServiceCleanly()
        super.onTimeout(startId, fgsType)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val botRunning = ScalpingRuntimeManager.latestConfig.value?.botRunning == true
        if (botRunning) {
            ScalpingKeepAliveWorker.schedulePeriodic(applicationContext)
            ScalpingKeepAliveWorker.enqueueImmediateRecovery(applicationContext)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        notificationUpdateJob?.cancel()
        notificationUpdateJob = null
        ScalpingRuntimeManager.setForegroundServiceActive(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundSafe(title: String, body: String, pauseLabel: String) {
        val pauseIntent = Intent(this, ScalpingBotForegroundService::class.java).apply {
            action = ACTION_PAUSE_BOT
        }
        val pausePendingIntent = PendingIntent.getService(
            this,
            40902,
            pauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = TradeNotificationHelper.buildForegroundServiceNotification(
            context = this,
            title = title,
            body = body,
            pauseLabel = pauseLabel,
            pauseIntent = pausePendingIntent
        )
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        } catch (e: Exception) {
            Log.e(TAG, "Unable to enter foreground mode cleanly", e)
            stopSelf()
        }
    }

    private fun startNotificationUpdater(uid: String) {
        notificationUpdateJob?.cancel()
        notificationUpdateJob = serviceScope.launch {
            while (isActive) {
                try {
                    val currentUser = Firebase.auth.currentUser
                    val cfg = ScalpingRuntimeManager.latestConfig.value
                    if (currentUser?.uid != uid || (cfg != null && !cfg.botRunning)) {
                        stopServiceCleanly()
                        break
                    }
                    val quote = ScalpingRuntimeManager.marketFeed.value.quote
                    val openCount = ScalpingRuntimeManager.activePositions.value.size
                    val strings = stringsFor(ScalpingRuntimeManager.currentLanguage)
                    val dir = when (cfg?.tradeDirection) {
                        "LONG_ONLY" -> "LONG"
                        "SHORT_ONLY" -> "SHORT"
                        else -> "L/S"
                    }
                    val body = String.format(
                        Locale.US,
                        "XAUUSD %.2f • Spread %.1fp • %s • %d aktif",
                        quote.bid,
                        quote.spreadPips,
                        dir,
                        openCount
                    )
                    if (body != lastNotificationBody) {
                        lastNotificationBody = body
                        val pauseIntent = Intent(this@ScalpingBotForegroundService, ScalpingBotForegroundService::class.java).apply {
                            action = ACTION_PAUSE_BOT
                        }
                        val pausePending = PendingIntent.getService(
                            this@ScalpingBotForegroundService,
                            40902,
                            pauseIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        val notification = TradeNotificationHelper.buildForegroundServiceNotification(
                            context = this@ScalpingBotForegroundService,
                            title = strings.serviceRunningTitle,
                            body = body,
                            pauseLabel = strings.pauseBotNotifAction,
                            pauseIntent = pausePending
                        )
                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        nm.notify(NOTIFICATION_ID, notification)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.w(TAG, "Notification update skipped", t)
                }
                delay(15_000L)
            }
        }
    }

    private fun pauseBotFromNotification() {
        val uid = Firebase.auth.currentUser?.uid
        val cfg = ScalpingRuntimeManager.latestConfig.value ?: BotConfig(userId = uid.orEmpty())
        serviceScope.launch {
            if (!uid.isNullOrBlank()) {
                runCatching {
                    TradingRepository(applicationContext).saveBotConfig(cfg.copy(botRunning = false))
                }.onFailure { Log.w(TAG, "Failed to sync pause from notification", it) }
            }
            stopServiceCleanly()
        }
    }

    private fun stopServiceCleanly() {
        ScalpingRuntimeManager.setForegroundServiceActive(false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val TAG = "ScalpingBotFgs"
        private const val NOTIFICATION_ID = 77247
        private const val TIMEOUT_NOTIFICATION_ID = 77248
        const val ACTION_START_OR_SYNC = "com.example.action.START_247_BOT"
        const val ACTION_PAUSE_BOT = "com.example.action.PAUSE_247_BOT"

        fun syncServiceState(context: Context, shouldRun: Boolean) {
            val appCtx = context.applicationContext
            if (shouldRun) {
                ScalpingKeepAliveWorker.schedulePeriodic(appCtx)
                val intent = Intent(appCtx, ScalpingBotForegroundService::class.java).apply {
                    action = ACTION_START_OR_SYNC
                }
                try {
                    ContextCompat.startForegroundService(appCtx, intent)
                } catch (e: Exception) {
                    // Android 12+/15+ throws ForegroundServiceStartNotAllowedException when background-restricted or after 6h quota;
                    // WorkManager periodic watchdog keeps cloud sync & risk guard running safely in the background.
                    Log.w(TAG, "Foreground service start deferred (background/quota restriction); WorkManager watchdog active: ${e.message}")
                }
            } else {
                stop(appCtx)
            }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            ScalpingRuntimeManager.setForegroundServiceActive(false)
            ScalpingKeepAliveWorker.cancelAll(appCtx)
            runCatching {
                appCtx.stopService(Intent(appCtx, ScalpingBotForegroundService::class.java))
            }
        }
    }
}
