package org.yine.browser.engine

import android.content.Context
import androidx.compose.runtime.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.mozilla.geckoview.WebExtension
import org.yine.browser.data.*
import java.util.UUID

/** One native-initiated request, tied to a top-level Gecko document. */
class PageConnection {
    private var active: WebExtension.Port? = null
    private var response: CompletableDeferred<String?>? = null
    private var ticket: String? = null

    fun attach(port: WebExtension.Port) {
        clear()
        active = port
        port.setDelegate(object : WebExtension.PortDelegate {
            override fun onPortMessage(message: Any, port: WebExtension.Port) {
                if (active !== port || message !is JSONObject || message.optString("id") != ticket) return
                val data = message.opt("data") as? String
                response?.complete(data?.takeIf { it.length <= Article.MAX_INPUT })
            }
            override fun onDisconnect(port: WebExtension.Port) { if (active === port) clear() }
        })
    }

    fun clear() {
        active = null
        response?.complete(null)
        response = null
        ticket = null
    }

    suspend fun read(novel: Boolean = false): String? =
        command(JSONObject().put("action","read").put("novel",novel))

    suspend fun command(options: JSONObject): String? {
        while (active == null) delay(70)
        val port = active ?: return null
        val request = CompletableDeferred<String?>()
        response?.complete(null)
        response = request
        ticket = UUID.randomUUID().toString()
        return try {
            port.postMessage(options.put("id",ticket))
            request.await()
        } finally {
            if (response === request) { response = null; ticket = null }
        }
    }
}

class ArticleReader(private val browser: Browser, private val scope: CoroutineScope, context: Context) {
    val shelf = ReadingShelf(context)
    private val script by lazy { context.assets.open("blocker/article.js").bufferedReader().use { it.readText() } }
    var article by mutableStateOf<Article?>(null)
        private set
    var error by mutableStateOf("")
        private set
    var saved by mutableStateOf<SavedArticle?>(null)
        private set
    private var job: Job? = null

    internal suspend fun snapshot(owner: Tab, page: Link, novel: Boolean): String? = withTimeoutOrNull(6500) {
        if (page.url != owner.url || browser.tab !== owner || owner.search.showing) return@withTimeoutOrNull null
        val web = owner.blink?.view
        val data = if (web == null) owner.connection.read(novel) else {
            val command = withContext(Dispatchers.IO) { "(" + script + ")(" + novel + ")" }
            val answer = CompletableDeferred<String?>()
            if (page.url == owner.url && web === owner.blink?.view && browser.tab === owner)
                web.evaluateJavascript(command) { answer.complete(it) }
            else answer.complete(null)
            answer.await()
        }
        data?.takeIf { page.url == owner.url && owner === browser.tab && it.length <= Article.MAX_INPUT }
    }

    fun close() {
        job?.cancel()
        job = null
        error = ""
        article = null
        saved = null
    }

    fun open(book: SavedArticle? = null) {
        val owner = browser.tab
        if (book == null && !owner.hasPage) return
        val page = owner.page
        close()
        saved = book
        browser.panel = Panel.READER
        job = scope.launch {
            val result = try {
                when {
                    book != null -> shelf.read(book)
                    owner.search.showing -> owner.search.batch?.let { Article.search(page,it) }
                    else -> {
                        val raw = snapshot(owner,page,false)
                        withContext(Dispatchers.Default) { Article.parse(raw,page) }
                    }
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            if (browser.panel != Panel.READER || owner !== browser.tab) return@launch
            if (book == null && owner.url != page.url) error = "网页已切换，请重新打开阅读模式"
            else if (result == null) error = if (book != null) "本机副本已损坏或丢失" else "没有提取到可阅读的正文，请在网页加载后重试"
            else article = result
        }
    }

    fun save() {
        val value = article ?: return
        if (browser.tab.privateMode) return
        scope.launch {
            browser.notifyUser(if (shelf.save(value)) "正文已加入离线阅读" else "保存失败，请检查存储空间和 200 篇上限")
        }
    }

    fun remove(book: SavedArticle) { scope.launch { shelf.remove(book) } }
}
