package com.Lilith.FMusic.dango.music

import com.Lilith.FMusic.dango.DangoLogger
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Client-side HTTP gateway adapter for NeteaseCloudMusicApiEnhanced.
 */
internal object NeteaseEnhancedClient {

    const val BASE_URL = "https://api.ylnpf.cn"

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun normalizeEndpoint(endpoint: String): String =
        if (endpoint.startsWith("/")) endpoint else "/$endpoint"

    fun getJson(
        endpoint: String,
        params: Map<String, String> = emptyMap(),
        cookie: String = "",
        active: () -> Boolean = { true },
    ): JsonObject? {
        if (!active()) throw java.util.concurrent.CancellationException()
        val query = LinkedHashMap<String, String>()
        query["randomCNIP"] = "true"
        query.putAll(params)
        if (cookie.isNotBlank()) {
            query["cookie"] = cookie
            query["timestamp"] = System.currentTimeMillis().toString()
        }
        val sb = StringBuilder(BASE_URL).append(normalizeEndpoint(endpoint))
        if (query.isNotEmpty()) {
            var first = true
            for ((k, v) in query) {
                sb.append(if (first) '?' else '&')
                first = false
                sb.append(enc(k)).append('=').append(enc(v))
            }
        }
        return executeJson("GET", sb.toString(), null, active)
    }

    fun postJson(
        endpoint: String,
        params: Map<String, String> = emptyMap(),
        cookie: String = "",
        active: () -> Boolean = { true },
    ): JsonObject? {
        if (!active()) throw java.util.concurrent.CancellationException()
        val url = "$BASE_URL${normalizeEndpoint(endpoint)}?randomCNIP=true&timestamp=${System.currentTimeMillis()}"
        val form = LinkedHashMap<String, String>(params)
        if (cookie.isNotBlank()) {
            form["cookie"] = cookie
        }
        val body = form.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
        return executeJson("POST", url, body, active)
    }

    /**
     * Resolve full-length audio URL via /meting/ without requiring VIP or custom headers.
     */
    fun resolveMetingUrl(
        id: Long,
        quality: NeteaseQuality = NeteaseQuality.LOSSLESS,
        active: () -> Boolean = { true },
    ): NeteaseApi.SongUrl? {
        if (!active()) throw java.util.concurrent.CancellationException()
        val br = when (quality) {
            NeteaseQuality.STANDARD -> 128
            NeteaseQuality.HIGHER -> 192
            NeteaseQuality.EXHIGH -> 320
            NeteaseQuality.LOSSLESS, NeteaseQuality.HIRES, NeteaseQuality.MASTER -> 2000
        }
        val url = "$BASE_URL/meting/?type=url&id=$id&br=$br"
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            val code = conn.responseCode
            if (code !in 300..399) {
                DangoLogger.info("NetEase meting stage={} status={}", br, code)
                return null
            }
            val loc = conn.getHeaderField("Location")?.trim().orEmpty()
            if (loc.isEmpty()) return null
            val resolved = URL(URL(url), loc).toString()
            val uri = try { java.net.URI(resolved) } catch (_: Exception) { return null }
            if (uri.scheme !in listOf("http", "https") || uri.host.isNullOrEmpty() || uri.userInfo != null) return null
            val path = uri.path.orEmpty().lowercase(java.util.Locale.ROOT)
            val ext = path.substringAfterLast('.', "")
            if (ext.isNotEmpty() && ext !in setOf("mp3", "ogg", "vorbis", "flac")) {
                DangoLogger.info("NetEase meting stage={} skipped unsupported format={}", br, ext)
                return null
            }
            val inferredQuality = when {
                ext == "flac" -> AudioQuality.LOSSLESS
                br >= 320 -> AudioQuality.HIGH
                else -> AudioQuality.STANDARD
            }
            DangoLogger.info("NetEase meting stage={} resolved format={} quality={}", br, ext.ifEmpty { "unknown" }, inferredQuality.key)
            return NeteaseApi.SongUrl(resolved, trialOnly = false, quality = inferredQuality)
        } catch (e: Exception) {
            DangoLogger.warn("NetEase meting request failed: {}", e.toString())
            return null
        } finally {
            conn.disconnect()
        }
    }

    private fun executeJson(
        method: String,
        url: String,
        formBody: String?,
        active: () -> Boolean,
    ): JsonObject? {
        val text = try {
            executeOnce(method, url, formBody, active)
        } catch (e: java.net.SocketException) {
            if (!(e.message ?: "").contains("reset", ignoreCase = true)) throw e
            if (!active()) throw java.util.concurrent.CancellationException()
            DangoLogger.warn("NetEase gateway connection reset, retrying once")
            Thread.sleep(300)
            executeOnce(method, url, formBody, active)
        } ?: return null
        if (text.isBlank()) return null
        val parsed = try {
            JsonParser().parse(text)
        } catch (e: Exception) {
            DangoLogger.warn("NetEase gateway returned non-JSON response for {}: {}", url.substringBefore('?'), e.toString())
            return null
        }
        return if (parsed.isJsonObject) parsed.asJsonObject else null
    }

    private fun executeOnce(
        method: String,
        url: String,
        formBody: String?,
        active: () -> Boolean,
    ): String? {
        if (!active()) throw java.util.concurrent.CancellationException()
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Accept-Encoding", "identity")
            if (formBody != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                conn.outputStream.use { it.write(formBody.toByteArray(StandardCharsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            if (stream == null) return null
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            stream.use { input ->
                while (true) {
                    if (!active()) throw java.util.concurrent.CancellationException()
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
            return String(out.toByteArray(), StandardCharsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }
}
