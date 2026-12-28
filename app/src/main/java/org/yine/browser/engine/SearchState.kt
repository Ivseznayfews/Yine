package org.yine.browser.engine

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import org.yine.browser.data.SearchBatch
import org.yine.browser.data.SearchPage
import org.yine.browser.data.SearchCard

/** Only the current page's extracted rows are retained, in memory and scoped to one tab. */
class SearchState {
    var page by mutableStateOf<SearchPage?>(null)
        private set
    var batch by mutableStateOf<SearchBatch?>(null)
        private set
    var original by mutableStateOf(false)
        private set
    internal var turnPage by mutableStateOf<((Boolean) -> Unit)?>(null)
    var generation by mutableIntStateOf(0)
        private set
    val showing get() = page != null && !original
    private val scroll = linkedMapOf<SearchPage, Pair<Int, Int>>()
    private val previous = linkedMapOf<SearchPage, Int>()
    private val supplemental = mutableListOf<SearchCard>()
    private var continuation: Int? = null
    private var expanded = false
    var filling by mutableStateOf(false)
        private set
    var finished = false
        private set

    fun begin(url: String, enabled: Boolean, refresh: Boolean = false) {
        val target = if (enabled) SearchPage.parse(url) else null
        if (target != page || refresh) {
            supplemental.clear()
            continuation = null
            filling = false
            finished = false
            expanded = false
        }
        if (target != page) {
            val from = page
            if (from != null && target != null && target.engine == from.engine && target.query == from.query &&
                target.offset == batch?.next && target.offset > from.offset) {
                previous[target] = from.offset
                if (previous.size > 24) previous.remove(previous.keys.first())
            }
            page = target
            original = false
            batch = null
            generation++
        } else if (refresh && page != null) {
            batch = null
            generation++
        }
    }

    fun displayWeb(value: Boolean) {
        original = value && page != null
    }

    fun receive(data: JSONObject): Boolean {
        val current = page ?: return false
        val result = SearchBatch.read(current, data) ?: return false
        if (result.verification || result.empty) {
            supplemental.clear()
            expanded = false
            continuation = null
            finished = false
        }
        if (!result.hasContent && batch?.hasContent == true && !result.verification && !result.empty) return true
        batch = result.copy(
            cards = if (expanded) distinct(result.cards + supplemental) else result.cards,
            next = if (expanded) continuation else result.next,
            previous = previous[current] ?: result.previous)
        return true
    }

    private fun distinct(rows: List<SearchCard>) = rows.distinctBy { it.link.url.substringBefore('#') }.distinctBy { it.identity }

    fun startFilling() { filling = true }
    fun stopFilling(done: Boolean) { filling = false; finished = done }

    /** Extra pages contribute ordinary links only. Preserve the original AI and map cards. */
    fun append(request: SearchPage, result: SearchBatch): Boolean {
        val base = page ?: return false
        val first = batch ?: return false
        if (first.verification || first.empty || request.engine != base.engine || request.query != base.query || request.offset != first.next ||
            request.offset <= base.offset || result.verification || result.empty || result.cards.isEmpty()) return false
        val combined = distinct(first.cards + result.cards)
        if (combined.size == first.cards.size) return false
        supplemental.addAll(result.cards)
        continuation = result.next?.takeIf { it > request.offset }
        expanded = true
        batch = first.copy(cards = combined, next = continuation)
        return true
    }

    fun savedPosition(target: SearchPage) = scroll[target] ?: (0 to 0)
    fun rememberPosition(target: SearchPage, index: Int, offset: Int) {
        scroll.remove(target)
        scroll[target] = index to offset
        if (scroll.size > 8) scroll.remove(scroll.keys.first())
    }
}
