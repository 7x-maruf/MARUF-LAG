package com.marufmod.network

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

class FloatingDiagnosticService : Service() {
    private lateinit var windowManager: WindowManager
    private var bubble: TextView? = null
    private lateinit var params: WindowManager.LayoutParams
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val vpnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.getStringExtra(LocalVpnService.EXTRA_STATE)) {
                LocalVpnService.STATE_ON -> showVpnState(true)
                LocalVpnService.STATE_OFF, LocalVpnService.STATE_ERROR -> showVpnState(false)
                LocalVpnService.STATE_STARTING -> bubble?.text = "..."
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val filter = IntentFilter(LocalVpnService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(vpnReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(vpnReceiver, filter)
        showBubble()
        showVpnState(getSharedPreferences("maruf_state", MODE_PRIVATE).getBoolean("vpn_on", false))
    }

    @Suppress("DEPRECATION")
    private fun showBubble() {
        if (bubble != null) return
        val view = TextView(this).apply {
            text = "VPN OFF"; textSize = 11f; setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = vpnBackground(false)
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
                    if (!moved) toggleVpn()
                    true
                }
                else -> true
            }
        }
        view.setOnLongClickListener { stopSelf(); true }
        bubble = view
        windowManager.addView(view, params)
    }

    private fun vpnBackground(on: Boolean) = GradientDrawable().apply {
        setColor(if (on) Color.rgb(34, 157, 122) else Color.rgb(173, 72, 82))
        cornerRadius = 100f
        setStroke(2, if (on) Color.rgb(150, 255, 215) else Color.rgb(255, 180, 185))
    }

    private fun showVpnState(on: Boolean) {
        bubble?.apply {
            text = if (on) "VPN ON" else "VPN OFF"
            background = vpnBackground(on)
        }
    }

    private fun toggleVpn() {
        val isOn = getSharedPreferences("maruf_state", MODE_PRIVATE).getBoolean("vpn_on", false)
        if (isOn) {
            startService(Intent(this, LocalVpnService::class.java).setAction(LocalVpnService.ACTION_STOP))
            showVpnState(false)
        } else if (VpnService.prepare(this) == null) {
            val intent = Intent(this, LocalVpnService::class.java).setAction(LocalVpnService.ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
            bubble?.text = "..."
        } else {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .setAction(MainActivity.ACTION_FLOATING_VPN_START)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSharedPreferences("maruf_state", MODE_PRIVATE).edit().putBoolean("floating_on", true).apply()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        getSharedPreferences("maruf_state", MODE_PRIVATE).edit().putBoolean("floating_on", false).apply()
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        runCatching { unregisterReceiver(vpnReceiver) }
        bubble?.let { runCatching { windowManager.removeView(it) } }
        bubble = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}