package com.rentalx.playa.net

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.nio.channels.SocketChannel
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * A VLESS endpoint the listener pasted, and the client side of it.
 *
 * VLESS itself is small: a fixed header naming the target, then a byte pipe.
 * The transports around it are where the complexity lives, so this accepts the
 * shape that covers ordinary hosted keys - TCP with TLS, no Reality, no
 * WebSocket - and refuses the rest loudly instead of failing in a way that looks
 * like a broken network. Traffic for this app is then tunnelled by
 * [DesyncProxy]: every CONNECT becomes one VLESS request to the same server.
 *
 * That is deliberately narrower than a VPN. It does not create a tunnel for the
 * phone, it only carries this app's music traffic, which is exactly what the
 * listener asked for and avoids needing a userspace TCP stack.
 */
data class VlessEndpoint(
    val uuid: String,
    val host: String,
    val port: Int,
    val sni: String?,
    val tls: Boolean,
    val name: String?,
) {
    /** `host:port`, for a status line that does not leak the key. */
    val label: String get() = (name?.takeIf { it.isNotBlank() } ?: host) + ":" + port
}

object Vless {

    /**
     * Parses `vless://uuid@host:port?...#name`.
     *
     * Only parameters that change the wire format are honoured. Anything that
     * would need machinery this client does not have is rejected with a reason,
     * because a key that silently connects nowhere is worse than a refusal.
     */
    fun parse(link: String): Result<VlessEndpoint> {
        val trimmed = link.trim()
        if (!trimmed.startsWith("vless://", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Это не VLESS-ключ"))
        }
        val uri = runCatching { URI(trimmed) }
            .getOrElse { return Result.failure(IllegalArgumentException("Ключ не разбирается")) }
        val uuid = uri.userInfo?.substringBefore(':')?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalArgumentException("В ключе нет UUID"))
        if (uuidBytes(uuid) == null) {
            return Result.failure(IllegalArgumentException("UUID в ключе некорректен"))
        }
        val host = uri.host?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalArgumentException("В ключе нет адреса сервера"))
        val port = if (uri.port > 0) uri.port else 443

