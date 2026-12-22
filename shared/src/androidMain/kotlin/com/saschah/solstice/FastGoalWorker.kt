package com.saschah.solstice

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.saschah.solstice.shared.R
import java.util.concurrent.TimeUnit

/** WorkManager rather than an alarm: it survives a restart and needs no exact-alarm permission. */
class FastGoalWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val context = applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return Result.success()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Fasting goal", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0, context.packageManager.getLaunchIntentForPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(
            1,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Fasting goal reached")
                .setContentText("You've fasted for ${inputData.getInt(HOURS, 16)} hours.")
                .setContentIntent(open).setAutoCancel(true).build(),
        )
        return Result.success()
    }

    companion object {
        private const val CHANNEL = "fast"
        private const val HOURS = "hours"
        private const val WORK = "fast-goal"

        fun schedule(context: Context, atMs: Long?, hours: Int) {
            val work = WorkManager.getInstance(context)
            if (atMs == null) { work.cancelUniqueWork(WORK); return }
            work.enqueueUniqueWork(
                WORK, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<FastGoalWorker>()
                    .setInitialDelay(atMs - System.currentTimeMillis(), TimeUnit.MILLISECONDS)
                    .setInputData(workDataOf(HOURS to hours)).build(),
            )
        }
    }
}
