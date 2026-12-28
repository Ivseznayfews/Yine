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
import org.yine.browser.data.Address
import org.yine.browser.data.Link

internal class PageDelegate(private val browser: Browser, private val tab: Tab) :
    GeckoSession.NavigationDelegate, GeckoSession.ContentDelegate, GeckoSession.ProgressDelegate,
    ContentBlocking.Delegate {

    private val selected get() = browser.pageCanPrompt(tab)

    override fun onLoadRequest(session: GeckoSession, request: LoadRequest): GeckoResult<AllowOrDeny>? {
        if (!tab.allowsNavigation(request.uri)) return GeckoResult.deny()
        if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW &&
            (!request.hasUserGesture || !selected || session !== tab.session)) return GeckoResult.deny()
        if (request.uri.startsWith("https://", true) || request.uri.startsWith("http://", true)) return null
        if (selected && request.hasUserGesture) browser.notifyUser("已阻止跳转到其他应用或非网页地址")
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

    override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { tab.back = canGoBack }
    override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { tab.forward = canGoForward }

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
        if (success && tab.error == null && !tab.privateMode && !tab.supplemental) {
            browser.library.visit(tab.page)
            browser.persist()
        }
    }

    override fun onProgressChange(session: GeckoSession, progress: Int) { tab.progress = progress.coerceIn(0, 100) }
    override fun onSecurityChange(session: GeckoSession, securityInfo: SecurityInformation) {
        tab.secure = securityInfo.isSecure && !securityInfo.isException
    }
    override fun onContentBlocked(session: GeckoSession, event: ContentBlocking.BlockEvent) { tab.blocked++ }
    override fun onTitleChange(session: GeckoSession, title: String?) { tab.title = title.orEmpty().take(180) }

    override fun onCloseRequest(session: GeckoSession) {
        if (session === tab.session && selected && browser.tabs.size > 1) browser.close(tab)
    }

    override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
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