        val query = parseQuery(uri.rawQuery)
        val transport = query["type"]?.lowercase() ?: "tcp"
        if (transport != "tcp") {
            return Result.failure(
                IllegalArgumentException("Транспорт «$transport» не поддерживается: нужен type=tcp"),
            )
        }
        val security = query["security"]?.lowercase() ?: "none"
        if (security != "tls" && security != "none") {
            return Result.failure(
                IllegalArgumentException("Шифрование «$security» не поддерживается: нужен security=tls"),
            )
        }
        val flow = query["flow"].orEmpty()
        if (flow.isNotEmpty()) {
            return Result.failure(
                IllegalArgumentException("flow=$flow не поддерживается: уберите flow из ключа"),
            )
        }
        return Result.success(
            VlessEndpoint(
                uuid = uuid,
                host = host,
                port = port,
                sni = query["sni"]?.takeIf { it.isNotBlank() },
                tls = security == "tls",
                name = uri.fragment?.takeIf { it.isNotBlank() }?.let(::decodeComponent),
            ),
        )
    }

    /** Opens a tunnel to [targetHost]:[targetPort] through [endpoint]. */
    fun connect(endpoint: VlessEndpoint, targetHost: String, targetPort: Int): Socket {
        var plain: Socket? = null
        var socket: Socket? = null
        try {
            val raw = Socket().also { plain = it; socket = it }
            raw.connect(InetSocketAddress(endpoint.host, endpoint.port), 15_000)
            val connected: Socket = if (endpoint.tls) {
                raw.soTimeout = 15_000
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                val sniHost = endpoint.sni ?: endpoint.host
                val secure = factory.createSocket(raw, sniHost, endpoint.port, true) as SSLSocket
                socket = secure
                val parameters = secure.sslParameters
                parameters.serverNames = listOf(SNIHostName(sniHost))
                parameters.endpointIdentificationAlgorithm = "HTTPS"
                secure.sslParameters = parameters
                secure.startHandshake()
                secure
            } else {
                raw
            }
            val header = requestHeader(endpoint, targetHost, targetPort)
            val out: OutputStream = connected.getOutputStream()
            out.write(header)
            out.flush()
            return VlessSocket(connected)
        } catch (failure: Throwable) {
            runCatching { socket?.close() }
            if (plain !== socket) runCatching { plain?.close() }
            throw failure
        }
    }

    /**
     * Wraps [input] so the VLESS response header (version `0x00`, 1-byte addon
     * length, and that many addon bytes) is stripped lazily on the first read.
     */
    fun responseInputStream(input: InputStream): InputStream = VlessResponseInputStream(input)

    /** Reads and validates the VLESS server response header from [input]. */
    internal fun stripResponseHeader(input: InputStream) {
        val version = input.read()
        if (version < 0) throw IOException("VLESS response truncated before version")
        if (version != 0x00) throw IOException("Unsupported VLESS response version: $version")
        val addonLen = input.read()
        if (addonLen < 0) throw IOException("VLESS response truncated before addon length")
        var remaining = addonLen
        if (remaining > 0) {
            val scratch = ByteArray(minOf(remaining, 256))
            while (remaining > 0) {
                val read = input.read(scratch, 0, minOf(remaining, scratch.size))
                if (read < 0) throw IOException("VLESS response truncated in addons")
                remaining -= read
            }
        }
    }

    /**
     * The VLESS request header for one proxied connection.
     *
     * Address type follows what the target is: a domain when the client asked by
     * name, which keeps DNS at the exit side and is what every server expects,
     * and a literal otherwise.
     */
    fun requestHeader(endpoint: VlessEndpoint, targetHost: String, targetPort: Int): ByteArray {
        val uuid = uuidBytes(endpoint.uuid)
            ?: throw IllegalArgumentException("UUID в ключе некорректен")
        val address = targetHost.trim()
        val ipv4 = parseIpv4(address)
        val ipv6 = if (ipv4 == null) parseIpv6(address) else null
        val payload = when {
            ipv4 != null -> byteArrayOf(0x01) + ipv4
            ipv6 != null -> byteArrayOf(0x03) + ipv6
            else -> {
                val bytes = address.toByteArray(Charsets.UTF_8)
                require(bytes.size <= 255) { "Target host exceeds 255 bytes: ${bytes.size}" }
                byteArrayOf(0x02, bytes.size.toByte()) + bytes
            }
        }
        return byteArrayOf(
            0x00,                       // protocol version
        ) + uuid + byteArrayOf(
            0x00,                       // no addons
            0x01,                       // command: TCP
        ) + byteArrayOf((targetPort shr 8).toByte(), (targetPort and 0xff).toByte()) + payload
    }

    /** Hyphenated or bare hex UUID to the sixteen bytes VLESS authenticates with. */
    fun uuidBytes(uuid: String): ByteArray? {
        val hex = uuid.replace("-", "").trim()
        if (hex.length != 32 || !hex.all { it.isLetterOrDigit() }) return null
        val out = ByteArray(16)
        for (index in 0 until 16) {
            val value = hex.substring(index * 2, index * 2 + 2).toIntOrNull(16) ?: return null
            out[index] = value.toByte()
        }
        return out
    }

    private fun parseIpv4(text: String): ByteArray? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        parts.forEachIndexed { index, part ->
            val value = part.toIntOrNull()?.takeIf { it in 0..255 } ?: return null
            bytes[index] = value.toByte()
        }
        return bytes
    }

    private fun parseIpv6(text: String): ByteArray? {
        if (!text.contains(':')) return null
        return runCatching { InetAddress.getByName(text) }
            .getOrNull()
            ?.address
            ?.takeIf { it.size == 16 }
    }

    private fun parseQuery(raw: String?): Map<String, String> =
        raw.orEmpty().split('&').mapNotNull { pair ->
            if (pair.isBlank()) return@mapNotNull null
            val key = pair.substringBefore('=').lowercase()
            val value = decodeComponent(pair.substringAfter('=', ""))
            key to value
        }.toMap()

    private fun decodeComponent(value: String): String =
        runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private class VlessResponseInputStream(private val raw: InputStream) : InputStream() {
        @Volatile
        private var headerStripped = false

        private fun ensureHeaderStripped() {
            if (headerStripped) return
            synchronized(this) {
                if (!headerStripped) {
                    stripResponseHeader(raw)
                    headerStripped = true
                }
            }
        }

        override fun read(): Int {
            ensureHeaderStripped()
            return raw.read()
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            ensureHeaderStripped()
            return raw.read(b, off, len)
        }

        override fun available(): Int = if (headerStripped) raw.available() else 0

        override fun close() = raw.close()
    }

    /**
     * Delegates every socket operation to [delegate] while wrapping
     * [getInputStream] in [VlessResponseInputStream] once.
     */
    private class VlessSocket(private val delegate: Socket) : Socket() {
        private val wrappedInput: InputStream by lazy {
            VlessResponseInputStream(delegate.getInputStream())
        }

        override fun getInputStream(): InputStream = wrappedInput
        override fun getOutputStream(): OutputStream = delegate.getOutputStream()
        override fun close() = delegate.close()
        override fun shutdownInput() = delegate.shutdownInput()
        override fun shutdownOutput() = delegate.shutdownOutput()
        override fun isClosed(): Boolean = delegate.isClosed
        override fun isConnected(): Boolean = delegate.isConnected
        override fun isBound(): Boolean = delegate.isBound
        override fun isInputShutdown(): Boolean = delegate.isInputShutdown
        override fun isOutputShutdown(): Boolean = delegate.isOutputShutdown
        override fun setSoTimeout(timeout: Int) { delegate.soTimeout = timeout }
        override fun getSoTimeout(): Int = delegate.soTimeout
        override fun setTcpNoDelay(on: Boolean) { delegate.tcpNoDelay = on }
        override fun getTcpNoDelay(): Boolean = delegate.tcpNoDelay
        override fun setKeepAlive(on: Boolean) { delegate.keepAlive = on }
        override fun getKeepAlive(): Boolean = delegate.keepAlive
        override fun setSoLinger(on: Boolean, linger: Int) = delegate.setSoLinger(on, linger)
        override fun getSoLinger(): Int = delegate.soLinger
        override fun setSendBufferSize(size: Int) { delegate.sendBufferSize = size }
        override fun getSendBufferSize(): Int = delegate.sendBufferSize
        override fun setReceiveBufferSize(size: Int) { delegate.receiveBufferSize = size }
        override fun getReceiveBufferSize(): Int = delegate.receiveBufferSize
        override fun setOOBInline(on: Boolean) { delegate.oobInline = on }
        override fun getOOBInline(): Boolean = delegate.oobInline
        override fun sendUrgentData(data: Int) = delegate.sendUrgentData(data)
        override fun setTrafficClass(tc: Int) { delegate.trafficClass = tc }
        override fun getTrafficClass(): Int = delegate.trafficClass
        override fun setReuseAddress(on: Boolean) { delegate.reuseAddress = on }
        override fun getReuseAddress(): Boolean = delegate.reuseAddress
        override fun setPerformancePreferences(connectionTime: Int, latency: Int, bandwidth: Int) =
            delegate.setPerformancePreferences(connectionTime, latency, bandwidth)
        override fun getInetAddress(): InetAddress = delegate.inetAddress
        override fun getLocalAddress(): InetAddress = delegate.localAddress
        override fun getPort(): Int = delegate.port
        override fun getLocalPort(): Int = delegate.localPort
        override fun getRemoteSocketAddress(): SocketAddress = delegate.remoteSocketAddress
        override fun getLocalSocketAddress(): SocketAddress = delegate.localSocketAddress
        override fun getChannel(): SocketChannel? = delegate.channel
        override fun connect(endpoint: SocketAddress) = delegate.connect(endpoint)
        override fun connect(endpoint: SocketAddress, timeout: Int) = delegate.connect(endpoint, timeout)
        override fun bind(bindpoint: SocketAddress?) = delegate.bind(bindpoint)
        override fun toString(): String = delegate.toString()
    }
}
