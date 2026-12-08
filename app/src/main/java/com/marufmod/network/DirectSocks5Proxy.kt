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
        // SOCKS5 UDP relay: packets from tun2socks arrive from loopback with
        // the SOCKS UDP header; replies arrive from remote destination hosts.
        val relay = DatagramSocket(InetSocketAddress("127.0.0.1", 0))
        try {
            if (!vpn.protect(relay)) throw IOException("Could not protect UDP socket")
            val relayPort = relay.localPort
            out.write(
                byteArrayOf(
                    5, 0, 0, 1, 127, 0, 0, 1,
                    (relayPort ushr 8).toByte(), relayPort.toByte()
                )
            )
            out.flush()
            relay.soTimeout = 1000
            var engineAddress: InetAddress? = null
            var enginePort = -1
            val packetBuffer = ByteArray(65507)

            while (alive.get() && !client.isClosed && client.isConnected) {
                try {
                    val packet = DatagramPacket(packetBuffer, packetBuffer.size)
                    relay.receive(packet)
                    val payload = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)

                    if (packet.address.isLoopbackAddress) {
                        // Request from the local tun2socks engine.
                        if (payload.size < 10 || payload[0] != 0.toByte() ||
                            payload[1] != 0.toByte() || payload[2] != 0.toByte()) continue

                        val atyp = payload[3].toInt() and 0xff
                        var index = 4
                        val destination = when (atyp) {
                            1 -> {
                                if (payload.size < index + 4 + 2) continue
                                InetAddress.getByAddress(payload.copyOfRange(index, index + 4))
                                    .also { index += 4 }
                            }
                            3 -> {
                                if (payload.size <= index) continue
                                val length = payload[index++].toInt() and 0xff
                                if (payload.size < index + length + 2) continue
                                InetAddress.getByName(String(payload, index, length, Charsets.UTF_8))
                                    .also { index += length }
                            }
                            4 -> {
                                if (payload.size < index + 16 + 2) continue
                                InetAddress.getByAddress(payload.copyOfRange(index, index + 16))
                                    .also { index += 16 }
                            }
                            else -> continue
                        }
                        val destinationPort =
                            ((payload[index].toInt() and 0xff) shl 8) or
                                (payload[index + 1].toInt() and 0xff)

                        engineAddress = packet.address
                        enginePort = packet.port
                        val bodyOffset = index + 2
                        val bodyLength = payload.size - bodyOffset
                        if (bodyLength > 0) {
                            relay.send(
                                DatagramPacket(
                                    payload, bodyOffset, bodyLength,
                                    destination, destinationPort
                                )
                            )
                        }
                    } else {
                        // Response from an Internet destination: wrap it in
                        // the SOCKS5 UDP response header and return to engine.
                        val targetEngine = engineAddress ?: continue
                        if (enginePort <= 0) continue
                        val sourceBytes = packet.address.address
                        val atyp = if (sourceBytes.size == 16) 4 else 1
                        val header = byteArrayOf(0, 0, 0, atyp.toByte()) +
                            sourceBytes +
                            byteArrayOf((packet.port ushr 8).toByte(), packet.port.toByte())
                        val response = header + payload
                        relay.send(DatagramPacket(response, response.size, targetEngine, enginePort))
                    }
                } catch (_: SocketTimeoutException) {
                    // Periodically check whether the TCP association is still open.
                }
            }
        } finally {
            relay.close()
        }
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
