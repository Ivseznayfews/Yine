package org.yine.browser.data

import java.net.IDN
import java.net.URI
import java.net.URLEncoder

enum class SearchEngine(val label: String, private val base: String) {
    BING("必应", "https://cn.bing.com/search?q="),
    BAIDU("百度", "https://www.baidu.com/s?wd="),
    GOOGLE("Google", "https://www.google.com/search?q="),
    DUCK("DuckDuckGo", "https://duckduckgo.com/?q=");

    fun search(text: String): String = base + URLEncoder.encode(text, "UTF-8")
}

object Address {
    fun sameOrigin(first: String, second: String): Boolean {
        val a = URI(external(first) ?: return false)
        val b = URI(external(second) ?: return false)
        fun port(uri: URI) = if (uri.port != -1) uri.port else if (uri.scheme == "https") 443 else 80
        return a.scheme == b.scheme && a.host != null && a.host == b.host && port(a) == port(b)
    }

    fun requiresUpgrade(url: String): Boolean {
        if (!url.startsWith("http://",true)) return false
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull()
        return host !in setOf("localhost","127.0.0.1","[::1]")
    }
    private val protocol = Regex("^[a-zA-Z][a-zA-Z0-9+.\\-]*:")
    private val hostPort = Regex("^[^/?#:@]+:[0-9]+([/?#].*)?$")
    private val control = Regex("[\\p{Cc}\\p{Cf}]")
    private const val MAX_ADDRESS = 8192

    /** An unsupported scheme must never fall through to either Gecko or a search provider. */
    fun resolve(raw: String, engine: SearchEngine): String? {
        val text = raw.trim()
        if (text.isEmpty() || text.length > MAX_ADDRESS) return null
        web(text)?.let { return it }
        if (protocol.containsMatchIn(text) && !text.startsWith("site:", true)) return null
        if (text.startsWith("//") || text.contains("://")) return null
        return engine.search(text)
    }

    fun external(raw: String?): String? {
        if (raw == null || !(raw.startsWith("https://", true) || raw.startsWith("http://", true))) return null
        return web(raw)
    }

    /** Only absolute HTTP(S) links or plausible host names, never arbitrary Intent URIs. */
    fun web(raw: String): String? = runCatching {
        val text = raw.trim()
        if (text.isEmpty() || text.length > MAX_ADDRESS || control.containsMatchIn(text) ||
            '\\' in text || text.any { it.isWhitespace() }) return null
        val explicit = text.startsWith("https://", true) || text.startsWith("http://", true)
        if (!explicit && protocol.containsMatchIn(text) && !hostPort.matches(text)) return null
        val uri = URI(if (explicit) text else "https://$text")
        val authority = uri.rawAuthority ?: return null
        if ('@' in authority || '%' in authority) return null
        val ipv6 = authority.startsWith('[')
        val end = if (ipv6) authority.indexOf(']') + 1 else authority.indexOf(':').let { if (it < 0) authority.length else it }
        val name = authority.take(end)
        val port = authority.drop(end)
        if (port.isNotEmpty() && (!port.startsWith(':') || port.drop(1).toIntOrNull() !in 1..65535 ||
                !port.drop(1).all { it in '0'..'9' })) return null
        val host = if (ipv6) uri.host ?: return null else IDN.toASCII(name, IDN.USE_STD3_ASCII_RULES).lowercase()
        if (host.isBlank() || host.startsWith('.') || host.length > 253) return null
        if (!explicit && !ipv6 && host != "localhost" && '.' !in host) return null
        if (host.all { it.isDigit() || it == '.' }) {
            val parts = host.split('.')
            if (parts.size != 4 || parts.any { it.toIntOrNull() !in 0..255 || it != it.toInt().toString() }) return null
        }
        val tail = uri.rawPath.orEmpty() + (uri.rawQuery?.let { "?$it" } ?: "") +
            (uri.rawFragment?.let { "#$it" } ?: "")
        URI("${uri.scheme.lowercase()}://$host$port$tail").toASCIIString()
    }.getOrNull()

    fun originLabel(url: String): String = runCatching {
        URI(url).rawAuthority.orEmpty().substringAfterLast('@')
    }.getOrDefault("")

    fun safeTitle(title: String, url: String) = title.replace(control, " ").trim().take(140)
        .ifEmpty { originLabel(url).ifEmpty { "未命名网页" } }
}
