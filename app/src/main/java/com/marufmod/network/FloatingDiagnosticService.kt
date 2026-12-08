package com.marufmod.network

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import com.marufmod.network.net.NetworkDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FloatingDiagnosticService : Service() {
    private lateinit var windowManager: WindowManager
    private var bubble: TextView? = null
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var running = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        showBubble()
    }

    @Suppress("DEPRECATION")
    private fun showBubble() {
        if (bubble != null) return
        val view = TextView(this).apply {
            text = "M"
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(190, 25, 55))
            gravity = Gravity.CENTER
            elevation = 12f
            setPadding(18, 12, 18, 12)
            setOnClickListener { runDiagnostic() }
            setOnLongClickListener { stopSelf(); true }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = 18
        }
        bubble = view
        windowManager.addView(view, params)
    }

    private fun runDiagnostic() {
        if (running) return
        running = true
        var remaining = 1500L
        fun tick() {
            if (remaining <= 0L) {
                bubble?.text = "..."
                scope.launch {
                    val report = NetworkDiagnostics.measureTcp(count = 1)
                    bubble?.text = report.averageMs?.let { "${it}ms" } ?: "ERR"
                    running = false
                    handler.postDelayed({ if (bubble != null && !running) bubble?.text = "M" }, 2500)
                }
                return
            }
            bubble?.text = String.format("%.1f", remaining / 1000.0)
            remaining -= 100L
            handler.postDelayed({ tick() }, 100L)
        }
        tick()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        bubble?.let { runCatching { windowManager.removeView(it) } }
        bubble = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
