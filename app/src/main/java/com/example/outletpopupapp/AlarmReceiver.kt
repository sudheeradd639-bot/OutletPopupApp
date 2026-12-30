package com.example.outletpopupapp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.util.Log

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ALARM) return

        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, 0L)
        val title = intent.getStringExtra(EXTRA_ALARM_TITLE).orEmpty().ifBlank { "Nexora alarm" }
        @Suppress("DEPRECATION")
        val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "OutletApp::AlarmWakeLock"
            )
        wakeLock.acquire(WAKE_LOCK_TIMEOUT_MILLIS)
        try {
            val activityIntent = Intent(context, AlarmPopupActivity::class.java)
                .setAction(ACTION_ALARM)
                .setData(Uri.parse("outlet://alarm/$alarmId"))
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .putExtra(EXTRA_ALARM_TITLE, title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val activityPendingIntent = PendingIntent.getActivity(
                context,
                alarmId.hashCode(),
                activityIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            showAlarmNotification(context, alarmId, title, activityPendingIntent)
            try {
                context.startActivity(activityIntent)
            } catch (exception: RuntimeException) {
                Log.w(TAG, "Direct alarm activity launch blocked; full-screen notification remains", exception)
            }
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    private fun showAlarmNotification(
        context: Context,
        alarmId: Long,
        title: String,
        activityPendingIntent: PendingIntent
    ) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Alarms",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Scheduled Nexora alarms"
                enableLights(true)
                lightColor = Color.RED
                enableVibration(false)
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(channel)
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        val notification = builder
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText("Tap to stop the alarm")
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setPriority(Notification.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(activityPendingIntent)
            .setFullScreenIntent(activityPendingIntent, true)
            .build()

        manager.notify(alarmId.hashCode(), notification)
    }

    companion object {
        const val ACTION_ALARM = "com.example.outletpopupapp.ACTION_ALARM"
        const val EXTRA_ALARM_ID = "com.example.outletpopupapp.EXTRA_ALARM_ID"
        const val EXTRA_ALARM_TITLE = "com.example.outletpopupapp.EXTRA_ALARM_TITLE"
        const val CHANNEL_ID = "outlet_alarms"
        private const val TAG = "OutletAlarmReceiver"
        private const val WAKE_LOCK_TIMEOUT_MILLIS = 10_000L
    }
}
