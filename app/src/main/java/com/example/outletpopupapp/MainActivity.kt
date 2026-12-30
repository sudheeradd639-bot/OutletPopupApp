package com.example.outletpopupapp

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams

class MainActivity : ComponentActivity(), PopupService.Host {
    private var popupService: PopupService? = null
    private var serviceBound = false
    private var isResumed = false
    private var pendingVoiceInput = false
    private var pendingFilePicker = false
    private var pendingSpecialAccessIntent: Intent? = null
    private val pendingAlarms = ArrayDeque<AlarmRequest>()
    private var waitingForSpecialAccess: SpecialAccess? = null
    private var waitingForNotificationPermission = false
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var waitingForVoicePermission = false
    private var voiceLanguage = "en-US"
    private var textToSpeech: TextToSpeech? = null
    private var textToSpeechReady = false
    private var pendingSpeech: Pair<String, String>? = null
    private var popupBinder: PopupService.LocalBinder? = null

    private val popupServiceConnection = object : android.content.ServiceConnection {
        override fun onServiceConnected(name: android.content.ComponentName?, binder: android.os.IBinder?) {
            val serviceBinder = binder as? PopupService.LocalBinder ?: return
            popupBinder = serviceBinder
            popupService = serviceBinder.service()
            popupService?.let { serviceBinder.setHost(this@MainActivity) }
        }

        override fun onServiceDisconnected(name: android.content.ComponentName?) {
            popupBinder = null
            popupService = null
        }
    }

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this)) {
            startPopupService()
        } else {
            Toast.makeText(this, "Allow display over other apps to use Nexora's popup.", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private val voiceInputLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val recognized = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (recognized != null) {
                val encoded = org.json.JSONObject.quote(recognized)
                popupService?.evaluateJavascript("window.onVoiceRecognized($encoded)")
            }
        }
    }

    private val microphonePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        waitingForVoicePermission = false
        if (granted) launchVoiceInput() else showBridgeMessage("Microphone permission is required for voice input.")
    }

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(
                this,
                "You can still select audio files individually.",
                Toast.LENGTH_LONG
            ).show()
        }
        if (filePathCallback != null) launchAudioFilePicker()
    }

    private val filePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        filePathCallback = null
        val selectedUris = if (result.resultCode == RESULT_OK && result.data != null) {
            FileChooserParams.parseResult(result.resultCode, result.data)
        } else {
            null
        }
        callback.onReceiveValue(selectedUris?.takeIf { it.isNotEmpty() })
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        waitingForNotificationPermission = false
        if (granted) {
            continueAlarmSetup()
        } else {
            failPendingAlarms("Allow notifications to show alarms on the lock screen.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureWindow()
        textToSpeech = TextToSpeech(this) { status ->
            textToSpeechReady = status == TextToSpeech.SUCCESS
            if (textToSpeechReady) {
                pendingSpeech?.let { (text, language) -> speak(text, language) }
                pendingSpeech = null
            }
        }
        if (Settings.canDrawOverlays(this)) {
            startPopupService()
        } else {
            setContentView(View(this))
            overlayPermissionLauncher.launch(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
    }

    private fun configureWindow() {
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setFormat(PixelFormat.TRANSLUCENT)
        window.decorView.setBackgroundColor(Color.TRANSPARENT)
        window.setLayout(1, 1)
    }

    override fun onResume() {
        super.onResume()
        isResumed = true
        pendingSpecialAccessIntent?.let {
            pendingSpecialAccessIntent = null
            startActivity(it)
            return
        }
        val access = waitingForSpecialAccess
        if (access != null) {
            waitingForSpecialAccess = null
            if (hasSpecialAccess(access)) {
                continueAlarmSetup()
            } else {
                failPendingAlarms("Alarm permission was not granted.")
            }
        }
        if (pendingAlarms.isNotEmpty() && waitingForSpecialAccess == null) {
            continueAlarmSetup()
        }
        if (pendingFilePicker) {
            pendingFilePicker = false
            val permission = audioReadPermission()
            if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
                launchAudioFilePicker()
            } else {
                audioPermissionLauncher.launch(permission)
            }
        }
        if (pendingVoiceInput) {
            pendingVoiceInput = false
            startVoiceInput(voiceLanguage)
        }
        if (!pendingFilePicker && !pendingVoiceInput && pendingSpecialAccessIntent == null &&
            popupService?.hasWindow() == false && Settings.canDrawOverlays(this)
        ) {
            popupService?.ensureWindow()
            moveTaskToBack(true)
        }
    }

    override fun onPause() {
        isResumed = false
        super.onPause()
    }

    private fun startPopupService() {
        val serviceIntent = Intent(this, PopupService::class.java)
        try {
            startService(serviceIntent)
            if (!serviceBound) {
                serviceBound = bindService(
                    serviceIntent,
                    popupServiceConnection,
                    Context.BIND_AUTO_CREATE
                )
            }
            moveTaskToBack(true)
        } catch (exception: RuntimeException) {
            Toast.makeText(
                this,
                "Unable to start Nexora's floating window: ${exception.message.orEmpty()}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun bringActivityToFront() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        } catch (exception: RuntimeException) {
            Toast.makeText(
                this,
                "Unable to open the requested Nexora feature: ${exception.message.orEmpty()}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun audioReadPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    private fun launchAudioFilePicker() {
        if (!isResumed) {
            pendingFilePicker = true
            bringActivityToFront()
            return
        }
        val contentIntent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "audio/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            filePickerLauncher.launch(
                Intent.createChooser(contentIntent, "Select audio files")
            )
        } catch (exception: RuntimeException) {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
            Toast.makeText(
                this,
                "Unable to open audio picker: ${exception.message.orEmpty()}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun launchVoiceInput() {
        if (!isResumed) {
            pendingVoiceInput = true
            bringActivityToFront()
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceLanguage)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak now")
        }
        try {
            voiceInputLauncher.launch(intent)
        } catch (exception: RuntimeException) {
            showBridgeMessage("Voice input is unavailable: ${exception.message.orEmpty()}")
        }
    }

    private fun speak(text: String, langCode: String) {
        val locale = Locale.forLanguageTag(langCode)
        val tts = textToSpeech ?: return
        val languageStatus = tts.setLanguage(locale)
        if (languageStatus == TextToSpeech.LANG_MISSING_DATA ||
            languageStatus == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            showBridgeMessage("Text-to-speech is not available for ${locale.displayLanguage}.")
            return
        }
        tts.setAudioAttributes(
            android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "outlet-speech")
    }

    private fun showBridgeMessage(message: String) {
        runOnUiThread {
            if (popupService != null && !isFinishing) {
                val encoded = org.json.JSONObject.quote(message)
                popupService?.evaluateJavascript("window.onBridgeMessage?.($encoded)")
            } else {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onShowFileChooser(callback: ValueCallback<Array<Uri>>?) {
        if (callback == null) return
        runOnUiThread {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = callback
            if (!isResumed) {
                pendingFilePicker = true
                bringActivityToFront()
                return@runOnUiThread
            }
            val permission = audioReadPermission()
            if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
                launchAudioFilePicker()
            } else {
                audioPermissionLauncher.launch(permission)
            }
        }
    }

    override fun scheduleAlarm(id: Long, title: String, triggerAtMillis: Long) {
        if (title.isBlank() || title.length > MAX_ALARM_TITLE_LENGTH ||
            triggerAtMillis <= System.currentTimeMillis()
        ) {
            runOnUiThread { reportAlarmResult("Choose a future alarm time and title.") }
            return
        }
        runOnUiThread {
            pendingAlarms.addLast(AlarmRequest(id, title, triggerAtMillis))
            if (isResumed) continueAlarmSetup() else bringActivityToFront()
        }
    }

    override fun cancelAlarm(id: Long) {
        runOnUiThread { AlarmScheduler.cancel(this, id) }
    }

    override fun startVoiceInput(language: String) {
        runOnUiThread {
            voiceLanguage = language.ifBlank { "en-US" }
            if (!isResumed) {
                pendingVoiceInput = true
                bringActivityToFront()
            } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                if (!waitingForVoicePermission) {
                    waitingForVoicePermission = true
                    microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            } else {
                launchVoiceInput()
            }
        }
    }

    override fun speakText(text: String, language: String) {
        if (text.isBlank()) return
        runOnUiThread {
            if (!textToSpeechReady) pendingSpeech = text.take(MAX_SPEECH_LENGTH) to language
            else speak(text.take(MAX_SPEECH_LENGTH), language)
        }
    }

    private fun continueAlarmSetup() {
        if (pendingAlarms.isEmpty() || waitingForSpecialAccess != null) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            if (waitingForNotificationPermission) return
            waitingForNotificationPermission = true
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            return
        }

        val notificationManager = getSystemService(NotificationManager::class.java)
        if (!notificationManager.areNotificationsEnabled()) {
            val settingsIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:$packageName"))
            }
            requestSpecialAccess(SpecialAccess.NOTIFICATIONS, settingsIntent)
            return
        }

        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !alarmManager.canScheduleExactAlarms()
        ) {
            requestSpecialAccess(
                SpecialAccess.EXACT_ALARM,
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                    .setData(Uri.parse("package:$packageName"))
            )
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            !notificationManager.canUseFullScreenIntent()
        ) {
            requestSpecialAccess(
                SpecialAccess.FULL_SCREEN_INTENT,
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                    .setData(Uri.parse("package:$packageName"))
            )
            return
        }

        val alarm = pendingAlarms.removeFirst()
        try {
            AlarmScheduler.schedule(this, alarm)
            reportAlarmResult("Alarm scheduled.")
        } catch (exception: SecurityException) {
            reportAlarmResult("Android denied exact alarm access.")
        } catch (exception: RuntimeException) {
            reportAlarmResult(
                "Could not schedule alarm: ${exception.message.orEmpty()}"
            )
        }
        continueAlarmSetup()
    }

    private fun requestSpecialAccess(access: SpecialAccess, intent: Intent) {
        waitingForSpecialAccess = access
        try {
            if (isResumed) {
                startActivity(intent)
            } else {
                pendingSpecialAccessIntent = intent
                bringActivityToFront()
            }
        } catch (exception: RuntimeException) {
            waitingForSpecialAccess = null
            failPendingAlarms("Could not open alarm permission settings: ${exception.message.orEmpty()}")
        }
    }

    private fun hasSpecialAccess(access: SpecialAccess): Boolean = when (access) {
        SpecialAccess.EXACT_ALARM -> {
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        }
        SpecialAccess.FULL_SCREEN_INTENT -> {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
                getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        }
        SpecialAccess.NOTIFICATIONS ->
            getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }

    private fun failPendingAlarms(message: String) {
        while (pendingAlarms.isNotEmpty()) {
            pendingAlarms.removeFirst()
            reportAlarmResult(message)
        }
    }

    private fun reportAlarmResult(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        if (serviceBound) {
            popupBinder?.setHost(null)
            unbindService(popupServiceConnection)
            serviceBound = false
        }
        popupBinder = null
        popupService = null
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        super.onDestroy()
    }

    private enum class SpecialAccess {
        EXACT_ALARM,
        FULL_SCREEN_INTENT,
        NOTIFICATIONS
    }

    companion object {
        private const val MAX_ALARM_TITLE_LENGTH = 120
        private const val MAX_SPEECH_LENGTH = 4000
    }
}

internal data class AlarmRequest(val id: Long, val title: String, val triggerAtMillis: Long)

internal object AlarmScheduler {
    fun schedule(context: Context, alarm: AlarmRequest) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val operation = alarmPendingIntent(context, alarm.id, alarm.title)
        val showIntent = PendingIntent.getActivity(
            context,
            alarm.id.hashCode(),
            Intent(context, MainActivity::class.java)
                .setData(Uri.parse("outlet://alarm/${alarm.id}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(alarm.triggerAtMillis, showIntent),
                operation
            )
        } catch (securityException: SecurityException) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        alarm.triggerAtMillis,
                        operation
                    )
                } else {
                    alarmManager.setExact(
                        AlarmManager.RTC_WAKEUP,
                        alarm.triggerAtMillis,
                        operation
                    )
                }
            } catch (fallbackException: SecurityException) {
                fallbackException.addSuppressed(securityException)
                throw fallbackException
            }
        }
    }

    fun cancel(context: Context, id: Long) {
        val operation = alarmPendingIntent(context, id, null)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(operation)
        operation.cancel()
    }

    private fun alarmPendingIntent(context: Context, id: Long, title: String?): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java)
            .setAction(AlarmReceiver.ACTION_ALARM)
            .setData(Uri.parse("outlet://alarm/$id"))
            .putExtra(AlarmReceiver.EXTRA_ALARM_ID, id)
        if (title != null) intent.putExtra(AlarmReceiver.EXTRA_ALARM_TITLE, title)
        return PendingIntent.getBroadcast(
            context,
            id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
