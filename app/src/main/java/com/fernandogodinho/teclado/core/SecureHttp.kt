package com.fernandogodinho.teclado.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * The only way this app talks to the network.
 *
 * - HTTPS only (cleartext is also disabled by the network security config).
 * - Every hop, including redirects, must stay on an allowlisted host: Hugging Face for model
 *   files and this project's GitHub for updates. Nothing else can ever be contacted.
 * - No cookies, no credentials, a generic User-Agent and nothing about the user in requests.
 * - Responses that are read into memory are capped in size.
 *
 * The keyboard (input method) itself never calls this class: typed or dictated text never
 * reaches any network code path.
 */
object SecureHttp {

    /** Hosts allowed to serve model files (Hugging Face and its CDN). */
    private val modelHosts = listOf("huggingface.co", "hf.co")

    private fun isSafe(url: URL): Boolean = url.protocol == "https" && url.userInfo == null && (url.port == -1 || url.port == 443)

    private fun host(url: URL): String = url.host.lowercase().trimEnd('.')

    private val models: (URL) -> Boolean = { url ->
        isSafe(url) && host(url).let { h -> modelHosts.any { h == it || h.endsWith(".$it") } }
    }

    /** The author's own repositories on github.com, and the servers where GitHub stores their files. */
    private val project: (URL) -> Boolean = { url ->
        isSafe(url) && host(url).let { h ->
            h == "github.com" && url.path.startsWith("/${ProjectInfo.GITHUB_OWNER}/") && ".." !in url.path && "%2" !in url.path || h.endsWith(".githubusercontent.com")
        }
    }

    fun isAllowedModelUrl(url: String): Boolean = runCatching { models(URL(url)) }.getOrDefault(false)
    fun isAllowedProjectUrl(url: String): Boolean = runCatching { project(URL(url)) }.getOrDefault(false)

    /** Opens a GET request for a model file, following redirects only within the allowlist. */
    fun openModel(url: String, rangeStart: Long): HttpURLConnection =
        open(url, models, rangeStart, accept = "application/octet-stream")

    /** Downloads a small text document (e.g. JSON) from the project's repository. */
    fun fetchText(url: String, maxBytes: Int): String {
        val c = open(url, project, 0, accept = "application/json")
        try {
            if (c.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${c.responseCode}")
            val declared = c.contentLengthLong
            if (declared > maxBytes) throw IOException("Resposta grande demais")
            c.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw IOException("Resposta grande demais")
                }
                return out.toString(Charsets.UTF_8.name())
            }
        } finally {
            c.disconnect()
        }
    }

    private fun open(url: String, allowed: (URL) -> Boolean, rangeStart: Long, accept: String): HttpURLConnection {
        var current = URL(url)
        repeat(MAX_REDIRECTS) {
            if (!allowed(current)) throw SecurityException("Destino não permitido: ${current.host}")
            val c = (current.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                useCaches = false
                connectTimeout = 20_000
                readTimeout = 60_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
                setRequestProperty("Accept", accept)
                setRequestProperty("Accept-Encoding", "identity")
                if (rangeStart > 0) setRequestProperty("Range", "bytes=$rangeStart-")
            }
            val code = c.responseCode
            if (code in 300..399) {
                val location = c.getHeaderField("Location")
                c.disconnect()
                if (location.isNullOrBlank()) throw IOException("Redirecionamento inválido")
                current = URL(current, location)
            } else {
                return c
            }
        }
        throw IOException("Muitos redirecionamentos")
    }

    private const val MAX_REDIRECTS = 6
}
