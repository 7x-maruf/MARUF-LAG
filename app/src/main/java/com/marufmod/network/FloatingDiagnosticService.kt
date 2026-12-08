package com.marufmod.network

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import com.marufmod.network.net.NetworkDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class FloatingDiagnosticService : Service() {
    private lateinit var windowManager: WindowManager
    private var bubble: TextView? = null
    private lateinit var params: WindowManager.LayoutParams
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
            text = "M"; textSize = 19f; setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.rgb(73, 112, 238)); cornerRadius = 100f
                setStroke(2, Color.rgb(150, 180, 255))
            }
            elevation = 14f; setPadding(18, 14, 18, 14)
        }
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 24; y = 280 }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y; moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) > 6 || kotlin.math.abs(dy) > 6) moved = true
                    if (moved) {
                        params.x = (startX + dx).coerceAtLeast(0)
                        params.y = (startY + dy).coerceAtLeast(0)
                        runCatching { windowManager.updateViewLayout(v, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) runDiagnostic()
                    true
                }
                else -> true
            }
        }
        view.setOnLongClickListener { stopSelf(); true }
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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSharedPreferences("maruf_state", MODE_PRIVATE).edit().putBoolean("floating_on", true).apply()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        getSharedPreferences("maruf_state", MODE_PRIVATE).edit().putBoolean("floating_on", false).apply()
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        bubble?.let { runCatching { windowManager.removeView(it) } }
        bubble = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}