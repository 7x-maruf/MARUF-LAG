package com.marufmod.network

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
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
    private val bg = Color.rgb(8, 13, 25)
    private val panel = Color.rgb(18, 27, 45)
    private val panel2 = Color.rgb(23, 35, 56)
    private val white = Color.rgb(241, 246, 255)
    private val muted = Color.rgb(143, 159, 184)
    private val green = Color.rgb(71, 226, 165)
    private val blue = Color.rgb(92, 151, 255)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(30))
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply { clipToPadding = false; setBackgroundColor(bg); addView(page) }

        val brandRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val brandMark = TextView(this).apply {
            text = "M"; textSize = 22f; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER; setTextColor(Color.WHITE); background = rounded(blue, 16)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        }
        val brandText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0)
            addView(label("MARUF LAG", 20f, white, true, Gravity.START))
            addView(label("NETWORK CONTROL CENTER", 10f, muted, true, Gravity.START))
        }
        brandRow.addView(brandMark)
        brandRow.addView(brandText, LinearLayout.LayoutParams(0, -2, 1f))
        brandRow.addView(label("V1.1", 11f, green, true))
        page.addView(brandRow)
        page.addView(space(24))

        val hero = card(panel, 22).apply { setPadding(dp(20), dp(20), dp(20), dp(20)) }
        hero.addView(label("NETWORK PERFORMANCE", 11f, muted, true, Gravity.START))
        hero.addView(space(12))
        val heroRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val pingBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("CURRENT LATENCY", 10f, muted, true, Gravity.START))
            ping = label("-- ms", 42f, green, true, Gravity.START)
            addView(ping)
        }
        heroRow.addView(pingBox, LinearLayout.LayoutParams(0, -2, 1f))
        val status = TextView(this).apply {
            text = "●  READY"; textSize = 11f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(green); background = rounded(Color.rgb(18, 57, 53), 30)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        heroRow.addView(status)
        hero.addView(heroRow)
        metrics = label("Run a test to measure your connection.", 12f, muted, false, Gravity.START)
        hero.addView(metrics)
        page.addView(hero)
        page.addView(space(18))

        page.addView(sectionTitle("QUICK ACTIONS"))
        page.addView(space(10))
        val testCard = card(panel2, 18).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }
        testCard.addView(label("Connection test", 16f, white, true, Gravity.START))
        testCard.addView(space(4))
        testCard.addView(label("Measure TCP response time and jitter.", 12f, muted, false, Gravity.START))
        testButton = actionButton("RUN NETWORK TEST", blue)
        testButton.setOnClickListener { runTest() }
        testCard.addView(space(14)); testCard.addView(testButton)
        page.addView(testCard)
        page.addView(space(10))

        val overlayCard = card(panel, 18).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }
        overlayCard.addView(label("Floating diagnostic", 16f, white, true, Gravity.START))
        overlayCard.addView(space(4))
        overlayCard.addView(label("Drag the floating shortcut anywhere. Tap it to run a quick test.", 12f, muted, false, Gravity.START))
        val overlayButton = actionButton("ENABLE FLOATING BUTTON", Color.rgb(34, 157, 122))
        overlayButton.setOnClickListener { enableFloatingButton() }
        overlayCard.addView(space(14)); overlayCard.addView(overlayButton)
        page.addView(overlayCard)
        page.addView(space(18))

        page.addView(sectionTitle("VPN QUICK ACCESS"))
        page.addView(space(10))
        val vpnCard = card(panel, 18).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }
        vpnCard.addView(label("Cloudflare WARP", 16f, white, true, Gravity.START))
        vpnCard.addView(space(5))
        vpnCard.addView(label("Open the official WARP app to manage its VPN connection. This build does not contain an embedded WARP tunnel.", 12f, muted, false, Gravity.START))
        val warpButton = actionButton("OPEN OFFICIAL WARP", Color.rgb(87, 111, 219))
        warpButton.setOnClickListener {
            val pkg = "com.cloudflare.onedotonedotonedotone"
            val launch = packageManager.getLaunchIntentForPackage(pkg)
            if (launch != null) startActivity(launch)
            else startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + pkg)))
        }
        vpnCard.addView(space(14)); vpnCard.addView(warpButton)
        page.addView(vpnCard)
        page.addView(space(18))

        page.addView(sectionTitle("DNS DIAGNOSTICS"))
        page.addView(space(10))
        val dnsCard = card(panel, 18).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }
        dnsCard.addView(label("Cloudflare DNS over HTTPS", 15f, white, true, Gravity.START))
        dns = label("Not tested yet", 12f, muted, false, Gravity.START)
        dns.setPadding(0, dp(8), 0, dp(4)); dnsCard.addView(dns)
        val dnsButton = actionButton("TEST DoH ENDPOINT", Color.rgb(65, 91, 130))
        dnsButton.setOnClickListener { testDoh() }
        dnsCard.addView(space(8)); dnsCard.addView(dnsButton)
        page.addView(dnsCard)
        page.addView(space(20))
        page.addView(label("SAFE NETWORK TOOLS", 11f, green, true, Gravity.START))
        page.addView(space(5))
        page.addView(label("Diagnostics only · No packet blocking · No game traffic modification", 11f, muted, false, Gravity.START))
        setContentView(scroll)
    }

    private fun enableFloatingButton() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
        } else startService(Intent(this, FloatingDiagnosticService::class.java))
    }
    private fun card(color: Int, radius: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = rounded(color, radius)
    }
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }
    private fun sectionTitle(value: String) = label(value, 11f, muted, true, Gravity.START)
    private fun actionButton(value: String, color: Int) = Button(this).apply {
        text = value; textSize = 12f; isAllCaps = false; typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE); background = rounded(color, 12); minHeight = dp(48); stateListAnimator = null
    }
    private fun label(value: String, size: Float, color: Int, bold: Boolean, gravityValue: Int = Gravity.CENTER) =
        TextView(this).apply {
            text = value; textSize = size; setTextColor(color); gravity = gravityValue
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
    private fun space(height: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(height)) }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun runTest() {
        testButton.isEnabled = false
        ping.text = "..."
        metrics.text = "Testing TCP connections..."
        lifecycleScope.launch {
            val report = NetworkDiagnostics.measureTcp()
            ping.text = report.averageMs?.let { "$it ms" } ?: "FAILED"
            metrics.text = "Average " + (report.averageMs ?: "--") + " ms   ·   Min " + (report.minMs ?: "--") +
                "   ·   Max " + (report.maxMs ?: "--") + "\nJitter " + (report.jitterMs ?: "--") +
                " ms   ·   Failed " + report.failedPercent + "%"
            testButton.isEnabled = true
        }
    }
    private fun testDoh() {
        dns.text = "Checking Cloudflare DoH endpoint..."
        lifecycleScope.launch {
            val result = NetworkDiagnostics.testCloudflareDoh()
            dns.text = result.fold(
                onSuccess = { it },
                onFailure = { error -> "Unavailable: " + (error.message ?: "network error") }
            )
        }
    }
}