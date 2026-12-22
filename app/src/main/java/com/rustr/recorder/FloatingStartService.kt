package com.rustr.recorder

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

class FloatingStartService : Service() {
    private var windowManager: WindowManager? = null
    private var control: TextView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (control == null) showControl()
        return START_STICKY
    }

    private fun showControl() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val button = TextView(this).apply {
            text = "● REC"
            textSize = 13f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(22, 15, 22, 15)
            setBackgroundColor(0xFFE85D3F.toInt())
            elevation = 8f
            setOnClickListener {
                text = "Starting…"
                val launch = Intent(this@FloatingStartService, MainActivity::class.java).apply {
                    action = MainActivity.ACTION_FLOAT_START
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(launch)
                postDelayed({ if (control != null) text = "● REC" }, 4500)
            }
        }
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                   else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 18
            y = 220
        }
        runCatching {
            windowManager?.addView(button, params)
            control = button
        }.onFailure { stopSelf() }
    }

    override fun onDestroy() {
        control?.let { view -> runCatching { windowManager?.removeView(view) } }
        control = null
        windowManager = null
        super.onDestroy()
    }
}
