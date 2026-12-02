package com.example.core.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object TradeNotificationHelper {
    const val CHANNEL_TRADES = "aurum_trade_executions"
    const val CHANNEL_RISK = "aurum_risk_alerts"
    const val CHANNEL_REMINDERS = "aurum_daily_reminders"
    const val CHANNEL_SERVICE = "aurum_247_bot_service"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channels = listOf(
                NotificationChannel(
                    CHANNEL_TRADES,
                    "XAUUSD Trade Executions",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply { description = "Instant notifications when XAUUSD scalping orders execute." },
                NotificationChannel(
                    CHANNEL_RISK,
                    "Automated Risk Guard",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply { description = "Alerts when daily drawdown, spread guard, or kill switch triggers." },
                NotificationChannel(
                    CHANNEL_REMINDERS,
                    "Daily Strategy Review",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "Customizable daily reminders to audit performance and risk." },
                NotificationChannel(
                    CHANNEL_SERVICE,
                    "24/7 Bot Execution Service",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps XAUUSD monitoring and cloud risk guard running 24/7."
                    setShowBadge(false)
                }
            )
            channels.forEach { manager.createNotificationChannel(it) }
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun buildForegroundServiceNotification(
        context: Context,
        title: String,
        body: String,
        pauseLabel: String,
        pauseIntent: PendingIntent
    ): android.app.Notification {
        ensureChannels(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            40901,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_aurum)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(contentPendingIntent)
            .addAction(0, pauseLabel, pauseIntent)
            .build()
    }

    fun sendNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_aurum)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Permission revoked concurrently
        }
    }
}
