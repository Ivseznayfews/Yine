package org.yine.browser.engine

import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.yine.browser.data.SearchBatch
import org.yine.browser.data.SearchPage

/**
 * No JavaScript interface. The page can only supply a snapshot when we request it.
 * Page data is always validated again in SearchBatch, never used to build scripts.
 */
internal class BlinkSearch(
    private val view: WebView,
    private val browser: Browser,
    private val tab: Tab,
    private val scope: CoroutineScope
) {
    companion object {
        private const val READER = "__yine_web_results_2"
        private var source: String? = null
        private fun source(view: WebView) = source ?: view.context.assets.open("blocker/search.js")
            .bufferedReader().use { it.readText() }.also { source = it }
    }

    private var registration: ScriptHandler? = null
    private var options: Pair<Set<String>,Boolean>? = null
    private var polling: Job? = null
    private var sequence = 0

    private fun script(active: Set<String>, native: Boolean): String {
        // Every interpolated host belongs to our fixed SearchPage allowlist.
        val allow = active.joinToString(",", "[", "]") { JSONObject.quote(it) }
        return """(() => {
            if (window !== top || typeof window.$READER === 'function') return;
            const read = (${source(view)})({filter:$allow.includes(location.hostname),native:$native});
            if (read) Object.defineProperty(window, "$READER", {value:read});
        })()"""
    }

    fun configure() {
        val active = SearchPage.hosts.filterTo(mutableSetOf(), browser.shield::activeFor)
        val native = browser.library.nativeSearch
        if (options == (active to native)) return
        options = active to native
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) registration?.remove()
        registration = null
        if ((!native && active.isEmpty()) || !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        registration = runCatching {
            WebViewCompat.addDocumentStartJavaScript(view, script(active,native),
                SearchPage.hosts.map { "https://$it" }.toSet())
        }.getOrNull()
    }

    fun stop() {
        polling?.cancel()
        polling = null
        tab.search.turnPage = null
        sequence++
    }

    fun committed(url: String) {
        stop()
        if (!tab.scripts || browser.shield.host(url) !in SearchPage.hosts) return
        val prefs = options ?: return
        if (registration == null) view.evaluateJavascript(script(prefs.first,prefs.second), null)
        if (!prefs.second) return
        val page = SearchPage.parse(url) ?: return
        val ticket = sequence
        if (page.host in SearchPage.duck) tab.search.turnPage = { forward ->
            if (ticket == sequence && tab.search.showing && SearchPage.parse(view.url) == page) {
                view.evaluateJavascript("window.$READER?.turn?.($forward)") {
                    if (ticket == sequence && SearchPage.parse(view.url) == page) committed(url)
                }
            }
        }
        polling = scope.launch {
            // Capture asynchronous cards without giving untrusted pages a persistent native bridge.
            for (wait in listOf(0L, 150, 300, 550, 800, 1250, 1700, 2400, 3200, 4000, 5000, 5500)) {
                delay(wait)
                if (ticket != sequence || !tab.scripts || tab.search.page != page ||
                    !browser.library.nativeSearch || SearchPage.parse(view.url) != page) return@launch
                view.evaluateJavascript("window.$READER && window.$READER()", { raw ->
                    if (ticket != sequence || tab.search.page != page || raw == null || raw.length !in 2..SearchBatch.MAX_BYTES ||
                        !raw.startsWith('{') || SearchPage.parse(view.url) != page) return@evaluateJavascript
                    runCatching { JSONObject(raw) }.getOrNull()?.let(tab.search::receive)
                })
                val batch = tab.search.batch
                if (wait >= 2400 && batch?.hasContent == true &&
                    (page.engine != org.yine.browser.data.SearchEngine.BING || wait >= 4000)) break
            }
        }
    }

    fun close() {
        stop()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) registration?.remove()
        registration = null
    }
}
