package org.yine.browser.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.URI
import java.nio.ByteBuffer

/** A deliberately small, inert interchange format. No regexps, scriptlets or CSS declarations. */
class AdFilters private constructor(
    val lines: Set<String>,
    private val requests: Map<String,List<Request>>,
    val elements: Map<String,List<String>>,
    val allowedCount: Int
) {
    data class Request(val allow: Boolean, val prefix: String, val site: String)
    data class Parsed(val filters: AdFilters, val skipped: Int, val firstBadLine: Int, val duplicate: Int)
    enum class Decision { DEFAULT, DENY, ALLOW }

    val size get() = lines.size
    val elementCount = elements.values.sumOf { it.size }
    val blockedCount = size - elementCount - allowedCount
    fun text() = lines.sorted().joinToString("\n")

    fun decision(host: String, path: String, top: String): Decision {
        if (requests.isEmpty()) return Decision.DEFAULT
        var denied = false
        for (domain in suffixes(host)) {
            for (rule in requests[domain] ?: continue) {
                if (rule.site.isNotEmpty() && rule.site != top) continue
                if (!path.startsWith(rule.prefix,ignoreCase=true)) continue
                if (rule.allow) return Decision.ALLOW
                denied = true
            }
        }
        return if (denied) Decision.DENY else Decision.DEFAULT
    }

    fun wire(): JSONObject {
        val net = JSONObject()
        for ((domain,rows) in requests) {
            val array = JSONArray()
            rows.forEach { array.put(JSONArray().put(it.allow).put(it.prefix).put(it.site)) }
            net.put(domain,array)
        }
        val hide = JSONObject()
        for ((domain,rows) in elements) hide.put(domain,JSONArray(rows))
        return JSONObject().put("net",net).put("hide",hide)
    }

    companion object {
        const val MAX_RULES = 2000
        const val MAX_TEXT = 196608
        const val MAX_ELEMENTS = 300
        const val MAX_SITE_ELEMENTS = 50
        private val charset = Charsets.UTF_8
        private val basic = Regex("""[a-zA-Z0-9_\-\u0080-\uffff.]{1,254}""")
        private val path = Regex("""/[A-Za-z0-9._%/+=?&-]{1,170}""")
        private val token = """[a-zA-Z_][a-zA-Z0-9_-]{0,63}"""
        private val tag = """(?:div|span|a|img|iframe|ins|aside|section|article|figure|picture|ul|ol|li|dl|dt|dd|p|table|tbody|tr|td|video|canvas|object|embed|button|label|i|b|strong|small|h[1-6]|[a-z][a-z0-9]{1,24}-[a-z0-9-]{1,30})"""
        private val anchored = Regex("""(?:$tag)?(?:#$token|(?:\.$token){1,3})""")
        private val child = Regex("""$tag:nth-of-type\([1-9][0-9]{0,3}\)""")
        fun validSelector(selector: String): Boolean {
            if (selector.length !in 2..240) return false
            val parts = selector.split('>')
            if (parts.size !in 1..7) return false
            if (!(parts.first()=="body" && parts.size>1 || anchored.matches(parts.first()))) return false
            return parts.drop(1).all { child.matches(it) || anchored.matches(it) }
        }
        fun host(value: String): String? {
            val text = value.trimEnd('.')
            if (!basic.matches(text)) return null
            val normalized = Address.web(text)?.let { URI(it).host?.lowercase() } ?: return null
            return normalized.takeIf { '.' in it && it.length <= 253 }
        }
        fun suffixes(name: String) = generateSequence(name.trimEnd('.').lowercase()) {
            it.substringAfter('.', "").takeIf(String::isNotEmpty)
        }
        fun siteAllow(site: String, domain: String) = "@@||$domain^\$domain=$site"
        private fun field(raw: String): Pair<String,Request>? {
            val allow = raw.startsWith("@@")
            val input = raw.removePrefix("@@").removePrefix("||").removePrefix("*.")
            val rule = input.substringBefore('$')
            val scope = if ('$' !in input) "" else {
                if (!input.startsWith("\$domain=",rule.length)) return null
                host(input.substring(rule.length+8)) ?: return null
            }
            val address = rule.substringBefore('/')
            if (address.endsWith('^') && '/' in rule) return null
            val name = host(address.removeSuffix("^")) ?: return null
            val prefix = rule.substring(address.length).lowercase()
            if (prefix.isNotEmpty() && !path.matches(prefix)) return null
            return name to Request(allow,prefix,scope)
        }

        fun parse(text: String): Parsed {
            require(text.length <= MAX_TEXT) { "规则文件过大" }
            val lines = linkedSetOf<String>()
            val requests = mutableMapOf<String,MutableList<Request>>()
            val elements = mutableMapOf<String,MutableList<String>>()
            var skipped=0
            var badLine=0
            var allow=0
            var hidden=0
            var duplicates=0
            var total=0
            for ((i,raw) in text.removePrefix("\uFEFF").lineSequence().withIndex()) {
                val input = raw.trim()
                if (input.isEmpty() || input.startsWith('!') || input.startsWith('#') && !input.startsWith("##") ||
                    input.startsWith("[Adblock",true)) continue
                fun skip() { skipped++; if (badLine==0) badLine=i+1 }
                if (input.length > 550) { skip(); continue }
                val canonical: String
                if ("##" in input) {
                    val site = host(input.substringBefore("##"))
                    val selector = input.substringAfter("##").trim()
                    if (site==null || !validSelector(selector)) { skip(); continue }
                    canonical = "$site##$selector"
                    if (!lines.add(canonical)) { duplicates++; continue }
                    val siteRules = elements.getOrPut(site) { mutableListOf() }
                    require(++hidden<=MAX_ELEMENTS && siteRules.size<MAX_SITE_ELEMENTS) { "最多 300 条元素规则，每站 50 条" }
                    siteRules.add(selector)
                } else {
                    val value = when {
                        input.startsWith("0.0.0.0 ") || input.startsWith("0.0.0.0\t") ||
                            input.startsWith("127.0.0.1 ") || input.startsWith("127.0.0.1\t") ->
                            input.dropWhile { !it.isWhitespace() }.substringBefore('#').trim()
                        else -> input
                    }
                    val parsed = field(value)
                    if (parsed==null) { skip(); continue }
                    val (domain,row) = parsed
                    canonical = (if (row.allow) "@@" else "")+"||"+domain+row.prefix.ifEmpty { "^" }+
                        if (row.site.isEmpty()) "" else "\$domain="+row.site
                    if (!lines.add(canonical)) { duplicates++; continue }
                    requests.getOrPut(domain) { mutableListOf() }.add(row)
                    if (row.allow) allow++
                }
                total += canonical.length + 1
                require(lines.size <= MAX_RULES && total <= MAX_TEXT) { "个人规则最多 2000 条，规范化后不能超过 192 KB" }
            }
            return Parsed(AdFilters(lines,requests,elements,allow),skipped,badLine,duplicates)
        }

        fun read(stream: InputStream): Parsed {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                require(out.size()+n<=MAX_TEXT) { "规则文件不能超过 192 KB" }
                out.write(buffer,0,n)
            }
            return parse(charset.newDecoder().decode(ByteBuffer.wrap(out.toByteArray())).toString())
        }
    }
}
