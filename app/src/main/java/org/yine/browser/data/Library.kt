package org.yine.browser.data

import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

data class Link(val title: String, val url: String, val time: Long = 0)
enum class Scheme(val title: String) { AUTO("跟随系统"), LIGHT("浅色"), DARK("深色") }

data class Workspace(val pages: List<Link>, val selected: Int)

object LibraryFormat {
    const val MAX_PINS = 12
    const val MAX_HISTORY = 300
    const val MAX_BOOKMARKS = 500
    const val MAX_TABS = 16

    fun encode(links: List<Link>): String = JSONArray().apply {
        links.forEach { put(JSONObject().put("title", it.title).put("url", it.url).put("time", it.time)) }
    }.toString()

    fun decode(raw: String?, limit: Int, allowBlank: Boolean = false): List<Link> {
        val array = runCatching { JSONArray(raw ?: "[]") }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until array.length().coerceAtMost(limit)) {
                val item = array.optJSONObject(i) ?: continue
                val input = item.optString("url")
                if (input.isEmpty() && allowBlank) add(Link("", ""))
                else {
                    val url = Address.external(input) ?: continue
                    add(Link(Address.safeTitle(item.optString("title"), url), url, item.optLong("time")))
                }
            }
        }
    }

    fun prepend(items: List<Link>, link: Link, limit: Int): List<Link> =
        (listOf(link) + items.filterNot { it.url == link.url }).take(limit)

    fun restore(items: List<Pair<Link, Boolean>>, selected: Int): Workspace {
        val open = items.filterNot { it.second }.map { it.first }
        val index = items.take(selected.coerceAtLeast(0)).count { !it.second }
        return Workspace(open, index.coerceIn(0, open.lastIndex.coerceAtLeast(0)))
    }
}

private inline fun <reified T : Enum<T>> SharedPreferences.enum(key: String, fallback: T) =
    enumValues<T>().firstOrNull { it.name == getString(key, null) } ?: fallback

/** UI mutations run on the main thread. SharedPreferences.apply schedules the disk write. */
class Library(context: Context) {
    private val prefs = context.getSharedPreferences("yine", Context.MODE_PRIVATE)
    private fun read(key: String, limit: Int) = LibraryFormat.decode(prefs.getString(key, null), limit)
    private fun save(key: String, items: List<Link>) =
        prefs.edit { putString(key, LibraryFormat.encode(items)) }

    var pins by mutableStateOf(read("pins", LibraryFormat.MAX_PINS))
        private set
    var bookmarks by mutableStateOf(read("bookmarks", LibraryFormat.MAX_BOOKMARKS))
        private set
    var history by mutableStateOf(read("history", LibraryFormat.MAX_HISTORY))
        private set
    var engine by mutableStateOf(prefs.enum("engine", SearchEngine.BING))
        private set
    var scheme by mutableStateOf(prefs.enum("scheme", Scheme.AUTO))
        private set
    var tracking by mutableStateOf(prefs.getBoolean("tracking", true))
        private set
    var nativeSearch by mutableStateOf(prefs.getBoolean("native_search", true))
        private set
    var remember by mutableStateOf(prefs.getBoolean("remember", true))
        private set
    var font by mutableIntStateOf(prefs.getInt("font", 100).coerceIn(75, 175))
        private set

    fun choose(engine: SearchEngine) {
        this.engine = engine
        prefs.edit { putString("engine", engine.name) }
    }

    fun theme(scheme: Scheme) {
        this.scheme = scheme
        prefs.edit { putString("scheme", scheme.name) }
    }

    fun protect(enabled: Boolean) {
        tracking = enabled
        prefs.edit { putBoolean("tracking", enabled) }
    }

    fun preferNativeSearch(enabled: Boolean) {
        nativeSearch = enabled
        prefs.edit { putBoolean("native_search", enabled) }
    }

    fun scale(percent: Int) {
        font = percent.coerceIn(75, 175)
        prefs.edit { putInt("font", font) }
    }

    fun resumeTabs(enabled: Boolean) {
        remember = enabled
        prefs.edit { putBoolean("remember", enabled) }
        if (!enabled) prefs.edit { remove("open").remove("active") }
    }

    fun saveWorkspace(state: Workspace) {
        if (!remember) return
        prefs.edit { putString("open", LibraryFormat.encode(state.pages)).putInt("active", state.selected) }
    }

    fun workspace(): Workspace {
        val pages = if (remember) LibraryFormat.decode(prefs.getString("open", null), LibraryFormat.MAX_TABS, true)
            else emptyList()
        return Workspace(pages, prefs.getInt("active", 0).coerceIn(0, pages.lastIndex.coerceAtLeast(0)))
    }

    fun visit(link: Link) {
        if (Address.external(link.url) == null) return
        history = LibraryFormat.prepend(history, link.copy(time = System.currentTimeMillis()), LibraryFormat.MAX_HISTORY)
        save("history", history)
    }

    fun forget(link: Link? = null) {
        history = if (link == null) emptyList() else history - link
        save("history", history)
    }

    fun bookmark(link: Link): Boolean {
        if (bookmarks.size >= LibraryFormat.MAX_BOOKMARKS && bookmarks.none { it.url == link.url }) return false
        bookmarks = LibraryFormat.prepend(bookmarks, link, LibraryFormat.MAX_BOOKMARKS)
        save("bookmarks", bookmarks)
        return true
    }

    fun unbookmark(url: String) {
        bookmarks = bookmarks.filterNot { it.url == url }
        save("bookmarks", bookmarks)
    }

    fun pin(link: Link, old: Link? = null): Boolean {
        val updated = pins.toMutableList()
        val index = updated.indexOfFirst { it.url == (old ?: link).url }
        if (index == -1 && updated.size >= LibraryFormat.MAX_PINS) return false
        if (index == -1) updated.add(link) else updated[index] = link
        pins = updated.distinctBy { it.url }
        save("pins", pins)
        return true
    }

    fun unpin(link: Link) {
        pins = pins - link
        save("pins", pins)
    }
}
