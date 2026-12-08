package com.marufmod.network.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class PingReport(val samplesMs: List<Long>, val averageMs: Long?, val minMs: Long?, val maxMs: Long?, val jitterMs: Long?, val failedPercent: Int)

object NetworkDiagnostics {
    suspend fun measureTcp(host: String = "1.1.1.1", port: Int = 443, count: Int = 8): PingReport = withContext(Dispatchers.IO) {
        val samples = mutableListOf<Long>()
        repeat(count.coerceIn(1, 20)) {
            val start = System.nanoTime()
            try {
                Socket().use { it.connect(InetSocketAddress(host, port), 2500) }
                samples += ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(0)
            } catch (_: Exception) { }
        }
        val avg = samples.takeIf { it.isNotEmpty() }?.average()?.toLong()
        val jitter = if (samples.size > 1) samples.zipWithNext { a, b -> kotlin.math.abs(b - a) }.average().toLong() else null
        PingReport(samples, avg, samples.minOrNull(), samples.maxOrNull(), jitter, ((count - samples.size) * 100) / count)
    }

    suspend fun testCloudflareDoh(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("https://cloudflare-dns.com/dns-query?name=example.com&type=A").openConnection() as HttpsURLConnection).apply {
                requestMethod = "GET"; connectTimeout = 4000; readTimeout = 4000
                setRequestProperty("accept", "application/dns-json")
            }
            try { val code = conn.responseCode; if (code !in 200..299) error("HTTP $code"); "Cloudflare DoH reachable (HTTP $code)" }
            finally { conn.disconnect() }
        }
    }
}
