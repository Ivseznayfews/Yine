package org.yine.browser.engine

import android.app.Application
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.core.net.toUri
import android.app.DownloadManager
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.StorageController
import org.yine.browser.data.Address
import org.yine.browser.data.Library
import org.yine.browser.data.LibraryFormat
import org.yine.browser.data.Link
import org.yine.browser.data.Scheme
import org.yine.browser.data.SearchPage
import org.yine.browser.data.SearchEngine

enum class Panel {
    TOOLS, TABS, HISTORY, BOOKMARKS, SETTINGS, DOWNLOADS, EDIT_PIN, SITE, SEARCH,
    FIND, LINK, IMAGE, QR, SCAN, ABOUT, CLEAR_DATA, CLEAR_HISTORY, CLOSE_ALL, CLEAN_LINK, QR_READ, APPEARANCE, VAULT, SHIELD, ENGINE, WEB_DOWNLOAD
}

data class WebDownload(val url: String, val name: String, val agent: String)

class Tab(val privateMode: Boolean = false, initial: Link = Link("", ""), val supplemental: Boolean = false) {
    val search = SearchState()
    internal fun allowsNavigation(url: String): Boolean =
        !supplemental || search.page?.let { SearchPage.parse(url) == it } == true
    internal var refreshSearchOnSelect = false
    var url by mutableStateOf(initial.url)
    var title by mutableStateOf(initial.title)
    var session by mutableStateOf<GeckoSession?>(null)
    var system by mutableStateOf(false)
    var blink by mutableStateOf<BlinkPage?>(null)
    val hasEngine get() = session != null || blink != null
    var home by mutableStateOf(url.isBlank())
    var loading by mutableStateOf(false)
    var progress by mutableIntStateOf(0)
    var back by mutableStateOf(false)
    var forward by mutableStateOf(false)
    var secure by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var fullScreen by mutableStateOf(false)
    var desktop by mutableStateOf(false)
    var scripts by mutableStateOf(true)
    var blocked by mutableIntStateOf(0)
    val page get() = Link(Address.safeTitle(title, url), url)
    val hasPage get() = !home && url.isNotEmpty() && error == null
}

private object Engine {
    private var instance: GeckoRuntime? = null
    fun get(app: Application): GeckoRuntime = instance ?: GeckoRuntime.create(
        app, GeckoRuntimeSettings.Builder()
            .automaticFontSizeAdjustment(false)
            .globalPrivacyControlEnabled(true)
            .loginAutofillEnabled(false)
            .remoteDebuggingEnabled(false)
            .consoleOutput(false)
            .contentBlocking(
                ContentBlocking.Settings.Builder()
                    .safeBrowsingRealTimeEnabled(false)
                    .antiTracking(ContentBlocking.AntiTracking.STRICT)
                    .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
                    .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
                    .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
                    .build()
            ).build()
    ).also { instance = it }
}

class Browser(app: Application) : AndroidViewModel(app) {
    val library = Library(app)
    val shield = Shield.get(app)
    var download by mutableStateOf<WebDownload?>(null)
    private val rules = viewModelScope.async(Dispatchers.Default, start = CoroutineStart.LAZY) { LocalRules.read(app) }
    val tabs = mutableStateListOf<Tab>()
    var tab by mutableStateOf(Tab())
        private set
    private var currentPanel by mutableStateOf<Panel?>(null)
    var panel: Panel?
        get() = currentPanel
        set(value) {
            if (value != Panel.IMAGE) image = null
            if (currentPanel == Panel.QR_READ && value != Panel.QR_READ) qrResult = ""
            currentPanel = value
        }
    var image by mutableStateOf<ImageTarget?>(null)
        private set
    fun showImage(target: ImageTarget) {
        image = target
        panel = Panel.IMAGE
    }
    var draft by mutableStateOf("")
    var draftEngine by mutableStateOf(library.engine)
    var editing by mutableStateOf<Link?>(null)
    var contextLink by mutableStateOf(Link("", ""))
    var qrText by mutableStateOf("")
    var qrResult by mutableStateOf("")
    var foreground by mutableStateOf(true)
        private set
    private val runtime = lazy { Engine.get(app).also { applySettings(it); shield.start(it) } }
    private val events = Channel<String>(Channel.BUFFERED)
    val messages = events.receiveAsFlow()
    val transfers = Transfers(app, viewModelScope, ::notifyUser)
    val prompts = Prompts { it === tab.session && pageCanPrompt(tab) }

