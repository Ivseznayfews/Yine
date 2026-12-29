package org.yine.browser.engine

import androidx.core.content.edit
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import org.yine.browser.data.Library
import org.yine.browser.data.SearchPage
import org.yine.browser.data.SearchBatch
import java.net.URI
import java.util.WeakHashMap

/** Application-wide, like GeckoRuntime. Search content has a separate, per-session listener. */
class Shield private constructor(context: Context) : WebExtension.MessageDelegate, WebExtension.PortDelegate {
    companion object {
        private var instance: Shield? = null
        fun get(context: Context): Shield = instance ?: Shield(context.applicationContext).also { instance = it }
        private const val ID = "shield@yine.local"
    }

    private val prefs = context.getSharedPreferences("filters", Context.MODE_PRIVATE)
    var enabled by mutableStateOf(prefs.getBoolean("enabled", true))
        private set
    var exceptions by mutableStateOf(prefs.getStringSet("exceptions", emptySet()).orEmpty().toSet())
        private set
    var custom by mutableStateOf(prefs.getStringSet("custom",emptySet()).orEmpty().toSet())
        private set
    private var noImages = context.getSharedPreferences("yine", Context.MODE_PRIVATE).getBoolean("block_images",false)
    fun images(block: Boolean) { noImages=block; push() }
    fun rules(input: String): Boolean {
        val names = linkedSetOf<String>()
        for (line in input.lines().map(String::trim).filter(String::isNotEmpty)) {
            val domain = line.removePrefix("||").removeSuffix("^").removePrefix("*.").trimEnd('.')
            val normalized = org.yine.browser.data.Address.web(domain)?.let(::host) ?: return false
            if ('.' !in normalized || domain.any { it in "/?:#@%" }) return false
            names.add(normalized)
            if (names.size > 500) return false
        }
        custom = names
        prefs.edit { putStringSet("custom",names) }
        push()
        return true
    }
    fun customMatch(host: String): Boolean {
        val blocked = custom
        if (blocked.isEmpty()) return false
        return generateSequence(host.lowercase()) { it.substringAfter('.', "").ifEmpty { null } }.any { it in blocked }
    }
    var hits by mutableIntStateOf(0)
        private set
    var ruleCount by mutableIntStateOf(0)
        private set
    var state by mutableStateOf("首次打开网页时启动")
        private set
    private var port: WebExtension.Port? = null
    private var extension: WebExtension? = null
    private val pending = WeakHashMap<GeckoSession, WebExtension.MessageDelegate>()
    private val waiting = mutableMapOf<Tab, () -> Unit>()
    private val handler = Handler(Looper.getMainLooper())
    private var started = false
    private var ready = false

    fun host(url: String) = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
    fun activeFor(host: String) = enabled && host !in exceptions
    fun setGlobal(value: Boolean) {
        enabled = value
        prefs.edit { putBoolean("enabled", value) }
        push()
    }
    fun setSite(host: String, active: Boolean) {
        if (host.isBlank()) return
        exceptions = if (active) exceptions - host else exceptions + host
        prefs.edit { putStringSet("exceptions", exceptions) }
        push()
    }
    fun record() { hits++ }

    fun start(runtime: GeckoRuntime) {
        if (started) return
        started = true
        state = "正在加载"
        val controller = runtime.webExtensionController
        controller.ensureBuiltIn("resource://android/assets/blocker/", ID).accept({ extension ->
            if (extension == null) fail()
            else if (extension.metaData.allowedInPrivateBrowsing) bind(extension)
            else controller.setAllowedInPrivateBrowsing(extension, true).accept({
                if (it != null) bind(it) else fail()
            }, { fail() })
        }, { fail() })
        handler.postDelayed({ if (!ready) fail() }, 5000)
    }

    // Keep the first navigation behind extension startup. If Gecko doesn't start the
    // extension, show its unavailable state and leave Gecko's own ETP in place.
    fun load(tab: Tab, action: () -> Unit) {
        if (ready) action() else waiting[tab] = action
    }
    fun forget(tab: Tab) { waiting.remove(tab) }
    private fun release() {
        ready = true
        val pending = waiting.values.toList()
        waiting.clear()
        pending.forEach { it() }
    }
    private fun fail() {
        state = "扩展未就绪，请检查跟踪保护"
        release()
    }
    private fun bind(extension: WebExtension) {
        this.extension = extension
        pending.forEach { (session, listener) ->
            session.webExtensionController.setMessageDelegate(extension, listener, "yineSearch")
            session.webExtensionController.setMessageDelegate(extension, listener, "yinePage")
        }
        pending.clear()
        extension.setMessageDelegate(this, "yineShield")
    }

