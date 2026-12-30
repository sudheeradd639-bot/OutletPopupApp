package com.example.outletpopupapp

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max

class PopupService : Service() {
    interface Host {
        fun onShowFileChooser(callback: ValueCallback<Array<Uri>>?)
        fun scheduleAlarm(id: Long, title: String, triggerAtMillis: Long)
        fun cancelAlarm(id: Long)
        fun startVoiceInput(language: String)
        fun speakText(text: String, language: String)
    }

    inner class LocalBinder : android.os.Binder() {
        fun service(): PopupService = this@PopupService

        fun setHost(host: Host?) {
            this@PopupService.host = host
        }
    }

    private val binder = LocalBinder()
    private var host: Host? = null
    private lateinit var windowManager: WindowManager
    private lateinit var panel: LinearLayout
    private lateinit var webView: WebView
    private var webViewDestroyed = false
    private lateinit var resizeHandle: TextView
    private lateinit var overlayParams: WindowManager.LayoutParams
    private var windowWidth = 0
    private var windowHeight = 0
    private var windowX = 0
    private var windowY = 0
    private var expandedHeight = 0
    private var restoreWidth = 0
    private var restoreHeight = 0
    private var restoreX = 0
    private var restoreY = 0
    private var isMinimized = false
    private var isMaximized = false
    private var dragStartX = 0
    private var dragStartY = 0
    private var windowStartX = 0
    private var windowStartY = 0
    private var resizeStartX = 0
    private var resizeStartY = 0
    private var resizeStartWidth = 0
    private var resizeStartHeight = 0

    private val screenWidth: Int
        get() = resources.displayMetrics.widthPixels
    private val screenHeight: Int
        get() = resources.displayMetrics.heightPixels

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createWindowContent()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureWindow()
        return START_STICKY
    }

    fun hasWindow(): Boolean = ::panel.isInitialized && panel.isAttachedToWindow

    fun ensureWindow() {
        if (!hasWindow()) createWindowContent()
    }

    private fun closeWindow() {
        if (::panel.isInitialized && panel.isAttachedToWindow) windowManager.removeView(panel)
        if (::webView.isInitialized && !webViewDestroyed) {
            webView.stopLoading()
            webView.destroy()
            webViewDestroyed = true
        }
        stopSelf()
    }

    fun evaluateJavascript(script: String) {
        if (::webView.isInitialized && !webViewDestroyed) {
            webView.post { webView.evaluateJavascript(script, null) }
        }
    }

    private fun createWindowContent() {
        windowWidth = (screenWidth * 0.9f).toInt()
        windowHeight = (screenHeight * 0.75f).toInt()
        windowX = (screenWidth - windowWidth) / 2
        windowY = (screenHeight - windowHeight) / 2
        expandedHeight = windowHeight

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
            text = "✨ Nexora"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = "Drag to move Nexora"
            setOnTouchListener { _, event -> handleDrag(event) }
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(48), 1f))
        header.addView(headerButton("—", "Minimize Nexora") { toggleMinimized() })
        header.addView(headerButton("□", "Maximize or restore Nexora") { toggleMaximized() })
        header.addView(headerButton("✕", "Close Nexora") { closeWindow() })
        panel.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(48)
        ))

        webView = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            addJavascriptInterface(AndroidBridge(), "AndroidBridge")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: android.webkit.WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return false
                    if (uri.scheme == "https" && uri.host == "play.google.com" ||
                        uri.scheme == "market"
                    ) {
                        startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        return true
                    }
                    return false
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    if (filePathCallback == null) return false
                    host?.onShowFileChooser(filePathCallback) ?: filePathCallback.onReceiveValue(null)
                    return true
                }
            }
            loadUrl("file:///android_asset/index.html")
        }
        webViewDestroyed = false
        panel.addView(webView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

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
            contentDescription = "Drag to resize Nexora"
            setOnTouchListener { _, event -> handleResize(event) }
        }
        footer.addView(resizeHandle, LinearLayout.LayoutParams(dp(36), dp(28)))
        panel.addView(footer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(28)
        ))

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
                    windowWidth = (resizeStartWidth + event.rawX.toInt() - resizeStartX)
                        .coerceIn(dp(240), screenWidth)
                    windowHeight = (resizeStartHeight + event.rawY.toInt() - resizeStartY)
                        .coerceIn(dp(240), screenHeight)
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
        if (!panel.isAttachedToWindow) return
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
            host?.scheduleAlarm(id, title, triggerAtMillis)
        }

        @JavascriptInterface
        fun cancelAlarm(id: Long) {
            host?.cancelAlarm(id)
        }

        @JavascriptInterface
        fun startVoiceInput(langCode: String) {
            host?.startVoiceInput(langCode)
        }

        @JavascriptInterface
        fun speakText(text: String, langCode: String) {
            host?.speakText(text, langCode)
        }
    }

    override fun onDestroy() {
        host = null
        if (::panel.isInitialized && panel.isAttachedToWindow) windowManager.removeView(panel)
        if (::webView.isInitialized && !webViewDestroyed) {
            webView.stopLoading()
            webView.destroy()
            webViewDestroyed = true
        }
        super.onDestroy()
    }
}
