package org.yine.browser.data

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.InputStream

/** Interoperable with the Netscape bookmarks file exported by desktop browsers.
 * Parse inert bytes only. Never open links, import scripts, icons or private metadata. */
object BookmarkFiles {
    private const val MAX_BYTES = 8 * 1024 * 1024
    private val controls = Regex("[\\p{Cc}\\p{Cf}]+")
    fun folder(raw: String) = raw.replace(controls," ").trim().take(48)
    private fun escape(value: String) = value.replace("&","&amp;").replace("<","&lt;")
        .replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;")

    fun export(links: List<Link>): ByteArray = buildString {
        appendLine("<!DOCTYPE NETSCAPE-Bookmark-file-1>")
        appendLine("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">")
        appendLine("<TITLE>伊涅书签</TITLE><H1>伊涅书签</H1>")
        appendLine("<DL><p>")
        for ((group, items) in links.groupBy { folder(it.folder) }) {
            if (group.isNotEmpty()) appendLine("<DT><H3>" + escape(group) + "</H3><DL><p>")
            for (link in items) {
                val url = Address.external(link.url) ?: continue
                appendLine("<DT><A HREF=\"" + escape(url) + "\">" + escape(Address.safeTitle(link.title,url)) + "</A>")
            }
            if (group.isNotEmpty()) appendLine("</DL><p>")
        }
        appendLine("</DL><p>")
    }.toByteArray()

    fun read(stream: InputStream): List<Link> {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16384)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            require(out.size() + n <= MAX_BYTES) { "书签文件超过 8 MB" }
            out.write(buffer,0,n)
        }
        val doc = Jsoup.parse(out.toString("UTF-8"))
        val unique = linkedMapOf<String, Link>()
        val groups = mutableMapOf<Element,String>()
        for (node in doc.select("a[href]")) {
            if (unique.size >= LibraryFormat.MAX_BOOKMARKS) break
            val url = Address.external(node.attr("href")) ?: continue
            if (url in unique) continue
            val list = node.closest("dl")
            val group = if (list == null) "" else groups.getOrPut(list) {
                val heading = list.previousElementSibling()?.takeIf { it.tagName() == "h3" }
                    ?: list.parent()?.takeIf { it.tagName() == "dt" }?.children()?.firstOrNull { it.tagName() == "h3" }
                folder(heading?.text().orEmpty())
            }
            unique[url] = Link(Address.safeTitle(node.text(),url),url,folder = group)
        }
        return unique.values.toList()
    }
}

data class TabOptions(val system: Boolean = false, val desktop: Boolean = false,
    val pinned: Boolean = false, val group: String = "")

enum class Period(val title: String) {
    HOUR("最近一小时"), TODAY("今天"), WEEK("最近七天"), MONTH("最近 30 天"), ALL("全部时间");
    fun from(now: Long = System.currentTimeMillis()): Long = when (this) {
        HOUR -> now - 3_600_000L
        TODAY -> java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault())
            .toLocalDate().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        WEEK -> now - 7L * 86_400_000
        MONTH -> now - 30L * 86_400_000
        ALL -> Long.MIN_VALUE
    }
}
