package com.marufmod.network

import android.net.VpnService
import java.io.*
import java.net.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean

/** Local SOCKS5 egress. Every upstream socket is protected from the VPN to avoid loops. */
class DirectSocks5Proxy(private val vpn: VpnService, private val port: Int = 10808) {
    private val alive = AtomicBoolean(false)
    private val pool = Executors.newCachedThreadPool()
    private var server: ServerSocket? = null

    fun start() {
        if (!alive.compareAndSet(false, true)) return
        server = ServerSocket(port, 64, InetAddress.getByName("127.0.0.1"))
        pool.execute {
            try {
                while (alive.get()) {
                    val client = server!!.accept()
                    pool.execute { handle(client) }
                }
            } catch (_: Exception) { if (alive.get()) stop() }
        }
    }

    private fun handle(s: Socket) {
        try {
            s.soTimeout = 15000
            val input = DataInputStream(s.getInputStream())
            val out = DataOutputStream(BufferedOutputStream(s.getOutputStream()))
            if (input.readUnsignedByte() != 5) return
            val n = input.readUnsignedByte()
            var noAuth = false
            repeat(n) { if (input.readUnsignedByte() == 0) noAuth = true }
            if (!noAuth) { out.write(byteArrayOf(5, 0xff.toByte())); out.flush(); return }
            out.write(byteArrayOf(5, 0)); out.flush()
            if (input.readUnsignedByte() != 5) return
            val cmd = input.readUnsignedByte()
            input.readUnsignedByte()
            val atyp = input.readUnsignedByte()
            val host = when (atyp) {
                1 -> InetAddress.getByAddress(ByteArray(4).also { input.readFully(it) }).hostAddress
                3 -> ByteArray(input.readUnsignedByte()).also { input.readFully(it) }.toString(Charsets.UTF_8)
                4 -> InetAddress.getByAddress(ByteArray(16).also { input.readFully(it) }).hostAddress
                else -> { reply(out, 8); return }
            }
            val destPort = input.readUnsignedShort()
            when (cmd) {
                1 -> connectTcp(s, input, out, host, destPort)
                3 -> udpAssociate(s, input, out)
                else -> reply(out, 7)
            }
        } catch (_: Exception) { runCatching { s.close() } }
    }

    private fun connectTcp(client: Socket, input: DataInputStream, out: DataOutputStream, host: String, port: Int) {
        client.soTimeout = 0
        val upstream = Socket()
        try {
            if (!vpn.protect(upstream)) throw IOException("Could not protect upstream socket")
            upstream.connect(InetSocketAddress(host, port), 12000)
            upstream.soTimeout = 0
            reply(out, 0)
            val a = pool.submit { copy(client.getInputStream(), upstream.getOutputStream()) }
            val b = pool.submit { copy(upstream.getInputStream(), client.getOutputStream()) }
            try { a.get(); } catch (_: Exception) {}
            try { b.get(); } catch (_: Exception) {}
        } catch (_: Exception) { runCatching { reply(out, 5) } }
        finally { runCatching { upstream.close() }; runCatching { client.close() } }
    }

    private fun udpAssociate(client: Socket, input: DataInputStream, out: DataOutputStream) {
        val relay = DatagramSocket(InetSocketAddress("127.0.0.1", 0))
        try {
            if (!vpn.protect(relay)) throw IOException("Could not protect UDP socket")
            val p = relay.localPort
            out.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, (p ushr 8).toByte(), p.toByte())); out.flush()
            relay.soTimeout = 1000
            var engineAddress: InetAddress? = null
            var enginePort = -1
            val packet = ByteArray(65507)
            while (alive.get() && !client.isClosed && client.isConnected) {
                try {
                    val dp = DatagramPacket(packet, packet.size)
                    relay.receive(dp)
                    val data = dp.data.copyOfRange(dp.offset, dp.offset + dp.length)
                    if (data.size >= 10 && data[0] == 0.toByte() && data[1] == 0.toByte()) {
                        val atyp = data[3].toInt() and 255
                        var idx = 4
                        val target = when (atyp) {
                            1 -> InetAddress.getByAddress(data.copyOfRange(idx, idx + 4)).also { idx += 4 }
                            3 -> { val n = data[idx++].toInt() and 255; InetAddress.getByName(String(data, idx, n, Charsets.UTF_8)).also { idx += n } }
                            4 -> InetAddress.getByAddress(data.copyOfRange(idx, idx + 16)).also { idx += 16 }
                            else -> continue
                        }
                        val dpPort = ((data[idx].toInt() and 255) shl 8) or (data[idx + 1].toInt() and 255)
                        engineAddress = dp.address
                        enginePort = dp.port
                        relay.send(DatagramPacket(data, idx + 2, data.size - idx - 2, target, dpPort))
                    } else {
                        val src = dp.address.address
                        val header = byteArrayOf(0, 0, 0, 1) + src + byteArrayOf((dp.port ushr 8).toByte(), dp.port.toByte())
                        val response = header + data
                        val ea = engineAddress ?: continue
                        val replyPacket = DatagramPacket(response, response.size, ea, enginePort)
                        relay.send(replyPacket)
                    }
                } catch (_: SocketTimeoutException) { }
            }
        } catch (_: Exception) { }
        finally { relay.close() }
    }

    private fun copy(src: InputStream, dst: OutputStream) {
        val b = ByteArray(32768)
        try { while (true) { val n = src.read(b); if (n < 0) break; dst.write(b, 0, n); dst.flush() } } catch (_: Exception) {}
    }
    private fun reply(out: DataOutputStream, code: Int) {
        out.write(byteArrayOf(5, code.toByte(), 0, 1, 0, 0, 0, 0, 0, 0)); out.flush()
    }
    fun stop() {
        if (!alive.compareAndSet(true, false)) return
        runCatching { server?.close() }; server = null
        pool.shutdownNow()
    }
}
