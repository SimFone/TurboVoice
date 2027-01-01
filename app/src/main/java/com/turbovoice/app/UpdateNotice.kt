package com.turbovoice.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import java.util.concurrent.atomic.AtomicBoolean

/** The "update ready" notification, with a reminder each week until the update is installed. */
object UpdateNotice {
    private const val CHANNEL = "updates"
    private const val NOTIFICATION_ID = 1
    private const val REMIND_EVERY_MS = 7L * 24 * 60 * 60 * 1000

    fun showIfDue(context: Context) {
        val release = ProvisioningSettings.getAvailableUpdate(context) ?: return
        val now = System.currentTimeMillis()
        // A time in the future means the clock was turned back; remind anyway.
        if (now - ProvisioningSettings.getLastUpdateNoticeAt(context) in 0 until REMIND_EVERY_MS) return
        ProvisioningSettings.setLastUpdateNoticeAt(context, now)

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, UpdateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags
        )
        // Without the notification permission (Android 13+) this does nothing; the Update button
        // on the main screen is still there.
        manager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_mic)
                .setContentTitle(context.getString(R.string.update_notice_title))
                .setContentText(context.getString(R.string.update_notice_text, release.versionName))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
    }

    /** Takes the notification away once there is nothing newer to install. */
    fun clearIfDone(context: Context) {
        if (ProvisioningSettings.getAvailableUpdate(context) != null) return
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
    }
}

/** Runs about once a day, with or without accessibility: looks for an update when the weekly
 *  check is due, and shows the notification when a reminder is. */
class UpdateJob : JobService() {
    private val stopped = AtomicBoolean(false)

    override fun onStartJob(params: JobParameters): Boolean {
        stopped.set(false)
        Thread {
            try {
                if (UpdateChecker.isCheckDue(this)) UpdateChecker.check(this)
            } catch (e: Exception) {
                Log.i(TAG, "update check failed: ${e.javaClass.simpleName}") // tried again in a day
            }
            try {
                UpdateNotice.showIfDue(this)
            } catch (e: Exception) {
                Log.w(TAG, "couldn't show the update notification", e)
            }
            if (!stopped.get()) jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        stopped.set(true)
        return false
    }

    companion object {
        private const val TAG = "TurboVoiceUpdate"
        private const val JOB_ID = 1
        private const val DAY_MS = 24L * 60 * 60 * 1000

        /** Starts the daily job unless it's already set (setting it again restarts its clock). */
        fun schedule(context: Context) {
            try {
                val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
                if (scheduler.allPendingJobs.any { it.id == JOB_ID }) return
                scheduler.schedule(
                    JobInfo.Builder(JOB_ID, ComponentName(context, UpdateJob::class.java))
                        .setPeriodic(DAY_MS)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPersisted(true)
                        .build()
                )
            } catch (e: Exception) {
                Log.w(TAG, "couldn't schedule update checks", e)
            }
        }
    }
}
