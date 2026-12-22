package io.portfoliomanager.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicReference

/** 局域网扫码同步客户端：虚构令牌/主机/数据，本地回环 ServerSocket HTTP 服务。 */
class LanSyncClientTest {
    private val macToAndroid = """{"v":1,"dir":"mac_to_android","host":"192.168.10.20","port":54321,"token":"fixture-token-mac","device":"Fixture-Mac"}"""

    private data class Request(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    )
    private data class Response(val status: Int, val body: ByteArray = "{}".toByteArray())

    /** JDK 内置 HttpServer 不在 Android 单测类路径，这里直接用 ServerSocket 实现最小 HTTP/1.1。 */
    private class LocalHttpServer(private val responder: (Request) -> Response) : AutoCloseable {
        private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = socket.localPort
        private val worker = Thread({
            while (!socket.isClosed) {
                try {
                    socket.accept().use { client -> handle(client) }
                } catch (_: SocketException) {
                    if (!socket.isClosed) continue else break
                }
            }
        }, "fixture-lan-http").apply { isDaemon = true; start() }

        private fun handle(client: Socket) {
            val input = BufferedInputStream(client.getInputStream())
            val head = readHeaderLines(input)
            if (head.isEmpty()) return
            val parts = head.first().split(' ')
            val headers = LinkedHashMap<String, String>()
            for (line in head.drop(1)) {
                val index = line.indexOf(':')
                if (index > 0) headers[line.substring(0, index).trim().lowercase()] = line.substring(index + 1).trim()
            }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            val body = ByteArray(length)
            var offset = 0
            while (offset < length) {
                val count = input.read(body, offset, length - offset)
                if (count < 0) break
                offset += count
            }
            val request = Request(parts.getOrElse(0) { "" }, parts.getOrElse(1) { "" }, headers, body)
            val response = responder(request)
            val reason = when (response.status) {
                200 -> "OK"
                401 -> "Unauthorized"
                403 -> "Forbidden"
                else -> "Error"
            }
            val headBytes = ("HTTP/1.1 ${response.status} $reason\r\n" +
                "Content-Type: application/json\r\nContent-Length: ${response.body.size}\r\n" +
                "Connection: close\r\n\r\n").toByteArray(Charsets.UTF_8)
            client.getOutputStream().apply {
                write(headBytes)
                if (response.body.isNotEmpty()) write(response.body)
                flush()
            }
        }

        private fun readHeaderLines(input: BufferedInputStream): List<String> {
            val lines = ArrayList<String>()
            val line = ByteArrayOutputStream()
            while (true) {
                val value = input.read()
                if (value < 0) break
                if (value == '\n'.code) {
                    val text = line.toString("UTF-8").trimEnd('\r')
                    if (text.isEmpty()) break
                    lines += text
                    line.reset()
                } else {
                    line.write(value)
                }
            }
            return lines
        }

        override fun close() {
            runCatching { socket.close() }
            runCatching { worker.join(2000) }
        }
    }

    private fun withServer(responder: (Request) -> Response, block: (Int) -> Unit) {
        LocalHttpServer(responder).use { server -> block(server.port) }
    }

    private fun payload(dir: String, port: Int) = LanSyncQrPayload(
        v = 1, dir = dir, host = "127.0.0.1", port = port, token = "fixture-token", device = "Fixture-Mac",
    )

    private fun expectLanSyncError(block: () -> Unit): String {
        try {
            block()
        } catch (error: LanSyncException) {
            return error.message.orEmpty()
        }
        fail("expected LanSyncException")
        return ""
    }

