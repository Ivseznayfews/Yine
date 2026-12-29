package org.yine.browser.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** Same build-time rule data as Gecko. All structures are immutable after construction. */
class LocalRules(raw: String) {
    private fun JSONArray.values() = List(length()) { getString(it) }
    private fun JSONObject.groups() = keys().asSequence().associateWith { getJSONArray(it).values() }
    private val domains: Set<String>
    private val third: Set<String>
    private val allow: Set<String>
    private val paths: Map<String,List<String>>
    private val parts: List<String>
    private val hide: Map<String,List<String>>
    private val exceptions: Map<String,List<String>>
    val count: Int
    init {
        val data = JSONObject(raw.removePrefix("const YINE_RULES = ").trimEnd().removeSuffix(";"))
        domains = data.getJSONArray("domains").values().toHashSet()
        third = data.getJSONArray("third").values().toHashSet()
        allow = data.getJSONArray("allow").values().toHashSet()
        paths = data.getJSONObject("paths").groups()
        parts = data.getJSONArray("substrings").values()
        hide = data.getJSONObject("hide").groups()
        exceptions = data.getJSONObject("exceptions").groups()
        count = data.getInt("count")
    }

    private fun suffixes(host: String) = generateSequence(host) { part ->
        part.substringAfter('.', "").takeIf { it.isNotEmpty() }
    }.toList()

    fun blocks(url: String, topHost: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return blocks(uri,topHost)
    }

    fun blocks(uri: URI, topHost: String, type: String = "", special: SpecialRules? = null): Boolean {
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
        val top = topHost.lowercase().trimEnd('.')
        val names = suffixes(host)
        if (names.any(allow::contains)) return false
        val external = top.isNotBlank() && host != top &&
            !host.endsWith(".$top") && !top.endsWith(".$host")
        val path = SpecialRules.path(uri)
        when (special?.decision(host,path,top,type)) {
            org.yine.browser.data.AdFilters.Decision.ALLOW -> return false
            org.yine.browser.data.AdFilters.Decision.DENY -> return true
            else -> Unit
        }
        val pathname = path.substringBefore('?')
        return names.any { domain ->
            domain in domains || (external && domain in third) ||
                paths[domain]?.any { path.startsWith(it) } == true
        } || parts.any { if ('?' in it) path.contains(it) else pathname.contains(it) }
    }

    fun style(host: String, generic: Boolean=true): String {
        val names = (if (generic) listOf("") else emptyList()) + suffixes(host)
        val ignore = names.flatMap { exceptions[it].orEmpty() }.toSet()
        return names.flatMap { hide[it].orEmpty() }.filterNot(ignore::contains).chunked(64)
            .joinToString("\n") { ":is(" + it.joinToString(",") + "){display:none!important}" }
    }

    companion object {
        fun read(context: Context) = LocalRules(context.assets.open("blocker/rules.js").bufferedReader().use { it.readText() })
    }
}
