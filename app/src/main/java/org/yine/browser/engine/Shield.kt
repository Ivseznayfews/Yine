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
import org.yine.browser.data.AdFilters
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
    var enhanced by mutableStateOf(prefs.getBoolean("enhanced",true))
        private set
    var standardSites by mutableStateOf(prefs.getStringSet("standard",emptySet()).orEmpty().toSet())
        private set
    var strongSites by mutableStateOf(prefs.getStringSet("strong",emptySet()).orEmpty().toSet())
        private set
    var personal by mutableStateOf(loadRules())
        private set
    internal val special by lazy { SpecialRules.read(context) }
    internal val guardSource by lazy { context.assets.open("blocker/guard.js").bufferedReader().use { it.readText() } }
    internal val inspectSource by lazy { context.assets.open("blocker/inspect.js").bufferedReader().use { it.readText() } }
    private var noImages = context.getSharedPreferences("yine", Context.MODE_PRIVATE).getBoolean("block_images",false)
    private fun loadRules(): AdFilters {
        val text = prefs.getString("personal",null) ?: prefs.getStringSet("custom",emptySet()).orEmpty().joinToString("\n")
        return runCatching { AdFilters.parse(text).filters }.getOrElse { AdFilters.parse("").filters }
    }
    fun images(block: Boolean) { noImages=block; push() }
    fun enhancedFor(site: String) = activeFor(site) && (site in strongSites || enhanced && site !in standardSites)
    fun setDefaultEnhanced(value: Boolean) {
        enhanced = value
        prefs.edit { putBoolean("enhanced",value) }
        push()
    }
    fun mode(site: String): Boolean? = when (site) {
        in strongSites -> true
        in standardSites -> false
        else -> null
    }
    fun setMode(site: String, value: Boolean?) {
        if (site.isBlank()) return
        standardSites = if (value==false) standardSites+site else standardSites-site
        strongSites = if (value==true) strongSites+site else strongSites-site
        prefs.edit { putStringSet("standard",standardSites); putStringSet("strong",strongSites) }
        push()
    }
    fun replaceRules(value: AdFilters) {
        personal = value
        prefs.edit { putString("personal",value.text()); remove("custom") }
        push()
    }
    fun adjustRule(line: String, add: Boolean): Boolean {
        val next = if (add) personal.lines+line else personal.lines-line
        val result = runCatching { AdFilters.parse(next.joinToString("\n")) }.getOrNull() ?: return false
        if (result.skipped!=0) return false
        replaceRules(result.filters)
        return true
    }
    fun pageConfig(site: String): JSONObject = JSONObject().put("host",site)
        .put("enhanced",enhancedFor(site)).put("selectors",JSONArray(personal.elements[site].orEmpty()))

    /** Only inspect site-created windows or unprompted cross-site loads. Never change a typed URL. */
    internal fun unwanted(source: String, target: String, popup: Boolean): Boolean {
        val top = host(source)
        if (top.isBlank() || !enhancedFor(top)) return false
        val uri = runCatching { URI(target) }.getOrNull() ?: return false
        if (uri.scheme !in setOf("https","http")) return false
        val domain = uri.host?.lowercase()?.trimEnd('.') ?: return false
        if (domain==top || domain.endsWith(".$top") || top.endsWith(".$domain")) return false
        val path = SpecialRules.path(uri)
        when (personal.decision(domain,path,top)) {
            AdFilters.Decision.ALLOW -> return false
            AdFilters.Decision.DENY -> return true
            else -> Unit
        }
        return special.decision(domain,path,top,if (popup) "popup" else "document")==AdFilters.Decision.DENY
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
    private var revision = 0
    private var acknowledged = 0
    private var refresh: Runnable? = null

    fun afterChange(action: () -> Unit) {
        if (port==null || acknowledged==revision) return action()
        refresh?.let(handler::removeCallbacks)
        val pending=Runnable { refresh=null; action() }
        refresh=pending
        handler.postDelayed(pending,750)
    }

    fun host(url: String) = runCatching { URI(url).host?.lowercase()?.trimEnd('.').orEmpty() }.getOrDefault("")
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
            acknowledged = message.optInt("revision")
            if (acknowledged==revision) refresh?.let { handler.removeCallbacks(it); it.run() }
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
        revision++
        port?.postMessage(JSONObject().put("enabled", enabled).put("exceptions", JSONArray(exceptions.toList()))
            .put("enhanced",enhanced).put("strong",JSONArray(strongSites.toList()))
            .put("standard",JSONArray(standardSites.toList())).put("revision",revision)
            // GeckoBundle arrays must be homogeneous. Keep the mixed rule tuples inside JSON.
            .put("personal",personal.wire().toString()).put("noImages",noImages))
    }
}
