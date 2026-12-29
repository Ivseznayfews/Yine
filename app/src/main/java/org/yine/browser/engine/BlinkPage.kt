package org.yine.browser.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.http.SslError
import android.print.PrintAttributes
import android.print.PrintManager
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.doOnLayout
import kotlinx.coroutines.*
import org.json.JSONObject
import org.yine.browser.data.Address
import org.yine.browser.data.AdFilters
import org.yine.browser.data.Link
import java.io.ByteArrayInputStream

/** One system WebView for a normal tab. Cookies and form data never cross to Gecko. */
@SuppressLint("SetJavaScriptEnabled")
class BlinkPage(
    private val browser: Browser,
    private val tab: Tab,
    private val scope: CoroutineScope,
    private val rules: Deferred<LocalRules>
) {
    private val wrapper = MutableContextWrapper(browser.getApplication())
    val view = WebView(wrapper)
    var fullscreenView by mutableStateOf<View?>(null)
        private set
    private var fullCallback: WebChromeClient.CustomViewCallback? = null

    fun exitFullScreen() {
        val callback = fullCallback ?: return
        fullCallback = null
        fullscreenView = null
        tab.fullScreen = false
        runCatching { callback.onCustomViewHidden() }
    }
    private val search = BlinkSearch(view, browser, tab, scope)
    private val mobileAgent = view.settings.userAgentString
    private var job: Job? = null
    private var styles: Job? = null
    private var closed = false
    @Volatile private var top = ""
    private var pendingStart: Pair<String,Boolean>? = null
    // A local page can issue all its resource requests before the UI thread receives
    // onPageStarted. Count from the first main-frame event, even when callbacks reorder.
    @Synchronized private fun startCounting(host: String, request: Boolean) {
        top=host
        if (pendingStart==(host to !request)) { pendingStart=null; return }
        pendingStart=host to request
        tab.blocks.reset()
    }
    @Volatile private var filter: LocalRules? = null
    private val shield = browser.shield
    private val guard = BlinkGuard(view,tab,shield)
    private var popupFrom: Pair<Tab,String>? = null
    private val current get() = !closed && tab.blink === this

    init {
        check(!tab.privateMode)
        with(view) {
            // Compose constrains the outer AndroidView, but WebView also reads its own
            // layout params when resolving CSS vh units. WRAP_CONTENT can yield a zero viewport.
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            isSaveEnabled = false
            settings.apply {
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                javaScriptCanOpenWindowsAutomatically = false
                domStorageEnabled = true
                safeBrowsingEnabled = true
                setSupportMultipleWindows(true)
                builtInZoomControls = true
                displayZoomControls = false
                mediaPlaybackRequiresUserGesture = true
                @Suppress("DEPRECATION")
                setSavePassword(false)
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webViewClient = Client()
            webChromeClient = Chrome()
            setOnLongClickListener {
                val result = hitTestResult
                val extra = result.extra
                val link = Address.external(extra)
                if (!current || !browser.pageCanPrompt(tab)) false
                else if (result.type == WebView.HitTestResult.IMAGE_TYPE || result.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                    val originalUrl = tab.url
                    val linked = result.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                    val callback = android.os.Handler(android.os.Looper.getMainLooper()) { message ->
                        if (current && browser.pageCanPrompt(tab) && tab.url == originalUrl) {
                            val data = message.data
                            val href = if (linked) Address.external(data.getString("url")) ?: link else null
                            val src = data.getString("src")?.takeIf { it.isNotBlank() } ?: extra?.takeIf { !linked }
                            val target = ImageTarget.from(src,data.getString("title"),
                                href?.let { Link(Address.originLabel(it),it) },tab.url,settings.userAgentString)
                            when {
                                target != null -> browser.showImage(target)
                                href != null -> {
                                    browser.contextLink = Link(Address.originLabel(href),href)
                                    browser.panel = Panel.LINK
                                }
                                else -> browser.notifyUser("这张图片没有可读取的原图地址")
                            }
                        }
                        true
                    }
                    requestFocusNodeHref(callback.obtainMessage())
                    true
                } else if (link != null) {
                    browser.contextLink = Link(Address.originLabel(link), link)
                    browser.panel = Panel.LINK
                    true
                } else false
            }
            setDownloadListener { url, ua, disposition, mime, _ ->
                if (current && browser.tab === tab && !tab.home && browser.foreground) {
                    tab.loading = false
                    browser.requestWebDownload(url, ua, disposition, mime)
                }
            }
        }
        configure()
    }

    fun configure() {
        configureSearch()
        view.settings.apply {
            textZoom = browser.library.font
            javaScriptEnabled = tab.scripts
            blockNetworkImage = browser.library.blockImages
            useWideViewPort = true
            loadWithOverviewMode = tab.desktop
            userAgentString = if (tab.desktop)
                mobileAgent.replace(Regex("\\(Linux;[^)]+\\)"), "(X11; Linux x86_64)").replace(" Mobile", "")
                else mobileAgent
        }
    }
    fun configureSearch() {
        search.configure()
        guard.configure(tab.url)
    }

    fun attach(context: Context): WebView {
        wrapper.baseContext = context
        if (browser.foreground) view.onResume()
        return view
    }

    fun detach() {
        if (!closed) view.onPause()
        wrapper.baseContext = browser.getApplication()
    }

    fun navigate(url: String) {
        configureSearch()
        guard.configure(url)
        job?.cancel()
        job = scope.launch {
            val data = try { rules.await() } catch (e: CancellationException) { throw e }
                catch (_: Exception) { browser.notifyUser("本地过滤规则加载失败"); null }
            if (!current) return@launch
            filter = data
            top = shield.host(url)
            // A WebView may otherwise resolve CSS viewport units against its initial 0×0 size.
            // Auxiliary search sessions have no view in the Compose hierarchy.
            if (!tab.supplemental && (view.width==0 || view.height==0)) {
                val layout=CompletableDeferred<Unit>()
                view.doOnLayout { layout.complete(Unit) }
                withTimeoutOrNull(850) { layout.await() }
                if (!current) return@launch
            }
            view.loadUrl(url)
        }
    }

    fun savePdf(context: Context) {
        val manager = context.getSystemService(PrintManager::class.java)
        val name = fileName(tab.page.title)
        runCatching { manager.print(name, view.createPrintDocumentAdapter(name), PrintAttributes.Builder().build()) }
            .onFailure { browser.notifyUser("系统打印服务不可用") }
    }

    fun close() {
        if (closed) return
        exitFullScreen()
        browser.uploads.dismiss(tab)
        closed = true
        search.close()
        guard.close()
        popupFrom=null
        job?.cancel()
        styles?.cancel()
        view.stopLoading()
        view.onPause()
        if (!view.isAttachedToWindow) view.destroy()
        else view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                v.removeOnAttachStateChangeListener(this)
                android.os.Handler(android.os.Looper.getMainLooper()).post { view.destroy() }
            }
        })
    }

    private inner class Client : WebViewClient() {
        private fun blockPopup(url: String): Boolean {
            val (parent,source) = popupFrom ?: return false
            if (Address.external(url) == null) return false
            if (!shield.unwanted(source,url,true)) return false
            popupFrom=null
            parent.blocks.redirect()
            view.stopLoading()
            view.post {
                if (!current) return@post
                if (browser.tab===tab && parent in browser.tabs) browser.select(parent)
                tab.home=true
                browser.close(tab)
            }
            return true
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.isForMainFrame && !tab.allowsNavigation(request.url.toString())) return true
            if (current && request.isForMainFrame && blockPopup(request.url.toString())) return true
            if (current && request.isForMainFrame && !request.hasGesture() && !request.isRedirect &&
                !tab.home && !tab.supplemental && shield.unwanted(tab.url,request.url.toString(),false)) {
                tab.blocks.redirect()
                return true
            }
            val web = request.url.scheme in setOf("https", "http")
            if (request.isForMainFrame && browser.library.httpsOnly && Address.requiresUpgrade(request.url.toString())) {
                if (current && browser.tab === tab) browser.notifyUser("仅 HTTPS 模式已阻止未加密跳转")
                return true
            }
            if (current && !web && request.isForMainFrame && request.hasGesture()) browser.externalLink(tab,request.url.toString())
            return !web
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.isForMainFrame) {
                startCounting(shield.host(request.url.toString()),true)
                return null
            }
            val host = top
            val epoch = tab.blocks.generation
            if (!shield.activeFor(host)) return null
            val uri = runCatching { java.net.URI(request.url.toString()) }.getOrNull() ?: return null
            if (uri.scheme!="https" && uri.scheme!="http") return null
            val domain = uri.host?.lowercase()?.trimEnd('.') ?: return null
            val custom = shield.personal.decision(domain, SpecialRules.path(uri),host)
            if (custom==AdFilters.Decision.ALLOW) return null
            val personal = custom==AdFilters.Decision.DENY
            if (!personal && filter?.blocks(uri,host,SpecialRules.resourceType(request.requestHeaders.orEmpty()),shield.special)!=true) return null
            tab.blocks.blocked(domain,personal,epoch)
            view.post { if (current) shield.record() }
            return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked",
                mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(byteArrayOf()))
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (!current || blockPopup(url)) return
            if (Address.external(url)!=null) popupFrom=null
            exitFullScreen()
            search.stop()
            browser.pageStarting(tab, url)
            startCounting(shield.host(url),false)
            tab.loading = true
            tab.secure = false
            tab.error = null
            tab.title = ""
            tab.progress = 5
            styles?.cancel()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (!current || Address.external(url) == null) return
            if (!tab.supplemental) updateJourney(view)
            browser.pageLocation(tab, url)
            if (!tab.loading) search.committed(url)
            tab.back = view.canGoBack()
            tab.forward = view.canGoForward()
        }

        override fun onPageCommitVisible(view: WebView, url: String) {
            if (!current) return
            guard.committed(url)
            search.committed(url)
            if (!tab.scripts || !shield.activeFor(top)) return
            val host = top
            styles = scope.launch {
                val css = withContext(Dispatchers.Default) {
                    JSONObject.quote(filter?.style(host,shield.special.hideGeneric(host)).orEmpty())
                }
                if (current && view.url == url && shield.activeFor(host)) {
                    // General cosmetic rules are CSS-only. Search handling lives in BlinkSearch.
                    view.evaluateJavascript("""(() => {if (location.hostname!==${JSONObject.quote(host)})return;
                        const style=document.createElement('style'); style.textContent=$css;
                        document.documentElement.appendChild(style);})()""", null)
                }
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (!current || view.url != url) return
            guard.committed(url)
            tab.loading = false
            tab.back = view.canGoBack()
            tab.forward = view.canGoForward()
            if (tab.error != null || Address.external(url) == null) return
            browser.pageLocation(tab, url)
            search.committed(url)
            tab.title = view.title.orEmpty().take(180)
            tab.secure = url.startsWith("https://") && view.certificate != null
            if (!tab.supplemental) {
                updateJourney(view)
                browser.library.visit(tab.page)
                browser.persist()
            }
        }

        private fun updateJourney(view: WebView) {
            val entries = view.copyBackForwardList()
            tab.journeyIndex = entries.currentIndex
            val start = (entries.currentIndex - 50).coerceAtLeast(0)
            tab.journey = (start until minOf(start+101,entries.size)).mapNotNull { i ->
                val item = entries.getItemAtIndex(i) ?: return@mapNotNull null
                val url = Address.external(item.url) ?: return@mapNotNull null
                i to Link(Address.safeTitle(item.title.orEmpty(),url),url)
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (current && request.isForMainFrame) {
                tab.url = request.url.toString()
                tab.loading = false
                tab.secure = false
                tab.error = "系统内核无法加载网页，请检查网络或切回 Gecko。"
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (current && error.url == view.url) {
                tab.error = "无法验证网站的安全证书，已停止连接。"
                tab.secure = false
                tab.loading = false
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (current) {
                tab.blink = null
                tab.loading = false
                tab.secure = false
                tab.error = "系统网页进程已退出，请重新加载。"
                close()
            }
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onShowFileChooser(webView: WebView, callback: ValueCallback<Array<android.net.Uri>>,
                                       params: FileChooserParams): Boolean {
            if (!current || webView !== view) callback.onReceiveValue(null)
            else browser.uploads.offer(tab,this@BlinkPage,callback,params)
            return true
        }

        override fun onShowCustomView(custom: View, callback: CustomViewCallback) {
            if (!current || !browser.pageCanPrompt(tab) || fullCallback != null || custom.parent != null) {
                callback.onCustomViewHidden()
                return
            }
            fullscreenView = custom
            fullCallback = callback
            tab.fullScreen = true
        }
        override fun onHideCustomView() = exitFullScreen()

        override fun onCreateWindow(webView: WebView, isDialog: Boolean, isUserGesture: Boolean,
                                    resultMsg: android.os.Message): Boolean {
            if (!current || webView !== view || !isUserGesture || browser.library.blockPopups ||
                !browser.pageCanPrompt(tab) || tab.fullScreen) return false
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            val child = browser.newTab(false) ?: return false
            child.system = true
            child.scripts = tab.scripts
            child.desktop = tab.desktop
            val next = runCatching { BlinkPage(browser,child,scope,rules) }.getOrNull()
            if (next == null) { browser.close(child); return false }
            next.filter = filter
            next.popupFrom = tab to tab.url
            child.blink = next
            child.home = false
            child.loading = true
            transport.webView = next.view
            resultMsg.sendToTarget()
            return true
        }
        override fun onCloseWindow(window: WebView) {
            if (current && window === view && browser.pageCanPrompt(tab) && browser.tabs.size > 1) browser.close(tab)
        }
        private fun suppressWhenHidden(result: JsResult): Boolean {
            if (current && browser.pageCanPrompt(tab)) return false
            result.cancel()
            return true
        }
        override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult) =
            suppressWhenHidden(result)
        override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult) =
            suppressWhenHidden(result)
        override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String?, result: JsPromptResult) =
            suppressWhenHidden(result)
        override fun onJsBeforeUnload(view: WebView, url: String, message: String, result: JsResult) =
            suppressWhenHidden(result)

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (current) tab.title = title.orEmpty().take(180)
        }
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (current) tab.progress = newProgress
        }
        override fun onPermissionRequest(request: PermissionRequest) {
            val requested = request.resources.toSet()
            val names = requested.mapNotNull {
                when (it) {
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE -> android.Manifest.permission.CAMERA
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE -> android.Manifest.permission.RECORD_AUDIO
                    else -> null
                }
            }.toSet()
            if (!current || names.size != requested.size || requested.isEmpty()) return request.deny()
            browser.webPermissions.ask(tab,request.origin.toString(),names,request) {
                if (it && current) request.grant(requested.toTypedArray()) else request.deny()
            }
        }
        override fun onPermissionRequestCanceled(request: PermissionRequest) {
            browser.webPermissions.cancel(tab,request)
        }
        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            if (!current) return callback.invoke(origin,false,false)
            browser.webPermissions.ask(tab,origin,setOf(android.Manifest.permission.ACCESS_COARSE_LOCATION),callback) {
                callback.invoke(origin,it && current,false)
            }
        }
        override fun onGeolocationPermissionsHidePrompt() {
            if (browser.webPermissions.request?.key is GeolocationPermissions.Callback) browser.webPermissions.cancel(tab)
        }
    }
}
