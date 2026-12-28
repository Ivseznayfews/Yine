package org.yine.browser.data

import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

/** A supported web-results page, never an arbitrary URL containing a search term. */
data class SearchPage(val engine: SearchEngine, val host: String, val query: String, val offset: Int) {
    fun pageUrl(start: Int): String {
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val base = when {
            engine == SearchEngine.BING && host in bing -> "https://$host/search?q=$encoded"
            engine == SearchEngine.BAIDU && host in baidu ->
                "https://$host/s?" + (if (host == "m.baidu.com" || host == "wap.baidu.com") "word=" else "wd=") + encoded
            engine == SearchEngine.GOOGLE && host in google -> "https://$host/search?q=$encoded"
            engine == SearchEngine.DUCK && host in duck -> "https://$host/" +
                (if (host == "html.duckduckgo.com") "html/" else "") + "?q=$encoded"
            else -> engine.search(query)
        }
        val position = start.coerceIn(0, LIMIT)
        if (position == 0) return base
        return base + when (engine) {
            SearchEngine.BING -> "&first=${position + 1}"
            SearchEngine.BAIDU -> "&pn=$position"
            SearchEngine.GOOGLE -> "&start=$position"
            SearchEngine.DUCK -> "&s=$position"
        }
    }

    companion object {
        private const val LIMIT = 10000
        internal val bing = setOf("www.bing.com", "cn.bing.com", "bing.com", "m.bing.com", "global.bing.com")
        internal val baidu = setOf("www.baidu.com", "m.baidu.com", "baidu.com", "wap.baidu.com")
        internal val google = setOf("www.google.com","google.com","www.google.com.hk","google.com.hk")
        internal val duck = setOf("duckduckgo.com","www.duckduckgo.com","html.duckduckgo.com")
        internal val hosts = bing + baidu + google + duck
        private val mobileBaidu = Regex("^/(?:[a-z0-9_-]+=[^/]+/)+s/?$")
        private val controls = Regex("[\\p{Cc}\\p{Cf}]")
        private fun decode(raw: String) = URLDecoder.decode(raw, "UTF-8")
        fun parse(url: String?): SearchPage? = runCatching {
            if (url == null || url.length > 8192 || !url.startsWith("https://", true)) return null
            val uri = URI(url)
            if (uri.rawUserInfo != null || uri.port !in listOf(-1, 443)) return null
            val host = uri.host?.lowercase() ?: return null
            val path = uri.rawPath.lowercase().removeSuffix("/")
            val engine = when {
                host in bing && path == "/search" -> SearchEngine.BING
                host in google && path == "/search" -> SearchEngine.GOOGLE
                host in duck && (path == "" || path == "/html") -> SearchEngine.DUCK
                host in baidu && (path == "/s" || path == "/baidu" ||
                    (host == "m.baidu.com" && mobileBaidu.matches(path))) -> SearchEngine.BAIDU
                else -> return null
            }
            val params = uri.rawQuery?.split('&')?.associate { entry ->
                decode(entry.substringBefore('=')).lowercase() to entry.substringAfter('=', "")
            } ?: return null
            if (engine == SearchEngine.BAIDU && params["tn"] in listOf("news", "baiduimage", "video")) return null
            if (engine == SearchEngine.GOOGLE && ("tbm" in params || "udm" in params && params["udm"] != "14")) return null
            if (engine == SearchEngine.DUCK && listOf("ia", "iax").any { it in params && params[it] !in listOf("web","all") }) return null
            val raw = if (engine == SearchEngine.BAIDU) params["wd"] ?: params["word"] else params["q"]
            val query = decode(raw ?: return null).replace(controls, " ").trim()
            if (query.isBlank() || query.length > 2048) return null
            val offset = when (engine) {
                SearchEngine.BING -> (params["first"]?.toIntOrNull() ?: 1).coerceAtLeast(1) - 1
                SearchEngine.BAIDU -> params["pn"]?.toIntOrNull()
                SearchEngine.GOOGLE -> params["start"]?.toIntOrNull()
                SearchEngine.DUCK -> params["s"]?.toIntOrNull()
            } ?: 0
            SearchPage(engine, host, query, offset.coerceIn(0, LIMIT))
        }.getOrNull()
    }
}

data class SearchCard(val link: Link, val snippet: String, val publisher: String = "") {
    // A mobile Google redirect may get a new opaque href on every page.
    val identity get() = if (publisher.isEmpty()) link.url.substringBefore('#') else "$publisher\n${link.title}"
}
data class AiAnswer(val text: String, val sources: List<Link>)
data class MapResult(val image: String, val url: String, val title: String) {
    companion object {
        fun safeImage(url: String): Boolean = runCatching {
            val uri = URI(url)
            val path = uri.rawPath.lowercase()
            uri.scheme == "https" && uri.port in listOf(-1,443) && uri.rawUserInfo == null &&
                uri.host in SearchPage.bing && uri.normalize().rawPath == uri.rawPath &&
                !Regex("%(?:2e|2f|5c|25)").containsMatchIn(path) &&
                (path.startsWith("/maps/geoplat/rest/v1/imagery/map/") ||
                    path == "/maps/api/staticmap" || path == "/maps/v1/staticmap")
        }.getOrDefault(false)
    }
}

