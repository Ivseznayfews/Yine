package org.yine.browser.engine

import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.compose.runtime.*
import org.yine.browser.data.Address
import java.net.URI
import java.util.Locale

class SystemUpload(val tab: Tab, val owner: BlinkPage, val url: String,
                   val callback: ValueCallback<Array<Uri>>, val types: Array<String>, val multiple: Boolean)

/** Keep the exact original request across the system picker and configuration changes. */
class Uploads(private val browser: Browser) {
    var pending by mutableStateOf<SystemUpload?>(null)
        private set
    private var choosing: Any? = null

    fun offer(tab: Tab, owner: BlinkPage, callback: ValueCallback<Array<Uri>>,
              params: WebChromeClient.FileChooserParams) {
        val multi = params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        if ((!multi && params.mode != WebChromeClient.FileChooserParams.MODE_OPEN) ||
            choosing != null || pending != null || !browser.pageCanPrompt(tab) || tab.blink !== owner ||
            Address.external(tab.url) == null) {
            callback.onReceiveValue(null)
            return
        }
        pending = SystemUpload(tab,owner,tab.url,callback,params.acceptTypes.orEmpty().filterNotNull().toTypedArray(),multi)
    }

    fun begin(owner: Any): Boolean {
        if (choosing != null || (owner !== pending && owner !== browser.prompts.current)) return false
        choosing = owner
        return true
    }
    fun finish(): Any? = choosing.also { choosing = null }
    fun dismiss(tab: Tab? = null) {
        val request = pending ?: return
        if (tab != null && request.tab !== tab) return
        pending = null
        request.callback.onReceiveValue(null)
    }
    fun respond(request: SystemUpload, uris: List<Uri>) {
        if (request !== pending) return
        pending = null
        val valid = request.tab === browser.tab && request.url == request.tab.url &&
            request.owner === request.tab.blink && !request.tab.home && browser.panel == null && !request.tab.search.showing
        request.callback.onReceiveValue(if (valid && uris.isNotEmpty())
            (if (request.multiple) uris else uris.take(1)).toTypedArray() else null)
    }
}

/** Only user-initiated, explicit actions. Never dispatch arbitrary Intent strings or USSD codes. */
data class ExternalAction(val url: String, val scheme: String, val destination: String) {
    companion object {
        fun from(value: String): ExternalAction? = runCatching {
            if (value.length !in 5..2048 || value.any { it.isISOControl() } || '\\' in value) return null
            val uri = URI(value)
            if (uri.rawAuthority != null || uri.rawFragment != null) return null
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
            val target = uri.schemeSpecificPart
            if (target.any { it.isISOControl() } || Regex("[\\p{Cf}]").containsMatchIn(target)) return null
            val safe = when (scheme) {
                "tel", "smsto", "sms" -> target.takeIf { it.matches(Regex("\\+?[0-9() .-]{3,32}")) && it.count(Char::isDigit)>=3 }
                "mailto" -> target.takeIf { it.matches(Regex("[A-Za-z0-9_.+%-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,63}")) }
                "geo" -> target.takeIf { it.matches(Regex("-?\\d{1,2}(\\.\\d+)?,-?\\d{1,3}(\\.\\d+)?(\\?q=.{1,360})?")) }
                else -> null
            } ?: return null
            ExternalAction(uri.toASCIIString(),scheme,safe)
        }.getOrNull()
    }
}
