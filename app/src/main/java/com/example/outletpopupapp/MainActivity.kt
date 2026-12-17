package com.example.outletpopupapp

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var permissionButton: Button
    private lateinit var openButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }

        content.addView(TextView(this).apply {
            text = getString(R.string.welcome_message)
            textSize = 18f
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(20)
        })

        permissionButton = Button(this).apply {
            text = getString(R.string.grant_permission)
            setOnClickListener { requestOverlayPermission() }
        }
        content.addView(permissionButton)

        openButton = Button(this).apply {
            text = getString(R.string.open_outlet)
            setOnClickListener { startPopup() }
        }
        content.addView(openButton)

        setContentView(content)
        refreshPermissionState()
    }

    override fun onResume() {
        super.onResume()
        if (::permissionButton.isInitialized) {
            refreshPermissionState()
        }
    }

    private fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivityForResult(intent, REQUEST_OVERLAY_PERMISSION)
        } else {
            startPopup()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_OVERLAY_PERMISSION) {
            refreshPermissionState()
            if (canDrawOverlays()) {
                startPopup()
            }
        }
    }

    private fun refreshPermissionState() {
        val granted = canDrawOverlays()
        permissionButton.isEnabled = !granted
        openButton.isEnabled = granted
    }

    private fun canDrawOverlays(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)

    private fun startPopup() {
        if (canDrawOverlays()) {
            try {
                startService(Intent(this, PopupService::class.java))
            } catch (exception: Exception) {
                Toast.makeText(
                    applicationContext,
                    exception.message ?: exception.toString(),
                    Toast.LENGTH_LONG
                ).show()
            }
        } else {
            requestOverlayPermission()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_OVERLAY_PERMISSION = 1001
    }
}