data class SearchBatch(val cards: List<SearchCard>, val next: Int?, val previous: Int, val verification: Boolean,
    val empty: Boolean, val answer: AiAnswer? = null, val map: MapResult? = null,
    val localStart: Int = 0, val moreRows: Boolean = false) {
    val hasContent get() = cards.isNotEmpty() || answer != null || map != null
    companion object {
        const val MAX_BYTES = 192 * 1024
        private val whitespace = Regex("[\\p{Cc}\\p{Cf}\\s]+")
        private fun String.plain(limit: Int) = take(limit * 2).replace(whitespace, " ").trim().take(limit)
        private fun adUrl(url: String): Boolean {
            val uri = URI(url)
            val host = uri.host?.lowercase() ?: return true
            val path = uri.path.orEmpty().lowercase()
            return host in setOf("click.baidu.com", "cpro.baidu.com", "eclick.baidu.com", "ada.baidu.com",
                "mobads.baidu.com", "bat.bing.com", "bingads.microsoft.com","www.googleadservices.com","googleadservices.com") ||
                (host in SearchPage.google && (path.startsWith("/aclk") || path.startsWith("/pagead/"))) ||
                (host in SearchPage.duck && path.startsWith("/y.js")) ||
                (host in SearchPage.bing && (path.startsWith("/aclick") || path.startsWith("/fd/ls/"))) ||
                (host in SearchPage.baidu && (path.startsWith("/baidu.php") || path.startsWith("/cpro/")))
        }

        private fun answer(data: JSONObject?): AiAnswer? {
            val body = (data?.opt("text") as? String)?.take(6000)?.lines()
                ?.map { it.plain(1600) }?.filter { it.isNotEmpty() }?.joinToString("\n")?.take(4200) ?: return null
            if (body.length < 8) return null
            val refs = data.optJSONArray("sources")
            val sources = (0 until minOf(8,refs?.length() ?: 0)).mapNotNull { i ->
                val row = refs?.optJSONObject(i) ?: return@mapNotNull null
                val url = Address.external(row.opt("url") as? String)?.takeUnless(::adUrl).orEmpty()
                val name = (row.opt("title") as? String).orEmpty().plain(42).ifBlank { Address.originLabel(url) }
                if (name.isBlank()) null else Link(name,url)
            }.distinctBy { it.title.lowercase() }
            return AiAnswer(body, sources)
        }

        private fun map(page: SearchPage, data: JSONObject?): MapResult? {
            val image = Address.external(data?.opt("image") as? String)?.takeIf(MapResult::safeImage) ?: return null
            val text = (data?.opt("title") as? String).orEmpty().plain(80).ifBlank { page.query }
            val query = java.net.URLEncoder.encode(page.query, "UTF-8")
            val coordinates = Regex("""/(-?\d{1,2}(?:\.\d+)?),(-?\d{1,3}(?:\.\d+)?)/(\d{1,2})""")
                .find(URI(image).path)?.groupValues
            val point = if (coordinates != null && coordinates[1].toDouble() in -90.0..90.0 &&
                coordinates[2].toDouble() in -180.0..180.0)
                "&cp=${coordinates[1]}~${coordinates[2]}&lvl=${coordinates[3].toInt().coerceIn(1,20)}" else ""
            return MapResult(image, "https://${page.host}/maps?q=$query$point",text)
        }

        /** Every link is untrusted. Only verified Bing map image URLs may load automatically. */
        fun read(page: SearchPage, data: JSONObject): SearchBatch? = runCatching {
            if (SearchPage.parse(data.optString("url")) != page) return null
            val values = data.optJSONArray("items") ?: return null
            if (values.length() > 30) return null
            val unique = linkedMapOf<String, SearchCard>()
            for (i in 0 until values.length()) {
                val row = values.optJSONObject(i) ?: continue
                val raw = row.opt("href") as? String ?: continue
                if (raw.length > 4096) continue
                val url = Address.external(raw) ?: continue
                val title = (row.opt("title") as? String)?.plain(140) ?: continue
                if (title.isBlank() || adUrl(url) || SearchPage.parse(url) == page) continue
                val snippet = (row.opt("description") as? String).orEmpty().plain(320)
                val publisher = if (page.engine == SearchEngine.GOOGLE && URI(url).host in SearchPage.google &&
                    URI(url).path == "/goto") (row.opt("publisher") as? String).orEmpty().plain(60) else ""
                unique.putIfAbsent(url.substringBefore('#'), SearchCard(Link(title, url), snippet, publisher))
            }
            val nextPage = SearchPage.parse(data.optString("next"))
            val step = data.optInt("chunk").takeIf { it in 1..30 } ?: 10
            val next = nextPage?.takeIf {
                it.engine == page.engine && it.query == page.query && it.offset in (page.offset + 1)..(page.offset + 50)
            }?.offset ?: if (unique.isNotEmpty() && page.offset + step <= 10000 && !data.optBoolean("last")) page.offset + step else null
            val verified = data.optBoolean("verification")
            val rich = page.engine == SearchEngine.BING && page.offset == 0 && !verified
            val empty = data.optBoolean("empty") && unique.isEmpty()
            val local = page.engine == SearchEngine.DUCK && !verified && !empty
            SearchBatch(if (verified) emptyList() else unique.values.distinctBy { it.identity },
                if (verified || empty) null else next, (page.offset - step).coerceAtLeast(0), verified, empty,
                if (rich) answer(data.optJSONObject("answer")) else null,
                if (rich) map(page, data.optJSONObject("map")) else null,
                if (local) data.optInt("localStart").coerceIn(0,600) else 0,
                local && data.optBoolean("moreRows"))
        }.getOrNull()
    }
}
