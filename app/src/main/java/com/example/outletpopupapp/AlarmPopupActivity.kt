package com.example.outletpopupapp

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.IOException

class AlarmPopupActivity : Activity() {
    private var alarmId = 0L
    private var ringtone: Ringtone? = null
    private var legacyPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        alarmId = intent.getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, 0L)
        configureLockScreenWindow()
        showAlarmCard(intent.getStringExtra(AlarmReceiver.EXTRA_ALARM_TITLE).orEmpty())
        getSystemService(NotificationManager::class.java).cancel(alarmId.hashCode())
        startAlarmEffects()
    }

    private fun configureLockScreenWindow() {
        setFinishOnTouchOutside(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setBackgroundDrawableResource(android.R.color.transparent)
    }

    private fun showAlarmCard(title: String) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(30), dp(30), dp(30), dp(30))
            background = GradientDrawable().apply {
                setColor(Color.rgb(30, 30, 46))
                cornerRadius = dp(20).toFloat()
            }
            elevation = dp(12).toFloat()
        }
        card.addView(TextView(this).apply {
            text = "⏰ OUTLET ALARM"
            textSize = 14f
            setTextColor(Color.rgb(255, 107, 107))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        card.addView(TextView(this).apply {
            text = title.ifBlank { "Task Reminder" }
            textSize = 22f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 3
            setPadding(0, dp(12), 0, dp(24))
        })
        card.addView(Button(this).apply {
            text = "Stop Alarm"
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(230, 57, 70))
            setPadding(dp(30), dp(12), dp(30), dp(12))
            setOnClickListener { stopAlarmAndFinish() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        setContentView(card)

        window.setLayout(
            (resources.displayMetrics.widthPixels * 0.88f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT
        )
        window.setGravity(Gravity.CENTER)
    }

    private fun startAlarmEffects() {
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        val pattern = longArrayOf(0, 900, 450, 900)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            vibrator?.vibrate(pattern, 0)
        }

        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        if (uri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setVolume(1f)
                    isLooping = true
                    play()
                }
            } catch (exception: RuntimeException) {
                ringtone?.stop()
                ringtone = null
            }
        }
        if (uri != null && ringtone == null) {
            val player = MediaPlayer()
            try {
                player.setWakeMode(this, android.os.PowerManager.PARTIAL_WAKE_LOCK)
                player.setDataSource(this, uri)
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                player.setVolume(1f, 1f)
                player.isLooping = true
                player.prepare()
                player.start()
                legacyPlayer = player
            } catch (exception: IOException) {
                player.release()
                Toast.makeText(this, "Unable to play the alarm sound.", Toast.LENGTH_LONG).show()
            } catch (exception: RuntimeException) {
                player.release()
                Toast.makeText(this, "Unable to play the alarm sound.", Toast.LENGTH_LONG).show()
            }
        }
        if (uri == null) {
            Toast.makeText(this, "No alarm ringtone is configured.", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopAlarmAndFinish() {
        getSystemService(NotificationManager::class.java).cancel(alarmId.hashCode())
        ringtone?.stop()
        ringtone = null
        legacyPlayer?.run {
            if (isPlaying) stop()
            release()
        }
        legacyPlayer = null
        vibrator?.cancel()
        finish()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        // Keep the alarm active until the explicit Stop Alarm action is tapped.
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        ringtone?.stop()
        ringtone = null
        legacyPlayer?.run {
            if (isPlaying) stop()
            release()
        }
        legacyPlayer = null
        vibrator?.cancel()
        super.onDestroy()
    }
}