    internal fun pageCanPrompt(owner: Tab) =
        owner === tab && owner.hasPage && !owner.search.showing && foreground && panel == null && transfers.pending == null

    init {
        viewModelScope.launch(Dispatchers.IO) { runCatching { Images.purge(app) } }
        val workspace = library.workspace()
        tabs.addAll(workspace.pages.map { Tab(initial = it) })
        if (tabs.isEmpty()) tabs.add(tab)
        tab = tabs[workspace.selected]
    }

    fun notifyUser(text: String) { events.trySend(text) }

    fun receive(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> {
                val target = Address.external(intent.dataString) ?: return notifyUser("仅支持 HTTP 和 HTTPS 网址")
                if (!tab.home || tab.privateMode || tab.hasEngine) {
                    if (newTab(false) == null) return
                }
                navigate(target)
            }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.take(8192) ?: return
                search(text)
            }
        }
    }

    fun restoreSelected() {
        if (tab.home || tab.error != null) return
        if (!tab.hasEngine) navigate(tab.url)
        else if (tab.refreshSearchOnSelect) reload()
    }

    fun persist() {
        if (!library.remember) return
        library.saveWorkspace(LibraryFormat.restore(tabs.map {
            (if (it.home || Address.external(it.url) == null) Link("", "") else it.page) to it.privateMode
        }, tabs.indexOf(tab)))
    }

    fun updateForeground(visible: Boolean) {
        foreground = visible
        tab.session?.takeIf { it.isOpen }?.setActive(visible && !tab.home)
        tab.blink?.view?.let { if (visible && !tab.home) it.onResume() else it.onPause() }
        if (!visible) persist()
    }

    fun applySettings() {
        if (runtime.isInitialized()) applySettings(runtime.value)
        tabs.forEach { it.blink?.configure() }
    }

    private fun applySettings(engine: GeckoRuntime) {
        engine.settings.setFontSizeFactor(library.font / 100f)
        engine.settings.setPreferredColorScheme(when (library.scheme) {
            Scheme.AUTO -> GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
            Scheme.LIGHT -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            Scheme.DARK -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
        })
        tabs.forEach { it.session?.settings?.useTrackingProtection = library.tracking }
    }

    fun search(text: String = if (tab.home) "" else tab.url, engine: SearchEngine = library.engine) {
        draft = text
        draftEngine = engine
        panel = Panel.SEARCH
    }

    fun toggleNativeSearch() {
        library.preferNativeSearch(!library.nativeSearch)
        for (t in tabs) {
            t.search.begin(t.url, library.nativeSearch)
            t.blink?.configureSearch()
            // Existing documents received their extraction setting at document start.
            // Reopen only a visible search. Never send queries from background tabs.
            t.refreshSearchOnSelect = t.hasEngine && t.search.showing
        }
        if (tab.hasPage && tab.refreshSearchOnSelect) reload()
    }

    /** A provider may briefly replace its own search URL with a non-search URL
     * and immediately restore it via history.replaceState. Wait for that same-site
     * transition to settle, but invalidate a changed engine or query immediately. */
    internal fun pageLocation(t: Tab, url: String) {
        t.url = url
        if (SearchPage.parse(url) == null) t.refreshSearchOnSelect = false
        val previous = t.search.page
        if (previous != null && library.nativeSearch && SearchPage.parse(url) == null &&
            url.startsWith("https://", true) && Address.originLabel(url) == previous.host) {
            val version = t.search.generation
            viewModelScope.launch {
                delay(200)
                if (t in tabs && t.url == url && t.search.generation == version) {
                    t.search.begin(url, library.nativeSearch)
                }
            }
        } else t.search.begin(url, library.nativeSearch)
    }

    internal fun pageStarting(t: Tab, url: String) {
        // Cover a new search before the first frame. Only a committed location
        // can uncover it; Gecko may first report about:blank on a cold start.
        if (SearchPage.parse(url) != null) t.search.begin(url, library.nativeSearch)
    }

    fun submit(text: String) {
        val url = Address.resolve(text, if (panel == Panel.SEARCH) draftEngine else library.engine)
            ?: return notifyUser("请输入有效网址或搜索词")
        navigate(url)
    }

    fun navigate(url: String) {
        val target = Address.external(url) ?: return notifyUser("不支持这个网址")
        panel = null
        prompts.dismiss()
        load(tab,target)
    }

    private fun load(t: Tab, target: String) {
        t.refreshSearchOnSelect = false
        if (SearchPage.parse(target) != null) {
            t.search.begin(target, library.nativeSearch, refresh = true)
            t.url = target
            t.title = ""
            t.secure = false
        }
        t.home = false
        t.error = null
        t.loading = true
        t.progress = 0
        if (t.url.isEmpty()) t.url = target
        if (t.system && !t.privateMode) {
            val alternative = t.blink ?: runCatching { BlinkPage(this, t, viewModelScope, rules) }.getOrNull()
            if (alternative != null) {
                t.blink = alternative
                alternative.navigate(target)
                return
            }
            if (t.supplemental) return
            t.system = false
            notifyUser("系统 WebView 不可用，已回到 Gecko")
        }
        val session = t.session ?: createSession(t).also { it.open(runtime.value) }
        session.setActive(foreground)
        shield.load(t) {
            if (session === t.session && session.isOpen) session.loadUri(target)
        }
    }

    /** Load ordinary result pages in the same engine/profile, with no prompts or history.
     * Only one auxiliary session can be active. Its lifetime belongs to the visible results. */
    suspend fun fillSearch(owner: Tab, page: SearchPage, generation: Int) {
        val state = owner.search
        fun current() = tab === owner && owner in tabs && !owner.home && owner.error == null &&
            owner.scripts && foreground && state.showing && state.page == page && state.generation == generation
        if (!current() || state.finished || state.filling || owner.supplemental || page.engine == SearchEngine.DUCK) return
        delay(650)
        if (!current() || state.batch?.cards?.size !in 3..19 || state.batch?.next == null) return
        state.startFilling()
        var done = false
        try {
            for (part in 1..3) {
                if (!current()) return
                val base = state.batch ?: break
                val at = base.next ?: break
                if (base.verification || base.cards.size !in 3..19 || at <= page.offset || at > page.offset + 60) break
                val request = page.copy(offset = at)
                val child = Tab(privateMode = owner.privateMode, supplemental = true).apply {
                    system = owner.system
                    desktop = owner.desktop || page.engine == SearchEngine.BAIDU
                }
                try {
                    val target = page.pageUrl(at)
                    load(child,target)
                    val data = withTimeoutOrNull(8400L) {
                        while (current() && child.error == null) {
                            delay(140)
                            val incoming = child.search.batch
                            if (incoming?.verification == true || incoming?.empty == true) break
                            if (!incoming?.cards.isNullOrEmpty()) {
                                delay(if (child.loading) 680 else 300)
                                break
                            }
                        }
                        child.search.batch
                    }
                    if (!current()) return
                    if (child.search.page != request || data == null || !state.append(request,data)) break
                } finally { dispose(child) }
            }
            done = true
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { done = true }
        finally { if (generation == state.generation) state.stopFilling(done) }
    }

    fun switchEngine(system: Boolean) {
        val t = tab
        if (system && t.privateMode) return notifyUser("无痕标签仅使用 Gecko")
        if (system && runCatching { WebView.getCurrentWebViewPackage() }.getOrNull() == null)
            return notifyUser("未找到可用的 Android 系统 WebView")
        panel = null
        if (t.system == system) return
        val target = if (t.home) null else Address.external(t.url)
        if (!t.home && target == null) return notifyUser("这个地址无法切换内核")
        dispose(t)
        t.back = false
        t.forward = false
        t.secure = false
        t.blocked = 0
        t.system = system
        t.error = null
        if (target != null) navigate(target)
        else { t.url = ""; t.title = "" }
    }

    fun stopLoading() {
        shield.forget(tab)
        tab.session?.stop()
        tab.blink?.view?.stopLoading()
        tab.loading = false
    }

    private fun createSession(t: Tab): GeckoSession {
        val session = GeckoSession(GeckoSessionSettings.Builder()
            .usePrivateMode(t.privateMode)
            .useTrackingProtection(library.tracking)
            .allowJavascript(t.scripts)
            .suspendMediaWhenInactive(true)
            .build())
        t.session = session
        shield.attachSearch(session, t.search, library, t.supplemental)
        desktopMode(t)
        val delegate = PageDelegate(this, t)
        session.navigationDelegate = delegate
        session.progressDelegate = delegate
        session.contentDelegate = delegate
        session.contentBlockingDelegate = delegate
        session.promptDelegate = prompts
        return session
    }

    fun newWindow(opener: Tab, url: String): GeckoResult<GeckoSession>? {
        if (!pageCanPrompt(opener) || Address.external(url) == null) return null
        val target = newTab(opener.privateMode) ?: return null
        target.home = false
        target.url = url
        target.loading = true
        // Gecko opens the new session with its own window ID after this delegate returns.
        return GeckoResult.fromValue(createSession(target))
    }

    fun newTab(privateMode: Boolean = tab.privateMode): Tab? {
        if (tabs.size >= LibraryFormat.MAX_TABS) {
            notifyUser("最多可打开 ${LibraryFormat.MAX_TABS} 个标签，请先关闭一些")
            return null
        }
        val next = Tab(privateMode)
        tabs.add(next)
        select(next)
        return next
    }

    fun select(next: Tab) {
        if (next !in tabs) return
        panel = null
        if (tab === next) return
        prompts.dismiss()
        tab.session?.takeIf { it.isOpen }?.let {
            if (tab.fullScreen) it.exitFullScreen()
            it.setActive(false)
        }
        tab = next
        if (!next.home) {
            restoreSelected()
            next.session?.takeIf { it.isOpen }?.setActive(foreground)
        }
        persist()
    }

    fun cycle(delta: Int) {
        if (tabs.size > 1) select(tabs[(tabs.indexOf(tab) + delta + tabs.size) % tabs.size])
    }

    private fun dispose(t: Tab) {
        t.refreshSearchOnSelect = false
        shield.forget(t)
        t.blink?.close()
        t.blink = null
        if (t.session === prompts.current?.owner) prompts.dismiss()
        t.session?.let {
            t.session = null
            if (it.isOpen) it.close()
        }
    }

    fun close(t: Tab) {
        val index = tabs.indexOf(t)
        if (index == -1) return
        val showList = panel == Panel.TABS
        dispose(t)
        tabs.removeAt(index)
        if (tabs.isEmpty()) {
            tab = Tab()
            tabs.add(tab)
            panel = null
        } else if (t === tab) {
            select(tabs[index.coerceAtMost(tabs.lastIndex)])
            if (showList) panel = Panel.TABS
        }
        persist()
    }

    fun closeAll() {
        prompts.dismiss()
        tabs.forEach(::dispose)
        tabs.clear()
        tab = Tab()
        tabs.add(tab)
        panel = null
        persist()
    }

    fun home() {
        panel = null
        if (tab.home) return
        tab.session?.let {
            if (tab.fullScreen) it.exitFullScreen()
            it.setActive(false)
        }
        tab.fullScreen = false
        tab.home = true
        persist()
    }

    fun back() {
        when {
            panel != null -> panel = null
            tab.fullScreen -> tab.session?.exitFullScreen()
            tab.home && (tabs.size > 1 || tab.privateMode) -> close(tab)
            tab.home -> Unit
            tab.error != null -> home()
            tab.back -> tab.blink?.view?.goBack() ?: tab.session?.goBack(true)
            else -> home()
        }
    }

    fun forward() {
        if (tab.home) resumePage() else if (tab.forward) tab.blink?.view?.goForward() ?: tab.session?.goForward()
    }

    private fun resumePage() {
        if (!tab.hasEngine) return
        tab.home = false
        tab.session?.setActive(foreground)
        if (tab.refreshSearchOnSelect) reload()
    }

    fun reload() {
        panel = null
        tab.refreshSearchOnSelect = false
        tab.blink?.configureSearch()
        tab.search.begin(tab.url, library.nativeSearch, refresh = true)
        if (tab.error != null || !tab.hasEngine) navigate(tab.url)
        else tab.blink?.view?.reload() ?: tab.session?.reload()
    }

    fun toggleDesktop() {
        tab.desktop = !tab.desktop
        desktopMode(tab)
        reload()
    }

    private fun desktopMode(t: Tab) {
        t.blink?.configure()
        t.session?.settings?.apply {
            userAgentMode = if (t.desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            viewportMode = if (t.desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
        }
    }

    fun toggleScripts() {
        tab.scripts = !tab.scripts
        tab.session?.settings?.allowJavascript = tab.scripts
        tab.blink?.configure()
        reload()
    }

    fun bookmark() {
        val page = tab.page
        if (library.bookmarks.any { it.url == page.url }) {
            library.unbookmark(page.url)
            notifyUser("已移除书签")
        } else if (library.bookmark(page)) notifyUser("已添加书签")
        else notifyUser("书签已满，请先整理书签")
        panel = null
    }

    fun pdf() {
        panel = null
        val t = tab
        val search = t.search.page
        if (search != null && t.search.showing) {
            val rows = t.search.batch?.cards.orEmpty()
            if (rows.isEmpty()) return notifyUser("当前没有可保存的搜索结果")
            val generation = t.search.generation
            notifyUser("正在生成搜索结果 PDF")
            viewModelScope.launch {
                val bytes = withContext(Dispatchers.Default) {
                    runCatching { SearchPdf.render(search, rows) }.getOrNull()
                } ?: return@launch notifyUser("生成 PDF 失败")
                if (tab !== t || !foreground || panel != null || !t.hasPage ||
                    !t.search.showing || t.search.generation != generation) return@launch
                val name = fileName(search.query.take(48)) + " - " + search.engine.label + ".pdf"
                transfers.offer(Transfer(name, "application/pdf", bytes.size.toLong(), bytes.inputStream(), t.privateMode))
            }
            return
        }
        val name = fileName(t.page.title) + ".pdf"
        notifyUser("正在生成 PDF")
        t.session?.saveAsPdf()?.accept({ stream ->
            if (stream == null) notifyUser("当前页面无法生成 PDF")
            else if (!pageCanPrompt(t)) {
                runCatching { stream.close() }
                notifyUser("页面已切换，请返回原标签重新导出")
            }
            else transfers.offer(Transfer(name, "application/pdf", -1, stream, t.privateMode))
        }, { notifyUser("生成 PDF 失败") })
    }

    fun requestWebDownload(url: String, ua: String?, disposition: String?, mime: String?) {
        val target = Address.external(url) ?: return notifyUser("该下载需要使用 Gecko 内核")
        if (!pageCanPrompt(tab)) return
        val name = downloadName(url, disposition, mime)
        download = WebDownload(target, name, ua.orEmpty())
        panel = Panel.WEB_DOWNLOAD
    }

    fun confirmWebDownload() {
        val info = download ?: return
        panel = null
        download = null
        runCatching {
            val request = DownloadManager.Request(info.url.toUri())
                .setTitle(info.name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, info.name)
            if (info.agent.isNotBlank()) request.addRequestHeader("User-Agent", info.agent)
            getApplication<Application>().getSystemService(DownloadManager::class.java).enqueue(request)
        }.onSuccess { notifyUser("已交给系统下载管理器") }
            .onFailure { notifyUser("系统下载不可用，请尝试 Gecko 内核") }
    }

    fun clearData() {
        runCatching {
            if (WebView.getCurrentWebViewPackage() != null) {
                val cleaner = WebView(getApplication<Application>())
                cleaner.clearCache(true)
                cleaner.clearHistory()
                cleaner.destroy()
                CookieManager.getInstance().removeAllCookies { CookieManager.getInstance().flush() }
                WebStorage.getInstance().deleteAllData()
            }
        }.onFailure { notifyUser("系统内核数据可能未完全清除") }
        closeAll()
        library.forget()
        runtime.value.storageController.clearData(StorageController.ClearFlags.ALL).accept(
            { notifyUser("已清除历史、缓存和网站数据") },
            { notifyUser("网站数据清理失败，请稍后重试") }
        )
    }

    override fun onCleared() {
        persist()
        transfers.close()
        prompts.dismiss()
        tabs.forEach(::dispose)
        events.close()
    }
}
