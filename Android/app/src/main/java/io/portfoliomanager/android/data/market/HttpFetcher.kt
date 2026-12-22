package io.portfoliomanager.android.data.market

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

data class HttpResponse(val statusCode: Int, val body: String)

fun interface HttpTextFetcher {
    fun get(url: String, headers: Map<String, String>): HttpResponse
}

class UrlConnectionHttpFetcher(
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 15_000,
) : HttpTextFetcher {
    override fun get(url: String, headers: Map<String, String>): HttpResponse {
        var currentUrl = URL(url)
        repeat(MAX_REDIRECTS + 1) { redirectCount ->
            val connection = currentUrl.openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeoutMs
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = false
                for ((name, value) in headers) connection.setRequestProperty(name, value)
                val status = connection.responseCode
                if (status in 300..399) {
                    val location = connection.getHeaderField("Location")
                    if (!location.isNullOrBlank()) {
                        if (redirectCount == MAX_REDIRECTS) {
                            throw IOException("HTTP redirect limit exceeded: $url")
                        }
                        currentUrl = URL(currentUrl, location)
                        return@repeat
                    }
                }
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                return HttpResponse(status, body)
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("HTTP redirect limit exceeded: $url")
    }

    private companion object {
        const val MAX_REDIRECTS = 10
    }
}
