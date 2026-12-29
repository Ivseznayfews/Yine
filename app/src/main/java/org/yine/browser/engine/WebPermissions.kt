package org.yine.browser.engine

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.MediaSource
import org.yine.browser.data.Address
import java.net.URI

object OriginPolicy {
    fun secureOrigin(url: String): String? = runCatching {
        val uri = URI(Address.external(url) ?: return null)
        if (uri.scheme != "https" || uri.host.isNullOrBlank()) return null
        "https://" + uri.host.lowercase() + if (uri.port in listOf(-1,443)) "" else ":" + uri.port
    }.getOrNull()

    fun matches(document: String, origin: String): Boolean {
        val expected = secureOrigin(document) ?: return false
        return expected == secureOrigin(origin)
    }
}

class WebGrant(val owner: Tab, val source: String, val url: String, val permissions: Set<String>,
               val key: Any, val deviceOnly: Boolean, val shown: () -> Unit, val complete: (Boolean) -> Unit) {
    val label get() = buildList {
        if (Manifest.permission.CAMERA in permissions) add("摄像头")
        if (Manifest.permission.RECORD_AUDIO in permissions) add("麦克风")
        if (Manifest.permission.ACCESS_COARSE_LOCATION in permissions) add("大致位置")
    }.joinToString("、")
}

/** No stored site approval. Only a foreground, secure top-level document can present a request. */
class WebPermissions(private val browser: Browser) {
    private val allowed = setOf(Manifest.permission.CAMERA,Manifest.permission.RECORD_AUDIO,Manifest.permission.ACCESS_COARSE_LOCATION)
    private val context = browser.getApplication<Application>()
    var request by mutableStateOf<WebGrant?>(null)
        private set
    private var launched: WebGrant? = null

    private fun valid(owner: Tab, source: String) = browser.library.allowWebRequests &&
        !owner.privateMode && owner.secure && !owner.fullScreen && browser.pageCanPrompt(owner) &&
        browser.prompts.current == null && OriginPolicy.matches(owner.url,source)

    fun granted(permissions: Set<String>) = permissions.isNotEmpty() && permissions.all {
        it in allowed && ContextCompat.checkSelfPermission(context,it) == PackageManager.PERMISSION_GRANTED
    }

    fun ask(owner: Tab, source: String, permissions: Set<String>, key: Any,
            deviceOnly: Boolean = false, shown: () -> Unit = {}, complete: (Boolean) -> Unit) {
        if (request != null || launched != null || !valid(owner,source) || permissions.isEmpty() ||
            !allowed.containsAll(permissions)) { complete(false); return }
        if (deviceOnly && granted(permissions)) { complete(true); return }
        request = WebGrant(owner,source,owner.url,permissions,key,deviceOnly,shown,complete)
    }

    fun allow(value: WebGrant, launch: (Array<String>) -> Unit) {
        if (value !== request || launched != null) return
        if (value.owner !== browser.tab || value.owner.url != value.url || !browser.foreground ||
            browser.panel != null || !browser.library.allowWebRequests || !value.owner.secure) return cancel()
        if (granted(value.permissions)) finish(value)
        else {
            launched = value
            runCatching { launch(value.permissions.toTypedArray()) }.onFailure { launched=null; cancel() }
        }
    }

    fun systemResult() {
        val value = launched ?: return
        launched = null
        if (value === request) finish(value)
    }

    private fun finish(value: WebGrant) {
        request = null
        val accepted = valid(value.owner,value.source) && value.url == value.owner.url && granted(value.permissions)
        if (accepted && !value.deviceOnly) value.owner.deviceAccess = true
        value.complete(accepted)
    }

    fun cancel(owner: Tab? = null, key: Any? = null) {
        val pending = request ?: return
        if (owner != null && pending.owner !== owner || key != null && pending.key !== key) return
        request = null
        pending.complete(false)
    }

    fun gecko(tab: Tab) = object : PermissionDelegate {
        override fun onAndroidPermissionsRequest(session: GeckoSession, permissions: Array<out String>?,
                                                 callback: PermissionDelegate.Callback) {
            if (session !== tab.session) { callback.reject(); return }
            val names = permissions.orEmpty().map {
                if (it == Manifest.permission.ACCESS_FINE_LOCATION) Manifest.permission.ACCESS_COARSE_LOCATION else it
            }.toSet()
            ask(tab,tab.url,names,callback,deviceOnly=true) { if (it) callback.grant() else callback.reject() }
        }

        override fun onMediaPermissionRequest(session: GeckoSession, uri: String, video: Array<out MediaSource>?,
                                              audio: Array<out MediaSource>?, callback: PermissionDelegate.MediaCallback) {
            val cam = video?.firstOrNull { it.source == MediaSource.SOURCE_CAMERA }
            val mic = audio?.firstOrNull { it.source == MediaSource.SOURCE_MICROPHONE }
            if (session !== tab.session || video != null && cam == null || audio != null && mic == null) {
                callback.reject()
                return
            }
            val names = buildSet {
                if (cam != null) add(Manifest.permission.CAMERA)
                if (mic != null) add(Manifest.permission.RECORD_AUDIO)
            }
            ask(tab,uri,names,callback) {
                if (it && session === tab.session) callback.grant(cam,mic) else callback.reject()
            }
        }

        @androidx.annotation.OptIn(markerClass = [org.mozilla.geckoview.ExperimentalGeckoViewApi::class])
        override fun onContentPermissionRequest(session: GeckoSession, perm: ContentPermission): GeckoResult<Int> {
            if (perm.permission != PermissionDelegate.PERMISSION_GEOLOCATION)
                return GeckoResult.fromValue(ContentPermission.VALUE_PROMPT)
            if (session !== tab.session || !perm.thirdPartyOrigin.isNullOrEmpty())
                return GeckoResult.fromValue(ContentPermission.VALUE_DENY)
            val result = GeckoResult<Int>()
            ask(tab,perm.uri,setOf(Manifest.permission.ACCESS_COARSE_LOCATION),perm,shown={ perm.notifyShown() }) { grant ->
                result.complete(if (grant) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)
                browser.resetLocationPermission(perm)
            }
            return result
        }
    }
}
