package org.yine.browser.engine

import org.yine.browser.data.Address
import org.yine.browser.data.BookmarkFiles
import org.yine.browser.data.Link
import org.yine.browser.data.TabOptions

/** Keep distinct positions in documents, queries, groups and browsing contexts separate. */
private data class PageKey(val url: String, val system: Boolean, val desktop: Boolean,
                           val scripts: Boolean, val group: String, val privateMode: Boolean)

internal fun duplicateTabs(visible: List<Tab>, current: Tab): Set<Tab> {
    val pages = visible.filter { it.hasPage && !it.loading && !it.deviceAccess && Address.external(it.url)!=null }
    val matches = pages.groupBy { PageKey(it.url,it.system,it.desktop,it.scripts,it.group,it.privateMode) }
    return buildSet {
        for (same in matches.values) {
            val keep = same.firstOrNull { it===current } ?: same.firstOrNull { it.pinned }
                ?: same.firstOrNull { it.hasEngine } ?: same.first()
            addAll(same.filter { it !== keep && !it.pinned })
        }
    }
}

/** A short-lived undo record. No live WebView, bitmap, page contents or private tabs. */
internal data class RemovedCard(val index: Int, val page: Link, val options: TabOptions,
                                val scripts: Boolean, val active: Boolean)
internal class ClosedCards(val items: List<RemovedCard>, val remaining: List<String>, val placeholder: String?)

internal fun Browser.selectedTabs(selected: Set<Tab>): List<Tab> {
    val first = selected.firstOrNull() ?: return emptyList()
    if (selected.any { it.privateMode!=first.privateMode || it !in tabs }) return emptyList()
    return tabs.filter { it in selected }
}

internal fun Browser.groupCards(selected: Set<Tab>, name: String) {
    val group = BookmarkFiles.folder(name).take(24)
    selectedTabs(selected).forEach { it.group=group }
    persist()
}

internal fun Browser.pinCards(selected: Set<Tab>, pin: Boolean) {
    val members = selectedTabs(selected)
    if (members.isEmpty()) return
    members.forEach { it.pinned=pin }
    // Stable sort also retains the order of tabs in the other privacy mode.
    tabs.sortByDescending { it.pinned }
    persist()
}
