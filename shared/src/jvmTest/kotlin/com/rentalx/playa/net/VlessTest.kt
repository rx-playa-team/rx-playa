package com.rentalx.playa.net

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class VlessTest {

    private val uuid = "b831381d-6324-4d53-ad4f-8cda48b30811"

    @Test
    fun `parses a tls tcp key and keeps the label`() {
        val parsed = Vless.parse(
            "vless://$uuid@example.com:8443?security=tls&type=tcp&sni=edge.example.com#My%20Node",
        )
        val endpoint = parsed.getOrNull()
        assertNotNull(endpoint)
        assertEquals("example.com", endpoint!!.host)
        assertEquals(8443, endpoint.port)
        assertEquals("edge.example.com", endpoint.sni)
        assertTrue(endpoint.tls)
        assertEquals("My Node", endpoint.name)
    }

    @Test
    fun `refuses transports and securities this client cannot speak`() {
        assertTrue(Vless.parse("vless://$uuid@host:443?security=reality&type=tcp").isFailure)
        assertTrue(Vless.parse("vless://$uuid@host:443?security=tls&type=ws").isFailure)
        assertTrue(Vless.parse("vless://$uuid@host:443?security=tls&type=tcp&flow=xtls-rprx-vision").isFailure)
        assertTrue(Vless.parse("vless://not-a-uuid@host:443?security=tls").isFailure)
        assertTrue(Vless.parse("https://example.com").isFailure)
    }

    @Test
    fun `request header names the target and authenticates with the uuid`() {
        val endpoint = Vless.parse("vless://$uuid@host:443?security=tls").getOrThrow()
        val header = Vless.requestHeader(endpoint, "music.youtube.com", 443)

        assertArrayEquals(Vless.uuidBytes(uuid), header.copyOfRange(1, 17))
        assertEquals(0, header[17].toInt())          // no addons
        assertEquals(1, header[18].toInt())          // TCP command
        assertEquals(0x01, header[19].toInt() and 0xff) // 443 high byte
        assertEquals(0xBB, header[20].toInt() and 0xff) // 443 low byte
        assertEquals(0x02, header[21].toInt())       // domain address type
        assertEquals(17, header[22].toInt())         // "music.youtube.com" length
        assertEquals("music.youtube.com", String(header.copyOfRange(23, 40), Charsets.UTF_8))
    }

    @Test
    fun `ipv4 targets use the literal address type`() {
        val endpoint = Vless.parse("vless://$uuid@host:443?security=tls").getOrThrow()
        val header = Vless.requestHeader(endpoint, "203.0.113.9", 80)
        assertEquals(0x01, header[21].toInt())
        assertArrayEquals(byteArrayOf(203.toByte(), 0, 113.toByte(), 9), header.copyOfRange(22, 26))
    }

    @Test
    fun `uuid parsing rejects malformed values`() {
        assertNull(Vless.uuidBytes("b831381d-6324-4d53-ad4f"))
        assertNull(Vless.uuidBytes("zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz"))
        assertFalse(Vless.parse("vless://b831381d-6324-4d53-ad4f-8cda48b30811@host:443").isFailure)
    }

    @Test
    fun `request header rejects domain longer than 255 bytes`() {
        val endpoint = Vless.parse("vless://$uuid@host:443?security=tls").getOrThrow()
        val tooLong = "a".repeat(256)
        assertThrows(IllegalArgumentException::class.java) {
            Vless.requestHeader(endpoint, tooLong, 443)
        }
        val maxLen = "a".repeat(255)
        val header = Vless.requestHeader(endpoint, maxLen, 443)
        assertEquals(255, header[22].toInt() and 0xff)
    }

    @Test
    fun `response stream strips zero-addon header lazily`() {
        val payload = "HTTP/1.1 200 OK\r\n\r\nhello".toByteArray()
        val raw = byteArrayOf(0x00, 0x00) + payload
        val stream = Vless.responseInputStream(ByteArrayInputStream(raw))
        assertArrayEquals(payload, stream.readBytes())
    }

    @Test
    fun `response stream strips non-zero and unsigned-byte addons`() {
        val addons = ByteArray(140) { (it and 0xff).toByte() }
        val payload = "payload-bytes".toByteArray()
        val raw = byteArrayOf(0x00, addons.size.toByte()) + addons + payload
        val stream = Vless.responseInputStream(ByteArrayInputStream(raw))
        val first = stream.read()
        assertEquals('p'.code, first)
        val rest = stream.readBytes()
        assertEquals("ayload-bytes", String(rest))
    }

    @Test
    fun `response stream rejects wrong version and truncated headers`() {
        val wrongVersion = Vless.responseInputStream(ByteArrayInputStream(byteArrayOf(0x01, 0x00, 0x41)))
        assertThrows(IOException::class.java) { wrongVersion.read() }

        val empty = Vless.responseInputStream(ByteArrayInputStream(byteArrayOf()))
        assertThrows(IOException::class.java) { empty.read(ByteArray(8)) }

        val versionOnly = Vless.responseInputStream(ByteArrayInputStream(byteArrayOf(0x00)))
        assertThrows(IOException::class.java) { versionOnly.read() }

        val truncatedAddons = Vless.responseInputStream(ByteArrayInputStream(byteArrayOf(0x00, 0x05, 0x01, 0x02)))
        assertThrows(IOException::class.java) { truncatedAddons.read() }
    }

    @Test
    fun `connect strips server response header on socket input stream`() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val serverThread = thread(isDaemon = true) {
                server.accept().use { peer ->
                    val inBytes = peer.getInputStream()
                    // Read fixed portion of VLESS request header (1 + 16 + 1 + 1 + 2 + 1 + 1 + 11)
                    val req = ByteArray(34)
                    var off = 0
                    while (off < req.size) {
                        val n = inBytes.read(req, off, req.size - off)
                        if (n < 0) break
                        off += n
                    }
                    val out = peer.getOutputStream()
                    out.write(byteArrayOf(0x00, 0x03, 0x11, 0x22, 0x33) + "pong".toByteArray())
                    out.flush()
                }
            }
            val endpoint = VlessEndpoint(
                uuid = uuid,
                host = "127.0.0.1",
                port = server.localPort,
                sni = null,
                tls = false,
                name = null,
            )
            Vless.connect(endpoint, "example.com", 443).use { socket ->
                assertEquals("pong", String(socket.getInputStream().readBytes()))
            }
            serverThread.join(2_000)
        }
    }
}
