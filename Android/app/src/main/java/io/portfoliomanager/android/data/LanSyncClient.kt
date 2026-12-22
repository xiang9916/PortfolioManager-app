package io.portfoliomanager.android.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/** Mac 端二维码里的局域网同步会话。 */
data class LanSyncQrPayload(
    val v: Int,
    val dir: String,
    val host: String,
    val port: Int,
    val token: String,
    val device: String,
) {
    companion object {
        const val DIRECTION_MAC_TO_ANDROID = "mac_to_android"
        const val DIRECTION_ANDROID_TO_MAC = "android_to_mac"
    }
}

class LanSyncException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** 纯 JVM 的局域网同步客户端：二维码 JSON 解析 + 带令牌的 HTTP 拉取/推送。 */
object LanSyncClient {
    const val TIMEOUT_MILLIS = 10_000
    private const val ASSETS_PATH = "/api/v1/assets"
    private const val TOKEN_HEADER = "X-Sync-Token"

    fun parseQrPayload(text: String): LanSyncQrPayload {
        val cleaned = text.trim().removePrefix("\uFEFF")
        val root = try {
            SimpleJson.parse(cleaned) as? JsonValue.JsonObject
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("二维码内容不是有效的同步 JSON", error)
        } ?: throw IllegalArgumentException("二维码内容不是有效的同步 JSON")
        val version = root.lng("v")?.toInt() ?: throw IllegalArgumentException("同步二维码缺少版本号")
        if (version != 1) throw IllegalArgumentException("不支持的同步二维码版本：$version")
        val direction = root.str("dir")?.trim().orEmpty()
        if (direction != LanSyncQrPayload.DIRECTION_MAC_TO_ANDROID &&
            direction != LanSyncQrPayload.DIRECTION_ANDROID_TO_MAC
        ) {
            throw IllegalArgumentException("同步二维码方向无效")
        }
        val host = root.str("host")?.trim().orEmpty()
        if (host.isEmpty() || host.any { it.isWhitespace() || it == '/' || it == '#' || it == '@' }) {
            throw IllegalArgumentException("同步二维码中的主机地址无效")
        }
        val rawPort = root.lng("port") ?: throw IllegalArgumentException("同步二维码缺少端口")
        if (rawPort !in 1L..65535L) throw IllegalArgumentException("同步二维码端口无效")
        val token = root.str("token")?.trim().orEmpty()
        if (token.isEmpty()) throw IllegalArgumentException("同步二维码缺少访问令牌")
        val device = root.str("device")?.trim().orEmpty()
        return LanSyncQrPayload(
            v = version,
            dir = direction,
            host = host,
            port = rawPort.toInt(),
            token = token,
            device = device,
        )
    }

    /** 从 Mac 拉取仅含投资资产的 JSON；返回原始字节交给上层预览确认。 */
    fun fetchAssetsFromMac(payload: LanSyncQrPayload): ByteArray {
        requireDirection(payload, LanSyncQrPayload.DIRECTION_MAC_TO_ANDROID)
        val connection = openConnection(payload, ASSETS_PATH, "GET")
        try {
            val code = connection.responseCode
            if (code in 200..299) {
                val body = connection.inputStream.use { it.readBytes() }
                if (body.isEmpty()) throw LanSyncException("Mac 返回的资产数据为空")
                return body
            }
            connection.errorStream?.close()
            throw responseFailure(code, "拉取")
        } catch (error: LanSyncException) {
            throw error
        } catch (error: SocketTimeoutException) {
            throw LanSyncException("连接 Mac 超时，请确认设备在同一局域网后重试", error)
        } catch (error: IOException) {
            throw LanSyncException("无法连接 Mac（${payload.host}:${payload.port}），请确认设备在同一局域网", error)
        } finally {
            connection.disconnect()
        }
    }

    /** 将 Android 资产 JSON 推送到 Mac；Mac 端确认后才会覆盖。 */
    fun pushAssetsToMac(payload: LanSyncQrPayload, jsonBytes: ByteArray) {
        requireDirection(payload, LanSyncQrPayload.DIRECTION_ANDROID_TO_MAC)
        if (jsonBytes.isEmpty()) throw LanSyncException("资产同步数据为空")
        val connection = openConnection(payload, ASSETS_PATH, "POST")
        try {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setFixedLengthStreamingMode(jsonBytes.size)
            connection.outputStream.use { it.write(jsonBytes) }
            val code = connection.responseCode
            if (code in 200..299) {
                connection.inputStream?.close()
                return
            }
            connection.errorStream?.close()
            throw responseFailure(code, "推送")
        } catch (error: LanSyncException) {
            throw error
        } catch (error: SocketTimeoutException) {
            throw LanSyncException("连接 Mac 超时，请确认设备在同一局域网后重试", error)
        } catch (error: IOException) {
            throw LanSyncException("无法连接 Mac（${payload.host}:${payload.port}），请确认设备在同一局域网", error)
        } finally {
            connection.disconnect()
        }
    }

    private fun requireDirection(payload: LanSyncQrPayload, expected: String) {
        if (payload.dir != expected) {
            val wanted = if (expected == LanSyncQrPayload.DIRECTION_MAC_TO_ANDROID) "从 Mac 接收资产" else "向 Mac 推送资产"
            throw LanSyncException("同步二维码方向不匹配，当前操作需要「$wanted」二维码")
        }
    }

    private fun openConnection(payload: LanSyncQrPayload, path: String, method: String): HttpURLConnection {
        val host = if (payload.host.contains(':') && !payload.host.startsWith("[")) "[${payload.host}]" else payload.host
        val url = URL("http://$host:${payload.port}$path")
        return (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = TIMEOUT_MILLIS
            readTimeout = TIMEOUT_MILLIS
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty(TOKEN_HEADER, payload.token)
            setRequestProperty("Accept", "application/json")
        }
    }

    private fun responseFailure(code: Int, action: String): LanSyncException = when (code) {
        401, 403 -> LanSyncException("同步令牌无效或已过期（HTTP $code），请在 Mac 端重新生成二维码")
        404 -> LanSyncException("Mac 端同步接口不存在（HTTP 404），请确认 Mac 端版本")
        else -> LanSyncException("Mac 拒绝了资产${action}（HTTP $code）")
    }
}
