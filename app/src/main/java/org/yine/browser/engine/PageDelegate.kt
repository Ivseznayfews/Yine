package org.yine.browser.engine

import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.ContentDelegate.ContextElement
import org.mozilla.geckoview.GeckoSession.NavigationDelegate.LoadRequest
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoSession.ProgressDelegate.SecurityInformation
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import org.mozilla.geckoview.TranslationsController.SessionTranslation
import org.yine.browser.data.Address
import org.yine.browser.data.Link

internal class PageDelegate(private val browser: Browser, private val tab: Tab) :
    GeckoSession.NavigationDelegate, GeckoSession.ContentDelegate, GeckoSession.ProgressDelegate,
    ContentBlocking.Delegate, GeckoSession.HistoryDelegate, SessionTranslation.Delegate {

    private val selected get() = browser.pageCanPrompt(tab)

    override fun onTranslationStateChange(session: GeckoSession, translationState: SessionTranslation.TranslationState?) {
        if (session !== tab.session || translationState == null) return
        translationState.detectedLanguages?.docLangTag?.let { tab.detectedLanguage = it }
        if (translationState.hasVisibleChange && translationState.requestedTranslationPair != null) {
            tab.translating=false
            tab.translated=true
        } else if (translationState.error != null && tab.translating) {
            tab.translating=false
            if (selected) browser.notifyUser("此网页无法完成翻译")
        }
    }

    override fun onLoadRequest(session: GeckoSession, request: LoadRequest): GeckoResult<AllowOrDeny>? {
        if (tab.session !== session || !tab.allowsNavigation(request.uri)) return GeckoResult.deny()
        val popup = request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW
        if (!request.isDirectNavigation && !request.isRedirect && !tab.supplemental && !tab.home &&
            (popup || !request.hasUserGesture) && browser.shield.unwanted(tab.url,request.uri,popup)) {
            tab.blocks.redirect()
            return GeckoResult.deny()
        }
        if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW &&
            (browser.library.blockPopups || !request.hasUserGesture || !selected || session !== tab.session)) return GeckoResult.deny()
        if (browser.library.httpsOnly && Address.requiresUpgrade(request.uri)) {
            if (selected) browser.notifyUser("仅 HTTPS 模式已阻止未加密跳转")
            return GeckoResult.deny()
        }
        if (request.uri.startsWith("https://", true) || request.uri.startsWith("http://", true)) return null
        if (selected && request.hasUserGesture && session === tab.session) browser.externalLink(tab,request.uri)
        return GeckoResult.deny()
    }

    override fun onNewSession(session: GeckoSession, uri: String) = browser.newWindow(tab, uri)

    override fun onLocationChange(
        session: GeckoSession, url: String?, perms: List<ContentPermission>, hasUserGesture: Boolean
    ) {
        if (tab.session !== session || url == null) return
        if (url.startsWith("https://", true) || url.startsWith("http://", true)) {
            if (Address.originLabel(url) != Address.originLabel(tab.url)) {
                tab.title = ""
                tab.secure = false
            }
            browser.pageLocation(tab, url)
            tab.error = null
        }
    }

    override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { if (tab.session === session) tab.back = canGoBack }
    override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { if (tab.session === session) tab.forward = canGoForward }

    override fun onHistoryStateChange(session: GeckoSession, historyList: GeckoSession.HistoryDelegate.HistoryList) {
        if (tab.session !== session || tab.supplemental || historyList.isEmpty()) return
        tab.journeyIndex = historyList.currentIndex
        val start = (historyList.currentIndex - 50).coerceAtLeast(0)
        tab.journey = (start until minOf(start + 101, historyList.size)).mapNotNull { i ->
            val entry = historyList[i]
            val url = Address.external(entry.uri) ?: return@mapNotNull null
            i to Link(Address.safeTitle(entry.title.orEmpty(),url),url)
        }
    }

    override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
        if (sessionState.isEmpty() || tab.supplemental || tab.session !== session) return
        if (tab.journey.size != sessionState.size || tab.journeyIndex != sessionState.currentIndex ||
            tab.journey.firstOrNull { it.first == tab.journeyIndex }?.second?.url != tab.url)
            onHistoryStateChange(session,sessionState)
    }

    override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
        if (session !== tab.session || uri == null || Address.external(uri) == null) return null
        tab.loading = false
        tab.url = uri
        tab.secure = false
        tab.title = ""
        tab.error = when (error.category) {
            WebRequestError.ERROR_CATEGORY_SECURITY -> "无法验证网站的安全证书，已停止连接。"
            WebRequestError.ERROR_CATEGORY_SAFEBROWSING -> "此网站可能包含欺诈或有害内容，已停止访问。"
            WebRequestError.ERROR_CATEGORY_URI -> "网址可能有误，请检查后重试。"
            else -> "请检查网络连接或网址，稍后再试。"
        }
        return null
    }

    override fun onPageStart(session: GeckoSession, url: String) {
        if (tab.session !== session) return
        browser.pageStarting(tab, url)
        tab.loading = true
        tab.error = null
        tab.progress = 5
        tab.blocked = 0
        tab.secure = false
    }

    override fun onPageStop(session: GeckoSession, success: Boolean) {
        if (tab.session !== session) return
        tab.loading = false
        tab.progress = 100
        if (success && !tab.supplemental && session.isOpen) session.flushSessionState()
        if (success && tab.error == null && !tab.privateMode && !tab.supplemental) {
            browser.library.visit(tab.page)
            browser.persist()
        }
    }

    override fun onProgressChange(session: GeckoSession, progress: Int) { if (tab.session === session) tab.progress = progress.coerceIn(0, 100) }
    override fun onSecurityChange(session: GeckoSession, securityInfo: SecurityInformation) {
        if (tab.session === session) tab.secure = securityInfo.isSecure && !securityInfo.isException
    }
    override fun onContentBlocked(session: GeckoSession, event: ContentBlocking.BlockEvent) { if (tab.session === session) tab.blocked++ }
    override fun onTitleChange(session: GeckoSession, title: String?) { if (tab.session === session) tab.title = title.orEmpty().take(180) }

    override fun onCloseRequest(session: GeckoSession) {
        if (session === tab.session && selected && browser.tabs.size > 1) browser.close(tab)
    }

    override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
        if (tab.session !== session) return
        tab.fullScreen = fullScreen && selected
        if (fullScreen && !selected) session.exitFullScreen()
    }

    override fun onContextMenu(session: GeckoSession, screenX: Int, screenY: Int, element: ContextElement) {
        if (!selected || session !== tab.session) return
        val anchor = Address.external(element.linkUri)
        val label = element.linkText ?: element.altText ?: element.title.orEmpty()
        if (element.type == ContextElement.TYPE_IMAGE) {
            val target = ImageTarget.from(element.srcUri,element.altText ?: element.title,
                anchor?.let { Link(Address.safeTitle(label,it),it) },tab.url)
            if (target != null) return browser.showImage(target)
            if (anchor == null) return browser.notifyUser("这张图片没有可读取的原图地址")
        }
        val url = anchor ?: Address.external(element.srcUri) ?: return
        browser.contextLink = Link(Address.safeTitle(label, url), url)
        browser.panel = Panel.LINK
    }

    override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
        if (session === tab.session) tab.loading = false
        if (selected && session === tab.session) {
            browser.transfers.offer(response, tab.privateMode)
        } else runCatching { response.body?.close() }
    }

    override fun onKill(session: GeckoSession) = onCrash(session)
    override fun onCrash(session: GeckoSession) {
        if (tab.session !== session) return
        tab.session = null
        tab.loading = false
        tab.fullScreen = false
        tab.secure = false
        tab.error = "网页进程已退出，重新加载即可恢复。"
    }
}
