package org.yine.browser.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.yine.browser.data.*

/** A foreground reading session. Chapter navigation only follows an explicit user action. */
class NovelReader(private val browser: Browser, private val scope: CoroutineScope, private val context: Context) {
    val shelf = NovelShelf(context)
    var chapter by mutableStateOf<Chapter?>(null)
        private set
    var bookId by mutableStateOf<String?>(null)
        private set
    val book get() = bookId?.let { key -> shelf.books.find { it.id == key } }
    var busy by mutableStateOf(false)
        private set
    var importing by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
        private set
    var showContents by mutableStateOf(false)
    var showControls by mutableStateOf(true)
    var openFromShelf = false
        private set
    var turnPage: ((Int) -> Unit)? = null
    private var task: Job? = null
    private var owner: Tab? = null
    private var index: List<Link> = emptyList()
    val contents get() = index.ifEmpty { chapter?.contents.orEmpty() }
    private var directoryUrl: String? = null
    val hasDirectory get() = chapter?.indexUrl != null || directoryUrl != null
    val currentIndex: Int get() {
        val here = chapter ?: return -1
        if (here.local) return here.number
        return contents.indexOfFirst { it.url == here.article.link.url.substringBefore('#') }
    }
    fun available(delta: Int): Boolean {
        val here = chapter ?: return false
        if (busy || here.directory) return false
        if ((if (delta < 0) here.previous else here.next) != null) return true
        val at = currentIndex
        return at != -1 && at+delta in contents.indices
    }

    fun close() {
        task?.cancel()
        task = null
        owner?.chapterOrigin = null
        owner = null
        chapter = null
        bookId = null
        openFromShelf = false
        showContents = false
        showControls = true
        busy = false
        turnPage = null
        index = emptyList()
        directoryUrl = null
        message = ""
    }

    private fun work(action: suspend (Tab) -> Unit) {
        val tab = owner ?: return
        if (busy || tab !== browser.tab || browser.panel != Panel.NOVEL) return
        message = ""
        busy = true
        task = scope.launch {
            try { action(tab) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "读取失败，请检查页面或本地文件后重试" }
            finally { if (owner === tab && isActive) busy = false }
        }
    }

    fun open(saved: NovelBook? = null) {
        val tab = browser.tab
        if (saved == null && (!tab.hasPage || tab.search.showing)) return
        if (saved != null && tab.privateMode) return
        close()
        owner = tab
        openFromShelf = saved != null
        bookId = saved?.id
        browser.panel = Panel.NOVEL
        work {
            if (saved != null) {
                val data = shelf.read(saved)
                if (data != null) display(data)
                else message = "本地副本无法读取，请重新导入或打开原网页"
            } else extract(tab,false)
        }
    }

    private fun display(value: Chapter) {
        if (value.contents.isNotEmpty() && (index.isEmpty() || value.contents.size >= index.size || value.directory)) {
            index = value.contents
        }
        value.indexUrl?.let { directoryUrl = it }
        chapter = value
        showContents = value.directory
        showControls = true
        message = ""
    }

    private suspend fun extract(tab: Tab, directory: Boolean) {
        val page = tab.page
        val raw = browser.reader.snapshot(tab,page,true)
        val read = withContext(Dispatchers.Default) { Chapter.parse(raw,page) }
        if (owner !== tab || browser.tab !== tab || browser.panel != Panel.NOVEL) return
        if (tab.url != page.url || read == null) {
            message = "未能提取正文，可在页面加载完成后重试，或前往原网页阅读"
            return
        }
        if (directory && read.contents.isEmpty()) {
            message = "网站没有提供可识别的章节链接"
            return
        }
        if (directory || read.directory) {
            index = read.contents
            directoryUrl = page.url
            if (chapter == null) display(read.copy(directory=true))
            showContents = true
            return
        }
        val existing = book
        val next = if (existing != null) read.copy(bookTitle=existing.name) else read
        if (existing != null && !tab.privateMode) {
            try { shelf.save(next,existing.id,existing.name) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { browser.notifyUser("未能更新本地副本，已保留上次进度") }
        }
        if (existing == null && !tab.privateMode) bookId = shelf.books.find { it.page.url == read.article.link.url }?.id
        display(next)
    }

    private fun navigate(url: String, directory: Boolean = false) {
        val from = chapter?.article?.link?.url ?: return
        if (!Address.sameOrigin(from,url) || busy) return
        showContents = false
        work { tab ->
            if (!browser.foreground || !browser.loadChapter(tab,from,url)) {
                message = "无法在当前隐私设置下打开该章节"
                return@work
            }
            val loaded = withTimeoutOrNull(18000) {
                snapshotFlow { !tab.loading && (tab.error != null || tab.url.substringBefore('#') == url.substringBefore('#')) }
                    .first { it }
            } == true
            if (!loaded || tab.error != null || !Address.sameOrigin(from,tab.url) || !browser.foreground) {
                message = "章节加载未完成，可重试或打开原网页"
                return@work
            }
            extract(tab,directory)
        }
    }

    fun directory() {
        val link = chapter?.indexUrl ?: directoryUrl ?: return
        navigate(link,true)
    }
    fun step(delta: Int) {
        if (!available(delta)) return
        val url = if (delta < 0) chapter?.previous else chapter?.next
        if (url != null) navigate(url) else choose(currentIndex + delta)
    }
    fun choose(i: Int) {
        val selection = contents.getOrNull(i) ?: return
        val here = chapter ?: return
        if (busy) return
        showContents = false
        if (i == currentIndex && !here.directory) return
        if (!here.local) return navigate(selection.url)
        val saved = book ?: return
        work {
            val next = shelf.read(saved,i,here.contents)
            if (next == null) message = "无法打开本章"
            else {
                shelf.save(next,saved.id,saved.name)
                display(next)
            }
        }
    }
    fun add(name: String) {
        val value = chapter ?: return
        if (browser.tab.privateMode || value.local || value.directory || bookId != null || name.isBlank()) return
        work {
            if (shelf.books.size >= 100) { message = "书架最多放 100 本书"; return@work }
            val book = shelf.save(value,null,name.trim())
            bookId = book.id
            browser.notifyUser("已加入小说书架，自动保留最近阅读的一章")
        }
    }
    fun remove(item: NovelBook) {
        if (browser.tab.privateMode) return
        scope.launch { shelf.remove(item) }
    }

    fun importText(uri: Uri) {
        if (browser.tab.privateMode || importing || uri.scheme != "content" || browser.panel != Panel.NOVELS) return
        importing = true
        scope.launch {
            try {
                val name = withContext(Dispatchers.IO) {
                    val field = OpenableColumns.DISPLAY_NAME
                    context.contentResolver.query(uri,arrayOf(field),null,null,null)?.use {
                        if (it.moveToFirst()) it.getString(0)?.take(256) else null
                    } ?: "本地小说.txt"
                }
                val value = shelf.importText(name) { context.contentResolver.openInputStream(uri) }
                if (browser.panel == Panel.NOVELS && !browser.tab.privateMode) open(value)
                else browser.notifyUser("TXT 已加入小说书架")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) {
                val hint = e.message?.takeIf { it in listOf("请选择不超过 16 MB 的 TXT 文件","书架最多放 100 本书",
                    "请选择纯文本小说","未识别到可阅读的正文","章节数量超过 8000 章","文件为空") }
                browser.notifyUser(hint ?: "导入失败，请选择 UTF-8、GB18030 或带字节序标记的 UTF-16 文本")
            } finally { importing = false }
        }
    }
}
