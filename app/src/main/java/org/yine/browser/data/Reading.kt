package org.yine.browser.data

import android.content.Context
import android.util.AtomicFile
import androidx.compose.runtime.*
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.util.UUID

data class Article(val link: Link, val paragraphs: List<String>, val language: String = "", val limited: Boolean = false) {
    val characters = paragraphs.sumOf { it.length }
    fun plainText() = link.title + "\n" + link.url + "\n\n" + paragraphs.joinToString("\n\n")
    fun encode() = JSONObject().put("url",link.url).put("title",link.title)
        .put("lang",language).put("limited",limited).put("paragraphs", JSONArray(paragraphs)).toString()

    companion object {
        const val MAX_INPUT = 1_600_000
        private val controls = Regex("[\\p{Cc}\\p{Cf}]+")
        fun parse(raw: String?, source: Link): Article? = runCatching {
            if (raw == null || raw.length !in 2..MAX_INPUT) return null
            val data = JSONObject(raw)
            val url = Address.external(data.optString("url")) ?: return null
            val target = Address.external(source.url) ?: return null
            // Permit only a spelling difference for a root path. A snapshot from a previous
            // navigation or a different frame must never acquire the current page's origin.
            fun canonical(value: String): String {
                val uri = URI(value)
                return uri.scheme + "://" + uri.rawAuthority + uri.rawPath.orEmpty().ifEmpty { "/" } +
                    (uri.rawQuery?.let { "?$it" } ?: "") + (uri.rawFragment?.let { "#$it" } ?: "")
            }
            if (canonical(url) != canonical(target)) return null
            val paragraphs = data.getJSONArray("paragraphs")
            if (paragraphs.length() !in 1..1500) return null
            var chars = 0
            val lines = buildList {
                for (i in 0 until paragraphs.length()) {
                    val value = paragraphs.opt(i) as? String ?: return null
                    if (value.length > 2400) return null
                    chars += value.length
                    if (chars > 240000) return null
                    val clean = value.replace(controls," ").trim()
                    if (clean.isNotEmpty()) add(clean)
                }
            }
            if (lines.isEmpty()) return null
            val title = Address.safeTitle(data.optString("title").ifBlank { source.title }, target)
            val lang = data.optString("lang").takeIf { it.matches(Regex("[a-zA-Z0-9-]{2,24}")) }.orEmpty()
            Article(Link(title,target),lines,lang,data.optBoolean("limited"))
        }.getOrNull()

        fun search(page: Link, batch: SearchBatch): Article? {
            val paragraphs = buildList {
                batch.answer?.let { add("必应 AI 总结"); addAll(it.text.lines().filter(String::isNotBlank)) }
                batch.cards.forEach {
                    add(it.link.title + " · " + Address.originLabel(it.link.url))
                    if (it.snippet.isNotBlank()) add(it.snippet)
                }
            }
            return if (paragraphs.isEmpty()) null else Article(page,paragraphs)
        }
    }
}

data class SavedArticle(val id: String, val source: Link, val characters: Int, val progress: Int = 0, val offset: Int = 0)

class ReadingShelf(context: Context) {
    private val root = File(context.noBackupFilesDir,"reading")
    private val prefs = context.getSharedPreferences("reading",Context.MODE_PRIVATE)
    private val io = Mutex()
    private val ids = Regex("[a-f0-9-]{36}")
    private fun file(id: String): AtomicFile {
        require(ids.matches(id))
        return AtomicFile(File(root,"$id.json"))
    }

    var books by mutableStateOf(loadIndex())
        private set
    var size by mutableIntStateOf(prefs.getInt("size",19).coerceIn(14,34))
        private set
    var theme by mutableIntStateOf(prefs.getInt("paper",0).coerceIn(0,3))
        private set
    var spacing by mutableIntStateOf(prefs.getInt("spacing",1).coerceIn(0,2))
        private set
    var serif by mutableStateOf(prefs.getBoolean("serif",true))
        private set
    fun style(size: Int = this.size, theme: Int = this.theme, spacing: Int = this.spacing, serif: Boolean = this.serif) {
        this.size = size.coerceIn(14,34)
        this.theme = theme.coerceIn(0,3)
        this.spacing = spacing.coerceIn(0,2)
        this.serif = serif
        prefs.edit { putInt("size",size); putInt("paper",theme); putInt("spacing",spacing); putBoolean("serif",serif) }
    }

    private fun loadIndex(): List<SavedArticle> {
        val index = runCatching { JSONArray(prefs.getString("books","[]")) }.getOrNull() ?: return emptyList()
        return (0 until minOf(index.length(),200)).mapNotNull { i ->
            val v = index.optJSONObject(i) ?: return@mapNotNull null
            val id = v.optString("id").takeIf(ids::matches) ?: return@mapNotNull null
            val url = Address.external(v.optString("url")) ?: return@mapNotNull null
            SavedArticle(id,Link(Address.safeTitle(v.optString("title"),url),url,v.optLong("time")),
                v.optInt("chars"),v.optInt("at").coerceIn(0,1500),v.optInt("offset").coerceIn(0,50000))
        }.distinctBy { it.source.url }
    }

    private fun update(next: List<SavedArticle>) {
        val index = JSONArray()
        for (book in next) index.put(JSONObject().put("id",book.id).put("title",book.source.title)
            .put("url",book.source.url).put("time",book.source.time).put("chars",book.characters)
            .put("at",book.progress).put("offset",book.offset))
        books = next
        prefs.edit { putString("books",index.toString()) }
    }

    fun bookmark(url: String, index: Int, offset: Int) {
        if (books.none { it.source.url == url }) return
        update(books.map { if (it.source.url == url) it.copy(progress=index,offset=offset) else it })
    }

    suspend fun save(article: Article): Boolean = io.withLock {
        val previous = books.firstOrNull { it.source.url == article.link.url }
        if (books.size >= 200 && previous == null) return false
        val id = previous?.id ?: UUID.randomUUID().toString()
        val written = withContext(Dispatchers.IO) {
            runCatching {
                root.mkdirs()
                val atomic = file(id)
                val out = atomic.startWrite()
                try { out.write(article.encode().toByteArray()); atomic.finishWrite(out) }
                catch (e: Exception) { atomic.failWrite(out); throw e }
            }.isSuccess
        }
        if (!written) return false
        val book = SavedArticle(id,article.link.copy(time=System.currentTimeMillis()),article.characters)
        update(listOf(book)+books.filterNot { it.id == id })
        true
    }
    suspend fun read(book: SavedArticle): Article? = io.withLock {
        if (books.none { it.id == book.id }) return null
        withContext(Dispatchers.IO) {
            runCatching { Article.parse(file(book.id).readFully().toString(Charsets.UTF_8),book.source) }.getOrNull()
        }
    }
    suspend fun remove(book: SavedArticle) = io.withLock {
        withContext(Dispatchers.IO) { file(book.id).delete() }
        update(books.filterNot { it.id == book.id })
    }
}
