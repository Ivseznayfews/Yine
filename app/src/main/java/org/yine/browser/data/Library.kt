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

data class Link(val title: String, val url: String, val time: Long = 0, val folder: String = "")
enum class Scheme(val title: String) { AUTO("跟随系统"), LIGHT("浅色"), DARK("深色") }

data class Workspace(val pages: List<Link>, val selected: Int, val options: List<TabOptions> = emptyList())

object LibraryFormat {
    const val MAX_PINS = 12
    const val MAX_HISTORY = 300
    const val MAX_BOOKMARKS = 2000
    const val MAX_TABS = 32

    fun encode(links: List<Link>): String = JSONArray().apply {
        links.forEach { put(JSONObject().put("title", it.title).put("url", it.url).put("time", it.time)
            .put("folder", it.folder.ifEmpty { null })) }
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
                    add(Link(Address.safeTitle(item.optString("title"), url), url, item.optLong("time"),
                        BookmarkFiles.folder(item.optString("folder"))))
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
    private inner class Flag(private val key: String, default: Boolean = false) {
        private var value by mutableStateOf(prefs.getBoolean(key, default))
        operator fun getValue(owner: Library, prop: kotlin.reflect.KProperty<*>) = value
        operator fun setValue(owner: Library, prop: kotlin.reflect.KProperty<*>, enabled: Boolean) {
            value = enabled
            prefs.edit { putBoolean(key, enabled) }
        }
    }
    var saveHistory by Flag("save_history", true)
    var closePrivate by Flag("close_private")
    var defaultBlink by Flag("default_blink")
    var topAddress by Flag("top_address")
    var blockImages by Flag("block_images")
    var httpsOnly by Flag("https_only")
    var blockPopups by Flag("popup_block")
    var allowWebRequests by Flag("web_requests")
    var localSuggestions by Flag("local_suggestions", true)
    var externalLinks by Flag("external_links", true)
    var fullUrl by Flag("full_url")
    var swipeTabs by Flag("swipe_tabs", true)
    var tabGrid by Flag("tab_grid",true)
    var tabPreviews by Flag("tab_previews",true)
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
    var nativeSearch by mutableStateOf(prefs.getBoolean("native_search", false))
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
        if (!enabled) prefs.edit { remove("open").remove("active").remove("tab_options") }
    }

    fun saveWorkspace(state: Workspace) {
        if (!remember) return
        val entries = JSONArray()
        state.options.forEach { entries.put(JSONObject().put("system",it.system).put("desktop",it.desktop)
            .put("pinned",it.pinned).put("group",it.group)) }
        prefs.edit {
            putString("open", LibraryFormat.encode(state.pages)).putInt("active",state.selected)
            putString("tab_options",entries.toString())
        }
    }

    fun workspace(): Workspace {
        val pages = if (remember) LibraryFormat.decode(prefs.getString("open", null), LibraryFormat.MAX_TABS, true)
            else emptyList()
        val data = runCatching { JSONArray(prefs.getString("tab_options",null) ?: "[]") }.getOrNull()
        val options = if (data != null && data.length() == pages.size) pages.indices.map { i ->
            val v = data.optJSONObject(i) ?: JSONObject()
            TabOptions(v.optBoolean("system"), v.optBoolean("desktop"), v.optBoolean("pinned"),
                BookmarkFiles.folder(v.optString("group")))
        } else emptyList()
        return Workspace(pages, prefs.getInt("active", 0).coerceIn(0, pages.lastIndex.coerceAtLeast(0)), options)
    }

    fun visit(link: Link) {
        if (!saveHistory || Address.external(link.url) == null) return
        history = LibraryFormat.prepend(history, link.copy(time = System.currentTimeMillis()), LibraryFormat.MAX_HISTORY)
        save("history", history)
    }

    fun forget(link: Link? = null) {
        history = if (link == null) emptyList() else history - link
        save("history", history)
    }

    fun forgetSince(from: Long) {
        history = history.filter { it.time < from }
        save("history",history)
    }

    fun editBookmark(original: Link?, value: Link): Boolean {
        val url = Address.external(value.url) ?: return false
        if (bookmarks.any { it.url == url && it.url != original?.url }) return false
        val safe = value.copy(url = url, title = Address.safeTitle(value.title,url), folder = BookmarkFiles.folder(value.folder))
        if (original == null) return bookmark(safe)
        if (bookmarks.none { it.url == original.url }) return false
        bookmarks = bookmarks.map { if (it.url == original.url) safe else it }
        save("bookmarks",bookmarks)
        return true
    }

    fun importable(input: List<Link>): List<Link> {
        val seen = bookmarks.mapTo(mutableSetOf()) { it.url }
        return input.filter { Address.external(it.url) == it.url && seen.add(it.url) }
            .take((LibraryFormat.MAX_BOOKMARKS - bookmarks.size).coerceAtLeast(0))
    }

    fun mergeBookmarks(input: List<Link>): Int {
        val rows = importable(input)
        if (rows.isNotEmpty()) {
            bookmarks = bookmarks + rows
            save("bookmarks",bookmarks)
        }
        return rows.size
    }

    fun renameFolder(old: String, new: String) {
        bookmarks = bookmarks.map { if (it.folder == old) it.copy(folder=BookmarkFiles.folder(new)) else it }
        save("bookmarks",bookmarks)
    }

    fun movePin(index: Int, delta: Int) {
        if (index !in pins.indices || index + delta !in pins.indices) return
        pins = pins.toMutableList().apply { add(index+delta, removeAt(index)) }
        save("pins",pins)
    }

    fun bookmark(link: Link): Boolean {
        if (Address.external(link.url) == null) return false
        if (bookmarks.any { it.url == link.url }) return true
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
