package com.fityatra.app.health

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
import androidx.work.*
import com.fityatra.app.FitYatraApp
import com.fityatra.app.MainActivity
import com.fityatra.app.data.entities.AdjustmentStatus
import com.fityatra.app.data.entities.DailyReadiness
import java.util.concurrent.TimeUnit

/**
 * Runs hourly. Once last night's sleep has ended and synced, it scores the morning, asks the AI for a
 * plan adjustment and posts a notification. Later runs that day do nothing.
 * Needs Health Connect's background-read permission; without it the score is calculated when the app opens.
 */
class ReadinessWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as FitYatraApp).container
        if (!c.health.canReadInBackground()) return Result.success()
        val outcome = runCatching { c.readiness.refreshToday() }.getOrNull()
        if (outcome is ReadinessOutcome.Ready && outcome.fresh && outcome.row.score != null) {
            ReadinessNotifier.notify(applicationContext, outcome.row)
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "daily_readiness"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<ReadinessWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

object ReadinessNotifier {
    private const val CHANNEL = "readiness"

    fun notify(context: Context, row: DailyReadiness) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Morning readiness", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Your readiness score after you wake up"
        })
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = when (row.adjustmentStatus) {
            AdjustmentStatus.SUGGESTED -> "${row.advice} Tap to review today's suggested changes."
            else -> row.advice
        }
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_today)
            .setContentTitle("Readiness ${row.score}/10 · ${row.label}")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(1001, n) }
    }
}