    private fun expectIllegalArgument(block: () -> Unit) {
        try {
            block()
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message!!.isNotBlank())
            return
        }
        fail("expected IllegalArgumentException")
    }

    @Test
    fun parsesMacAndAndroidQrPayloads() {
        val mac = LanSyncClient.parseQrPayload(macToAndroid)
        assertEquals(1, mac.v)
        assertEquals("mac_to_android", mac.dir)
        assertEquals("192.168.10.20", mac.host)
        assertEquals(54321, mac.port)
        assertEquals("fixture-token-mac", mac.token)
        assertEquals("Fixture-Mac", mac.device)

        val androidText = """{"v":1,"dir":"android_to_mac","host":"10.0.0.8","port":8080,"token":"fixture-push","device":"Fixture-Android"}"""
        val android = LanSyncClient.parseQrPayload(androidText)
        assertEquals("android_to_mac", android.dir)
        assertEquals("Fixture-Android", android.device)
    }

    @Test
    fun rejectsInvalidQrPayloadsWithChineseReasons() {
        expectIllegalArgument { LanSyncClient.parseQrPayload("not-json") }
        expectIllegalArgument { LanSyncClient.parseQrPayload("[]") }
        expectIllegalArgument { LanSyncClient.parseQrPayload("{\"v\":2,\"dir\":\"mac_to_android\",\"host\":\"127.0.0.1\",\"port\":1,\"token\":\"t\",\"device\":\"d\"}") }
        expectIllegalArgument { LanSyncClient.parseQrPayload("{\"v\":1,\"dir\":\"other\",\"host\":\"127.0.0.1\",\"port\":1,\"token\":\"t\"}") }
        expectIllegalArgument { LanSyncClient.parseQrPayload("{\"v\":1,\"dir\":\"mac_to_android\",\"host\":\"127.0.0.1\",\"port\":0,\"token\":\"t\"}") }
        expectIllegalArgument { LanSyncClient.parseQrPayload("{\"v\":1,\"dir\":\"mac_to_android\",\"host\":\"127.0.0.1\",\"port\":80,\"token\":\"\"}") }
    }

    @Test
    fun fetchesAssetsWithTokenFromLocalHttpServer() {
        val body = "{\"schema_version\":11,\"device_name\":\"Fixture-Mac\",\"assets\":[]}".toByteArray()
        val seen = AtomicReference<Request>()
        withServer({ request ->
            seen.set(request)
            Response(200, body)
        }) { port ->
            val fetched = LanSyncClient.fetchAssetsFromMac(payload("mac_to_android", port))
            assertEquals(body.toList(), fetched.toList())
        }
        assertEquals("GET", seen.get().method)
        assertEquals("/api/v1/assets", seen.get().path)
        assertEquals("fixture-token", seen.get().headers["x-sync-token"])
    }

    @Test
    fun fetchReportsInvalidTokenFor401And403() {
        for (status in listOf(401, 403)) {
            withServer({ Response(status, "denied".toByteArray()) }) { port ->
                val message = expectLanSyncError {
                    LanSyncClient.fetchAssetsFromMac(payload("mac_to_android", port))
                }
                assertTrue(message, message.contains("令牌"))
            }
        }
    }

    @Test
    fun fetchReportsUnreachableHostInChinese() {
        val closedPort = ServerSocket(0).use { it.localPort }
        val message = expectLanSyncError {
            LanSyncClient.fetchAssetsFromMac(payload("mac_to_android", closedPort))
        }
        assertTrue(message, message.contains("无法连接 Mac"))
    }

    @Test
    fun fetchRejectsWrongDirection() {
        val message = expectLanSyncError {
            LanSyncClient.fetchAssetsFromMac(payload("android_to_mac", 1))
        }
        assertTrue(message, message.contains("方向"))
    }

    @Test
    fun pushPostsJsonWithTokenToLocalHttpServer() {
        val json = "{\"schema_version\":11,\"device_name\":\"Fixture-Android\",\"assets\":[]}".toByteArray()
        val seen = AtomicReference<Request>()
        withServer({ request ->
            seen.set(request)
            Response(200, "{\"ok\":true}".toByteArray())
        }) { port ->
            LanSyncClient.pushAssetsToMac(payload("android_to_mac", port), json)
        }
        assertEquals("POST", seen.get().method)
        assertEquals("/api/v1/assets", seen.get().path)
        assertEquals("fixture-token", seen.get().headers["x-sync-token"])
        assertTrue(seen.get().headers["content-type"].orEmpty().startsWith("application/json"))
        assertEquals(json.toList(), seen.get().body.toList())
    }

    @Test
    fun pushReportsInvalidTokenAndWrongDirection() {
        withServer({ Response(403, "denied".toByteArray()) }) { port ->
            val message = expectLanSyncError {
                LanSyncClient.pushAssetsToMac(payload("android_to_mac", port), "{}".toByteArray())
            }
            assertTrue(message, message.contains("令牌"))
        }
        val wrong = expectLanSyncError {
            LanSyncClient.pushAssetsToMac(payload("mac_to_android", 1), "{}".toByteArray())
        }
        assertTrue(wrong, wrong.contains("方向"))
    }
}
