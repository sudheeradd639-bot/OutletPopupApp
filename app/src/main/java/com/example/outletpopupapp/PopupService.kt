package com.example.outletpopupapp

import android.app.Service
import android.app.AlertDialog
import android.content.Intent
import android.view.ContextThemeWrapper
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebChromeClient
import android.webkit.WebViewClient
import android.webkit.JsResult
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.min

class PopupService : Service() {
    private lateinit var windowManager: WindowManager
    private var popupView: View? = null
    private var webView: WebView? = null
    private lateinit var windowParams: WindowManager.LayoutParams
    private var defaultWidth = 0
    private var defaultHeight = 0
    private var restoredX = 0
    private var restoredY = 0
    private var isMinimized = false
    private var isMaximized = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        showPopup()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        removePopup()
        super.onDestroy()
    }

    private fun showPopup() {
        if (popupView != null) return

        val metrics = resources.displayMetrics
        defaultWidth = min(dp(360), metrics.widthPixels - dp(32))
        defaultHeight = min(dp(560), metrics.heightPixels - dp(96))

        windowParams = WindowManager.LayoutParams(
            defaultWidth,
            defaultHeight,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(80)
        }

        val popup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(12).toFloat()
            }
            clipToOutline = true
            elevation = dp(8).toFloat()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(4), 0)
            setBackgroundColor(Color.rgb(38, 50, 56))
        }

        val title = TextView(this).apply {
            text = "Outlet"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = getString(R.string.drag_popup)
            setOnTouchListener { _, event -> handleDrag(event) }
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(48), 1f))

        header.addView(createHeaderButton("−", R.string.minimize_popup) {
            toggleMinimized()
        })
        header.addView(createHeaderButton("□", R.string.maximize_popup) {
            toggleMaximized()
        })
        header.addView(createHeaderButton("×", R.string.close_popup) {
            stopSelf()
        })

        header.setOnTouchListener { _, event -> handleDrag(event) }
        popup.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(48)
        ))

        val webViewContext = ContextThemeWrapper(applicationContext, R.style.AppTheme)
        val page = WebView(webViewContext).apply {
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            webChromeClient = object : WebChromeClient() {
                override fun onJsAlert(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    result: JsResult?
                ): Boolean {
                    showJavascriptDialog(message.orEmpty(), result, confirmable = false)
                    return true
                }

                override fun onJsConfirm(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    result: JsResult?
                ): Boolean {
                    showJavascriptDialog(message.orEmpty(), result, confirmable = true)
                    return true
                }
            }
            loadUrl("file:///android_asset/index.html")
        }
        webView = page
        popup.addView(page, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        popupView = popup
        try {
            windowManager.addView(popup, windowParams)
        } catch (exception: Exception) {
            popupView = null
            webView = null
            page.destroy()
            Toast.makeText(
                applicationContext,
                exception.message ?: exception.toString(),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun createHeaderButton(
        symbol: String,
        descriptionResource: Int,
        action: () -> Unit
    ): TextView = TextView(this).apply {
        text = symbol
        textSize = 20f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        contentDescription = getString(descriptionResource)
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(dp(42), dp(48))
    }

    private fun toggleMinimized() {
        val page = webView ?: return
        isMinimized = !isMinimized
        page.visibility = if (isMinimized) View.GONE else View.VISIBLE
        windowParams.height = if (isMinimized) dp(48) else currentWindowHeight()
        windowManager.updateViewLayout(popupView, windowParams)
    }

    private fun toggleMaximized() {
        if (isMinimized) {
            isMinimized = false
            webView?.visibility = View.VISIBLE
        }

        isMaximized = !isMaximized
        if (isMaximized) {
            restoredX = windowParams.x
            restoredY = windowParams.y
            val metrics = resources.displayMetrics
            windowParams.width = metrics.widthPixels
            windowParams.height = metrics.heightPixels
            windowParams.x = 0
            windowParams.y = 0
        } else {
            windowParams.width = defaultWidth
            windowParams.height = defaultHeight
            windowParams.x = restoredX
            windowParams.y = restoredY
        }
        windowManager.updateViewLayout(popupView, windowParams)
    }

    private fun currentWindowHeight(): Int =
        if (isMaximized) resources.displayMetrics.heightPixels else defaultHeight

    private fun handleDrag(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                dragStartX = event.rawX.toInt()
                dragStartY = event.rawY.toInt()
                windowStartX = windowParams.x
                windowStartY = windowParams.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isMaximized) {
                    windowParams.x = windowStartX + event.rawX.toInt() - dragStartX
                    windowParams.y = windowStartY + event.rawY.toInt() - dragStartY
                    windowManager.updateViewLayout(popupView, windowParams)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
        }
        return false
    }

    private fun removePopup() {
        popupView?.let { windowManager.removeView(it) }
        popupView = null
        webView?.apply {
            stopLoading()
            destroy()
        }
        webView = null
    }

    private fun showJavascriptDialog(message: String, result: JsResult?, confirmable: Boolean) {
        val builder = AlertDialog.Builder(this)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok) { _, _ -> result?.confirm() }
        if (confirmable) {
            builder.setNegativeButton(android.R.string.cancel) { _, _ -> result?.cancel() }
        }

        val dialog = builder.create()
        dialog.setOnCancelListener { result?.cancel() }
        dialog.window?.setType(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
        )
        dialog.show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private var dragStartX = 0
    private var dragStartY = 0
    private var windowStartX = 0
    private var windowStartY = 0
}
