package com.example.outletpopupapp

import android.app.Activity
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max

class MainActivity : Activity() {
    private lateinit var panel: LinearLayout
    private lateinit var webView: WebView
    private lateinit var resizeHandle: TextView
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

    private val screenWidth: Int
        get() = resources.displayMetrics.widthPixels
    private val screenHeight: Int
        get() = resources.displayMetrics.heightPixels

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureWindow()
        createWindowContent()
        applyWindowBounds()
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
    }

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
            text = "Outlet"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = "Drag to move Outlet"
            setOnTouchListener { _, event -> handleDrag(event) }
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(48), 1f))
        header.addView(headerButton("−", "Minimize Outlet") { toggleMinimized() })
        header.addView(headerButton("□", "Maximize or restore Outlet") { toggleMaximized() })
        header.addView(headerButton("×", "Close Outlet") { finish() })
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
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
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

        setContentView(panel)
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
        val params = window.attributes
        params.gravity = Gravity.TOP or Gravity.START
        params.width = windowWidth
        params.height = windowHeight
        params.x = windowX.coerceIn(0, max(0, screenWidth - windowWidth))
        params.y = windowY.coerceIn(0, max(0, screenHeight - windowHeight))
        windowX = params.x
        windowY = params.y
        window.attributes = params
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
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
}
