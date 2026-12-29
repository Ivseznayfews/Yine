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
import java.io.InputStream
import java.util.UUID

data class NovelBook(val id: String, val name: String, val page: Link, val number: Int, val count: Int,
                     val paragraph: Int = 0, val offset: Int = 0) {
    val local get() = page.url.isEmpty()
    fun matches(chapter: Chapter) = if (local) chapter.local && number == chapter.number else page.url == chapter.article.link.url
}

class NovelShelf(context: Context) {
    private val root = File(context.noBackupFilesDir,"novels")
    private val prefs = context.getSharedPreferences("novels",Context.MODE_PRIVATE)
    private val io = Mutex()
    private val idPattern = Regex("[a-f0-9-]{36}")
    private fun file(id: String, local: Boolean): File {
        require(id.matches(idPattern))
        return File(root,id + if (local) ".zip" else ".json")
    }
    var books by mutableStateOf(load())
        private set
    var indent by mutableStateOf(prefs.getBoolean("indent",true))
        private set
    var tapPages by mutableStateOf(prefs.getBoolean("tap",true))
        private set
    var speed by mutableIntStateOf(prefs.getInt("speed",1).coerceIn(0,4))
        private set
    var volume by mutableStateOf(prefs.getBoolean("volume",false))
        private set

    fun options(indent: Boolean = this.indent, tap: Boolean = tapPages, speed: Int = this.speed, volume: Boolean = this.volume) {
        this.indent = indent
        tapPages = tap
        this.speed = speed.coerceIn(0,4)
        this.volume = volume
        prefs.edit { putBoolean("indent",indent); putBoolean("tap",tap); putInt("speed",speed); putBoolean("volume",volume) }
    }

    private fun load(): List<NovelBook> {
        val index = runCatching { JSONArray(prefs.getString("index","[]")) }.getOrNull() ?: return emptyList()
        return (0 until minOf(index.length(),100)).mapNotNull { i ->
            val row = index.optJSONObject(i) ?: return@mapNotNull null
            val id = row.optString("id").takeIf { idPattern.matches(it) } ?: return@mapNotNull null
            val url = row.optString("url")
            if (url.isNotEmpty() && Address.external(url) == null) return@mapNotNull null
            val link = Link(Address.safeTitle(row.optString("chapter"),url),url)
            NovelBook(id,row.optString("name").take(90),link,row.optInt("number").coerceIn(0,7999),
                row.optInt("count").coerceIn(0,8000),row.optInt("at").coerceIn(0,1501),row.optInt("offset").coerceIn(0,100000))
        }.distinctBy { it.id }
    }

    private fun update(next: List<NovelBook>) {
        val index = JSONArray()
        next.forEach { book ->
            index.put(JSONObject().put("id",book.id).put("name",book.name).put("chapter",book.page.title)
                .put("url",book.page.url).put("number",book.number).put("count",book.count)
                .put("at",book.paragraph).put("offset",book.offset))
        }
        books = next
        prefs.edit { putString("index",index.toString()) }
    }

    private fun put(book: NovelBook) = update(listOf(book) + books.filterNot { it.id == book.id })

    fun keep(id: String, chapter: Chapter, at: Int, offset: Int) {
        val book = books.find { it.id == id && it.matches(chapter) } ?: return
        if (book.paragraph == at && book.offset == offset && books.firstOrNull() == book) return
        put(book.copy(paragraph=at,offset=offset))
    }

    suspend fun importText(name: String, open: () -> InputStream?): NovelBook = io.withLock {
        require(books.size < 100) { "书架最多放 100 本书" }
        val id = UUID.randomUUID().toString()
        val titles = withContext(Dispatchers.IO) {
            root.mkdirs()
            requireNotNull(open()) { "无法打开文件" }.use { NovelText.archive(it,file(id,true)) }
        }
        NovelBook(id,NovelText.title(name),Link(titles.first(),""),0,titles.size).also { put(it) }
    }

    suspend fun read(book: NovelBook, number: Int = book.number, existing: List<Link>? = null): Chapter? = io.withLock {
        if (books.none { it.id == book.id }) return null
        withContext(Dispatchers.IO) {
            runCatching {
                val path = file(book.id,book.local)
                if (book.local) NovelText.chapter(path,book.name,number,existing)
                else Chapter.parse(AtomicFile(path).readFully().toString(Charsets.UTF_8),book.page)
            }.getOrNull()
        }
    }

    /** Keep the last web chapter only. TXT books are immutable archives. */
    suspend fun save(chapter: Chapter, id: String?, name: String): NovelBook = io.withLock {
        require(!chapter.directory)
        val existing = books.find { it.id == id }
        require(id == null || existing != null && existing.local == chapter.local)
        require(existing != null || books.size < 100) { "书架最多放 100 本书" }
        val key = id ?: UUID.randomUUID().toString()
        val title = Address.safeTitle(name,chapter.article.link.url).take(90)
        if (!chapter.local) withContext(Dispatchers.IO) {
            val data = chapter.copy(bookTitle=title).encode()
            require(data.length <= Article.MAX_INPUT) { "本章内容过长" }
            root.mkdirs()
            val atomic = AtomicFile(file(key,false))
            val stream = atomic.startWrite()
            try { stream.write(data.toByteArray()); atomic.finishWrite(stream) }
            catch (e: Exception) { atomic.failWrite(stream); throw e }
        }
        NovelBook(key,title,chapter.article.link,chapter.number,chapter.contents.size).also { put(it) }
    }

    suspend fun remove(book: NovelBook) = io.withLock {
        withContext(Dispatchers.IO) { AtomicFile(file(book.id,book.local)).delete() }
        update(books.filterNot { it.id == book.id })
    }
}