    fun attachSearch(session: GeckoSession, owner: Tab, library: Library) {
        val state = owner.search
        val supplemental = owner.supplemental
        val receiver = object : WebExtension.MessageDelegate {
            // One-way paging commands only. Snapshots still pass through onMessage and SearchBatch.read.
            override fun onConnect(port: WebExtension.Port) {
                val sender = port.sender
                if (port.name == "yinePage" && sender.webExtension.id == ID && sender.isTopLevel &&
                    sender.session === session && owner.session === session && !supplemental &&
                    sender.environmentType == WebExtension.MessageSender.ENV_TYPE_CONTENT_SCRIPT &&
                    org.yine.browser.data.Address.external(sender.url) != null) {
                    owner.connection.attach(port)
                    return
                }
                if (port.name != "yineSearch" || sender.webExtension.id != ID || !sender.isTopLevel ||
                    sender.session !== session || sender.environmentType != WebExtension.MessageSender.ENV_TYPE_CONTENT_SCRIPT ||
                    !library.nativeSearch || supplemental) return
                val page = SearchPage.parse(sender.url)?.takeIf { it.host in SearchPage.duck } ?: return
                val turn: (Boolean) -> Unit = { forward ->
                    if (state.showing && state.page == page && library.nativeSearch) {
                        port.postMessage(JSONObject().put("forward",forward))
                    }
                }
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onDisconnect(port: WebExtension.Port) {
                        if (state.turnPage === turn) state.turnPage = null
                    }
                })
                state.turnPage = turn
            }

            override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
                if (nativeApp != "yineSearch" || sender.webExtension.id != ID || !sender.isTopLevel ||
                    sender.environmentType != WebExtension.MessageSender.ENV_TYPE_CONTENT_SCRIPT ||
                    sender.session?.let { it.webExtensionController.getMessageDelegate(sender.webExtension, nativeApp) } !== this ||
                    message !is JSONObject) return null
                val origin = runCatching { URI(sender.url) }.getOrNull() ?: return null
                val host = origin.host?.lowercase() ?: return null
                if (origin.scheme != "https" || origin.rawUserInfo != null || origin.port !in listOf(-1,443) ||
                    host !in SearchPage.hosts) return null
                when (message.optString("type")) {
                    "config" -> return GeckoResult.fromValue<Any>(JSONObject()
                        .put("filter",activeFor(host)).put("native",library.nativeSearch)
                        .put("supplement",supplemental).toString())
                    "results" -> {
                        if (!library.nativeSearch || state.page?.host != host) return null
                        val raw = message.opt("data") as? String ?: return null
                        if (raw.length !in 2..SearchBatch.MAX_BYTES) return null
                        val data = runCatching { JSONObject(raw) }.getOrNull() ?: return null
                        return GeckoResult.fromValue<Any>(state.receive(data))
                    }
                }
                return null
            }
        }
        val installed = extension
        if (installed != null) {
            session.webExtensionController.setMessageDelegate(installed, receiver, "yineSearch")
            if (!supplemental) session.webExtensionController.setMessageDelegate(installed, receiver, "yinePage")
        }
        else pending[session] = receiver
    }
    override fun onConnect(port: WebExtension.Port) {
        if (port.name != "yineShield" || port.sender.environmentType != WebExtension.MessageSender.ENV_TYPE_EXTENSION) return
        this.port = port
        port.setDelegate(this)
        push()
    }
    override fun onPortMessage(message: Any, port: WebExtension.Port) {
        if (this.port !== port || message !is JSONObject) return
        if (message.optBoolean("ready")) {
            ruleCount = message.optInt("count").coerceIn(0, 1_000_000)
            state = "本地规则已加载"
            release()
        }
        hits += message.optInt("blocked").coerceIn(0, 10000)
    }
    override fun onDisconnect(port: WebExtension.Port) {
        if (this.port === port) {
            this.port = null
            state = "过滤扩展正在重新连接"
        }
    }
    private fun push() {
        port?.postMessage(JSONObject().put("enabled", enabled).put("exceptions", JSONArray(exceptions.toList()))
            .put("custom",JSONArray(custom.toList())).put("noImages",noImages))
    }
}
