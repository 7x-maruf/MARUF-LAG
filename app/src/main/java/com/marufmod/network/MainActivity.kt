package com.marufmod.network

import android.graphics.Typeface
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.marufmod.network.net.NetworkDiagnostics
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var ping: TextView
    private lateinit var metrics: TextView
    private lateinit var dns: TextView
    private lateinit var testButton: Button

    private val bg = 0xFF0B1020.toInt()
    private val panel = 0xFF151D30.toInt()
    private val white = 0xFFF4F7FF.toInt()
    private val muted = 0xFFA8B3C7.toInt()
    private val green = 0xFF55E6A5.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 34, 24, 28)
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply { addView(page) }
        page.addView(label("MARUF MOD", 28f, white, true))
        page.addView(label("NETWORK LAB  •  ANDROID", 11f, muted, true))
        page.addView(space(26))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(20, 26, 20, 26)
            setBackgroundColor(panel)
        }
        card.addView(label("TCP CONNECT LATENCY", 12f, muted, true))
        ping = label("-- ms", 48f, green, true)
        card.addView(ping)
        metrics = label("Ready · Cloudflare 1.1.1.1:443", 13f, muted, false)
        card.addView(metrics)
        page.addView(card)
        page.addView(space(18))

        testButton = Button(this).apply {
            text = "RUN NETWORK TEST"
            setOnClickListener { runTest() }
        }
        page.addView(testButton)
        page.addView(space(10))
        page.addView(Button(this).apply {
            text = "OPEN CLOUDFLARE WARP"
            setOnClickListener {
                val pkg = "com.cloudflare.onedotonedotonedotone"
                val launch = packageManager.getLaunchIntentForPackage(pkg)
                if (launch != null) startActivity(launch)
                else startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + pkg)))
            }
        })
        page.addView(space(8))
        page.addView(Button(this).apply {
            text = "ENABLE FLOATING DIAGNOSTIC"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
                } else {
                    startService(Intent(this@MainActivity, FloatingDiagnosticService::class.java))
                }
            }
        })
        page.addView(space(18))
        page.addView(label("CLOUDFLARE DNS OVER HTTPS", 15f, white, true))
        page.addView(space(8))
        dns = label("Not tested", 13f, muted, false)
        dns.setPadding(16, 18, 16, 18)
        dns.setBackgroundColor(panel)
        page.addView(dns)
        val dnsButton = Button(this).apply {
            text = "TEST DoH ENDPOINT"
            setOnClickListener { testDoh() }
        }
        page.addView(space(8))
        page.addView(dnsButton)
        page.addView(space(22))
        page.addView(label("SAFE NETWORK DIAGNOSTICS", 13f, green, true))
        page.addView(label(
            "This version measures TCP connection time and checks the HTTPS DNS endpoint. It does not change Android DNS settings, create a VPN tunnel, or modify game traffic.",
            12f, muted, false
        ))
        setContentView(scroll)
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

    private fun space(height: Int) = android.view.View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, height)
    }

    private fun runTest() {
        testButton.isEnabled = false
        ping.text = "..."
        metrics.text = "Testing 8 TCP connections..."
        lifecycleScope.launch {
            val report = NetworkDiagnostics.measureTcp()
            ping.text = report.averageMs?.let { "$it ms" } ?: "FAILED"
            metrics.text = "Avg: ${report.averageMs ?: "--"} ms   Min: ${report.minMs ?: "--"}   Max: ${report.maxMs ?: "--"}\nJitter: ${report.jitterMs ?: "--"} ms   Failed: ${report.failedPercent}%"
            testButton.isEnabled = true
        }
    }

    private fun testDoh() {
        dns.text = "Checking Cloudflare DoH..."
        lifecycleScope.launch {
            val result = NetworkDiagnostics.testCloudflareDoh()
            dns.text = result.fold(
                onSuccess = { it },
                onFailure = { "Unavailable: ${it.message ?: "network error"}" }
            )
        }
    }
}
