package org.yine.browser.engine

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.yine.browser.data.Address
import org.yine.browser.data.AdFilters

data class AdHit(val host: String, val count: Int, val personal: Int)
data class AdReport(
    val total: Int = 0, val rows: List<AdHit> = emptyList(), val hidden: Int = 0, val manual: Int = 0,
    val redirects: Int = 0, val measured: Boolean = false, val feed: Int = 0
)

/** Page-scoped counters, never serialised to disk. Store neither URLs nor headers. */
class PageBlocks {
    private val rows = linkedMapOf<String,AdHit>()
    private var total = 0
    private var redirects = 0
    @Volatile var generation: Long = 0L
        private set
    @Synchronized fun reset() { generation++; total=0; redirects=0; rows.clear() }
    @Synchronized fun redirect() { redirects++ }
    @Synchronized fun blocked(domain: String, custom: Boolean, epoch: Long) {
        if (epoch!=generation) return
        total++
        val entry = rows[domain] ?: AdHit(domain,0,0)
        if (entry.count!=0 || rows.size<40)
            rows[domain] = AdHit(domain,entry.count+1,entry.personal+(if (custom) 1 else 0))
    }
    @Synchronized fun report() = AdReport(total,rows.values.sortedByDescending { it.count },redirects=redirects)
}

data class PickedElement(val selector: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    companion object {
        fun decode(data: JSONObject, x: Float, y: Float): List<PickedElement> {
            val array=data.optJSONArray("list") ?: return emptyList()
            return (0 until minOf(array.length(),5)).mapNotNull { i ->
                val item=array.optJSONObject(i) ?: return@mapNotNull null
                val selector=item.optString("selector")
                if (!AdFilters.validSelector(selector)) return@mapNotNull null
                val box=item.optJSONArray("rect") ?: return@mapNotNull null
                if (box.length()!=4) return@mapNotNull null
                val (l,t,r,b)=List(4) { box.optDouble(it).toFloat() }
                if (l !in 0f..x || r !in x..1f || t !in 0f..y || b !in y..1f ||
                    r<=l || b<=t || (b-t)*(r-l)>.915f) return@mapNotNull null
                PickedElement(selector,l,t,r,b)
            }.distinctBy { it.selector }
        }
    }
}

/** The web document cannot invoke these commands or commit its own rule. */
class AdInspector(private val browser: Browser) {
    private val shield get() = browser.shield

    private suspend fun query(owner: Tab, target: String, request: JSONObject): JSONObject? =
        withTimeoutOrNull(3200) {
            val generation=owner.blocks.generation
            fun live() = browser.tab===owner && owner.hasPage && owner.url==target &&
                generation==owner.blocks.generation && browser.foreground && owner.hasEngine
            if (!live()) return@withTimeoutOrNull null
            val web=owner.blink?.view
            val raw = if (web==null) owner.connection.command(request) else {
                if (!owner.scripts) return@withTimeoutOrNull null
                val script = "("+shield.inspectSource+")("+request.toString()+")"
                val result = CompletableDeferred<String?>()
                if (!live() || web!==owner.blink?.view) return@withTimeoutOrNull null
                web.evaluateJavascript(script) { result.complete(it) }
                result.await()
            }
            if (!live() || raw==null || raw.length !in 2..32768) return@withTimeoutOrNull null
            val data=runCatching { JSONObject(raw) }.getOrNull() ?: return@withTimeoutOrNull null
            val source=Address.external(data.optString("url")) ?: return@withTimeoutOrNull null
            data.takeIf { source==Address.external(target) }
        }

    suspend fun report(owner: Tab, target: String): AdReport {
        val local=owner.blocks.report()
        val json=query(owner,target,JSONObject().put("action","report")) ?: return local
        val totalHidden=json.optInt("hidden").coerceIn(0,5000)
        val manual=json.optInt("manual").coerceIn(0,totalHidden)
        val feed=json.optInt("feed").coerceIn(0,totalHidden-manual)
        val network=json.optJSONObject("network")?.takeIf { !owner.system }
        if (network==null) return local.copy(hidden=totalHidden,manual=manual,measured=owner.system,feed=feed)
        val rows=network.optJSONArray("rows")
        val results=if (rows==null) emptyList() else (0 until minOf(rows.length(),40)).mapNotNull { i ->
            val row=rows.optJSONObject(i) ?: return@mapNotNull null
            val host=AdFilters.host(row.optString("host")) ?: return@mapNotNull null
            val count=row.optInt("count").coerceIn(0,1_000_000)
            AdHit(host,count,row.optInt("personal").coerceIn(0,count))
        }.distinctBy { it.host }.sortedByDescending { it.count }
        return AdReport(network.optInt("total").coerceIn(0,1_000_000),results,totalHidden,manual,local.redirects,true,feed)
    }

    suspend fun previewAllowed(owner: Tab, target: String): Boolean =
        !owner.privateMode && query(owner,target,JSONObject().put("action","preview"))?.optBoolean("safe")==true

    fun supported(owner: Tab) = owner.hasPage && owner.hasEngine && !owner.privateMode && !owner.search.showing &&
        !owner.fullScreen && (owner.scripts || !owner.system) && AdFilters.host(shield.host(owner.url))!=null &&
        shield.activeFor(shield.host(owner.url))

    suspend fun pick(owner: Tab, target: String, x: Float, y: Float): List<PickedElement> {
        if (!supported(owner) || browser.panel!=Panel.PICK_ELEMENT || x !in 0f..1f || y !in 0f..1f) return emptyList()
        val data=query(owner,target,JSONObject().put("action","pick").put("x",x.toDouble()).put("y",y.toDouble())) ?: return emptyList()
        return PickedElement.decode(data,x,y)
    }

    suspend fun save(owner: Tab, target: String, element: PickedElement): Boolean {
        if (!supported(owner) || browser.panel!=Panel.PICK_ELEMENT || !AdFilters.validSelector(element.selector)) return false
        val line = shield.host(target)+"##"+element.selector
        val original=shield.personal
        val next = runCatching { AdFilters.parse((original.lines+line).joinToString("\n")) }.getOrNull() ?: return false
        if (next.skipped!=0) return false
        val data=query(owner,target,JSONObject().put("action","apply").put("selector",element.selector)
            .put("url",target)) ?: return false
        if (!data.optBoolean("applied") || browser.panel!=Panel.PICK_ELEMENT || original!==shield.personal ||
            !supported(owner)) return false
        shield.replaceRules(next.filters)
        browser.filtersChanged(reload=false)
        return true
    }
}
