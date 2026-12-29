package org.yine.browser.engine

import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** Keep private lists out of page JavaScript. A registration belongs to a single top host.
 * Locations reached inside a page (including redirects) also get a commit-time check. */
internal class BlinkGuard(private val view: WebView, private val tab: Tab, private val shield: Shield) {
    private var registration: ScriptHandler? = null
    private var options: String? = null
    private fun config(host: String): String? {
        if (!tab.scripts || host.isBlank() || !shield.activeFor(host)) return null
        return shield.pageConfig(host).toString()
    }
    private fun script(settings: String) = "("+shield.guardSource+")("+settings+")"

    fun configure(url: String) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val host = shield.host(url)
        val value = config(host)
        if (options==value && registration!=null) return
        registration?.remove()
        registration=null
        options=value
        if (value==null) return
        // Check the host again inside the closure. No wildcard registration or native object.
        registration=runCatching {
            WebViewCompat.addDocumentStartJavaScript(view,script(value),setOf("https://$host","http://$host"))
        }.getOrNull()
    }

    fun committed(url: String) {
        if (view.url!=url) return
        val value=config(shield.host(url)) ?: return
        view.evaluateJavascript(script(value),null)
    }
    fun close() {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) registration?.remove()
        registration=null
        options=null
    }
}
