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
import android.graphics.drawable.GradientDrawable
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.max
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams

class MainActivity : ComponentActivity() {
    private lateinit var panel: LinearLayout
    private lateinit var webView: WebView
    private lateinit var resizeHandle: TextView
    private lateinit var windowManager: WindowManager
    private lateinit var overlayParams: WindowManager.LayoutParams
    private var isMinimized = false
    private var isMaximized = false

    private var windowWidth = 0
    private var windowHeight = 0
    private var windowX = 0
    private var windowY = 0
    private var expandedHeight = 0
    private var restoreWidth = 0
    private var restoreHeight = 0
    private var restoreX = 0
    private var restoreY = 0
    private val pendingAlarms = ArrayDeque<AlarmRequest>()
    private var waitingForSpecialAccess: SpecialAccess? = null
    private var waitingForNotificationPermission = false
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var waitingForVoicePermission = false
    private var voiceLanguage = "en-US"
    private var textToSpeech: TextToSpeech? = null
    private var textToSpeechReady = false
    private var pendingSpeech: Pair<String, String>? = null

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this)) {
            createWindowContent()
            applyWindowBounds()
            moveTaskToBack(true)
        } else {
            Toast.makeText(this, "Allow display over other apps to use Outlet's popup.", Toast.LENGTH_LONG).show()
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
                webView.evaluateJavascript("window.onVoiceRecognized($encoded)", null)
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

    private val screenWidth: Int
        get() = resources.displayMetrics.widthPixels
    private val screenHeight: Int
        get() = resources.displayMetrics.heightPixels

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        configureWindow()
        textToSpeech = TextToSpeech(this) { status ->
            textToSpeechReady = status == TextToSpeech.SUCCESS
            if (textToSpeechReady) {
                pendingSpeech?.let { (text, language) -> speak(text, language) }
                pendingSpeech = null
            }
        }
        if (Settings.canDrawOverlays(this)) {
            createWindowContent()
            applyWindowBounds()
            moveTaskToBack(true)
        } else {
            setContentView(View(this))
            overlayPermissionLauncher.launch(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
    }

    override fun onResume() {
        super.onResume()
        val access = waitingForSpecialAccess ?: return
        waitingForSpecialAccess = null
        if (hasSpecialAccess(access)) {
            continueAlarmSetup()
        } else {
            failPendingAlarms("Alarm permission was not granted.")
        }
    }

    private fun configureWindow() {
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setFormat(PixelFormat.TRANSLUCENT)
        window.decorView.setBackgroundColor(Color.TRANSPARENT)
        windowWidth = (screenWidth * 0.9f).toInt()
        windowHeight = (screenHeight * 0.75f).toInt()
        windowX = (screenWidth - windowWidth) / 2
        windowY = (screenHeight - windowHeight) / 2
        expandedHeight = windowHeight
        window.setLayout(1, 1)
    }

    private fun audioReadPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    private fun launchAudioFilePicker() {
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

    @Suppress("DEPRECATION")
    private fun createWindowContent() {
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(14).toFloat()
            }
            clipToOutline = true
            elevation = dp(10).toFloat()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(4), 0)
            setBackgroundColor(Color.rgb(38, 50, 56))
        }
        val title = TextView(this).apply {
            text = "📦 Outlet"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = "Drag to move Outlet"
            setOnTouchListener { _, event -> handleDrag(event) }
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(48), 1f))
        header.addView(headerButton("—", "Minimize Outlet") { toggleMinimized() })
        header.addView(headerButton("□", "Maximize or restore Outlet") { toggleMaximized() })
        header.addView(headerButton("✕", "Close Outlet") { finish() })
        panel.addView(
            header,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(48)
            )
        )

        webView = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            addJavascriptInterface(AndroidBridge(), "AndroidBridge")
            webViewClient = WebViewClient()
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    if (filePathCallback == null) return false
                    this@MainActivity.filePathCallback?.onReceiveValue(null)
                    this@MainActivity.filePathCallback = filePathCallback
                    val permission = audioReadPermission()
                    if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
                        launchAudioFilePicker()
                    } else {
                        audioPermissionLauncher.launch(permission)
                    }
                    return true
                }
            }
            loadUrl("file:///android_asset/index.html")
        }
        panel.addView(
            webView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setBackgroundColor(Color.WHITE)
        }
        resizeHandle = TextView(this).apply {
            text = "◢"
            textSize = 18f
            setTextColor(Color.rgb(96, 125, 139))
            gravity = Gravity.CENTER
            contentDescription = "Drag to resize Outlet"
            setOnTouchListener { _, event -> handleResize(event) }
        }
        footer.addView(resizeHandle, LinearLayout.LayoutParams(dp(36), dp(28)))
        panel.addView(
            footer,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(28)
            )
        )

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
        overlayParams = WindowManager.LayoutParams(
            windowWidth,
            windowHeight,
            overlayType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            x = windowX
            y = windowY
        }
        windowManager.addView(panel, overlayParams)
    }

    private fun headerButton(symbol: String, description: String, action: () -> Unit) =
        TextView(this).apply {
            text = symbol
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            contentDescription = description
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(48))
        }

    private fun toggleMinimized() {
        if (isMinimized) {
            isMinimized = false
            webView.visibility = View.VISIBLE
            resizeHandle.visibility = View.VISIBLE
            windowHeight = expandedHeight
        } else {
            isMinimized = true
            expandedHeight = windowHeight
            webView.visibility = View.GONE
            resizeHandle.visibility = View.GONE
            windowHeight = dp(48)
        }
        applyWindowBounds()
    }

    private fun toggleMaximized() {
        if (isMaximized) {
            isMaximized = false
            if (isMinimized) {
                isMinimized = false
                webView.visibility = View.VISIBLE
                resizeHandle.visibility = View.VISIBLE
            }
            windowWidth = restoreWidth
            windowHeight = restoreHeight
            windowX = restoreX
            windowY = restoreY
            expandedHeight = restoreHeight
        } else {
            if (isMinimized) {
                isMinimized = false
                webView.visibility = View.VISIBLE
                resizeHandle.visibility = View.VISIBLE
                windowHeight = expandedHeight
            }
            restoreWidth = windowWidth
            restoreHeight = windowHeight
            restoreX = windowX
            restoreY = windowY
            isMaximized = true
            windowWidth = screenWidth
            windowHeight = screenHeight
            windowX = 0
            windowY = 0
        }
        applyWindowBounds()
    }

    private fun handleDrag(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                dragStartX = event.rawX.toInt()
                dragStartY = event.rawY.toInt()
                windowStartX = windowX
                windowStartY = windowY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isMaximized) {
                    windowX = windowStartX + event.rawX.toInt() - dragStartX
                    windowY = windowStartY + event.rawY.toInt() - dragStartY
                    applyWindowBounds()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
        }
        return false
    }

    private fun handleResize(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                resizeStartX = event.rawX.toInt()
                resizeStartY = event.rawY.toInt()
                resizeStartWidth = windowWidth
                resizeStartHeight = windowHeight
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isMaximized && !isMinimized) {
                    val minWidth = dp(240)
                    val minHeight = dp(240)
                    windowWidth = (resizeStartWidth + event.rawX.toInt() - resizeStartX)
                        .coerceIn(minWidth, screenWidth)
                    windowHeight = (resizeStartHeight + event.rawY.toInt() - resizeStartY)
                        .coerceIn(minHeight, screenHeight)
                    expandedHeight = windowHeight
                    applyWindowBounds()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
        }
        return false
    }

    private fun applyWindowBounds() {
        if (!::panel.isInitialized || !panel.isAttachedToWindow) return
        overlayParams.width = windowWidth
        overlayParams.height = windowHeight
        overlayParams.x = windowX.coerceIn(0, max(0, screenWidth - windowWidth))
        overlayParams.y = windowY.coerceIn(0, max(0, screenHeight - windowHeight))
        windowX = overlayParams.x
        windowY = overlayParams.y
        windowManager.updateViewLayout(panel, overlayParams)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private inner class AndroidBridge {
        @JavascriptInterface
        fun scheduleAlarm(id: Long, title: String, triggerAtMillis: Long) {
            if (title.isBlank() || title.length > MAX_ALARM_TITLE_LENGTH ||
                triggerAtMillis <= System.currentTimeMillis()
            ) {
                runOnUiThread {
                    reportAlarmResult("Choose a future alarm time and title.")
                }
                return
            }

            runOnUiThread {
                pendingAlarms.addLast(AlarmRequest(id, title, triggerAtMillis))
                continueAlarmSetup()
            }
        }

        @JavascriptInterface
        fun cancelAlarm(id: Long) {
            runOnUiThread { AlarmScheduler.cancel(this@MainActivity, id) }
        }

        @JavascriptInterface
        fun startVoiceInput(langCode: String) {
            runOnUiThread {
                voiceLanguage = langCode.ifBlank { "en-US" }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                    checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    if (!waitingForVoicePermission) {
                        waitingForVoicePermission = true
                        microphonePermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                    }
                } else {
                    launchVoiceInput()
                }
            }
        }

        @JavascriptInterface
        fun speakText(text: String, langCode: String) {
            if (text.isBlank()) return
            runOnUiThread {
                if (!textToSpeechReady) pendingSpeech = text.take(MAX_SPEECH_LENGTH) to langCode
                else speak(text.take(MAX_SPEECH_LENGTH), langCode)
            }
        }
    }

    private fun launchVoiceInput() {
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
            if (::webView.isInitialized && !isFinishing) {
                val encoded = org.json.JSONObject.quote(message)
                webView.evaluateJavascript("window.onBridgeMessage?.($encoded)", null)
            } else {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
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
            startActivity(intent)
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
        if (::panel.isInitialized && panel.isAttachedToWindow) {
            windowManager.removeView(panel)
        }
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        super.onDestroy()
    }

    private var dragStartX = 0
    private var dragStartY = 0
    private var windowStartX = 0
    private var windowStartY = 0
    private var resizeStartX = 0
    private var resizeStartY = 0
    private var resizeStartWidth = 0
    private var resizeStartHeight = 0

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
