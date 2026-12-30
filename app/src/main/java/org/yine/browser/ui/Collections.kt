package org.yine.browser.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yine.browser.R
import org.yine.browser.data.*
import org.yine.browser.engine.*

@Composable
fun FilterInput(text: String, hint: String, change: (String) -> Unit) {
    OutlinedTextField(text, { change(it.take(160)) }, Modifier.fillMaxWidth().padding(bottom=8.dp),
        singleLine = true, shape = RoundedCornerShape(18.dp),
        leadingIcon = { Glyph(R.drawable.ic_search,size=19.dp,tint=colors.onSurfaceVariant) },
        trailingIcon = if (text.isBlank()) null else ({ Action(R.drawable.ic_x, "清空筛选") { change("") } }),
        placeholder = { Text(hint,fontSize=14.sp) })
}

@Composable
fun <T> FilterRibbon(items: List<T>, selected: T, label: (T) -> String, change: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top=2.dp,bottom=10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            val active = item == selected
            Text(label(item),fontSize=13.sp,fontWeight=if (active) FontWeight.Bold else FontWeight.Medium,
                color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                modifier = Modifier.clip(CircleShape).background(if (active) colors.primary else colors.surface)
                    .clickable { change(item) }.padding(horizontal=15.dp,vertical=10.dp))
        }
    }
}

@Composable
fun TabList(browser: Browser, selecting: Boolean, finish: () -> Unit) {
    val tabs = browser.tabs
    var query by remember { mutableStateOf("") }
    var privateOnly by remember { mutableStateOf(browser.tab.privateMode) }
    var group by remember { mutableStateOf<String?>(null) }
    val area = tabs.filter { it.privateMode == privateOnly }
    val groups = area.map { it.group }.filter { it.isNotEmpty() }.distinct()
    if (group !in groups && group != null) LaunchedEffect(group) { group = null }
    val shown = area.filter {
        (group == null || it.group == group) &&
            (query.isBlank() || it.url.contains(query,true) || it.title.contains(query,true) || it.group.contains(query,true))
    }
    var chosen by remember(selecting,privateOnly,group,query) { mutableStateOf(emptySet<Tab>()) }
    val selected = chosen.intersect(shown.toSet())
    val choices = selected.takeIf { selecting }
    var undo by remember(privateOnly) { mutableStateOf<ClosedCards?>(null) }
    LaunchedEffect(undo,selecting,browser.foreground,browser.library.saveHistory) {
        if (selecting || !browser.foreground || !browser.library.saveHistory) undo=null
        else if (undo!=null) { kotlinx.coroutines.delay(8000); undo=null }
    }
    fun toggle(tab: Tab) { chosen=if (tab in chosen) chosen-tab else chosen+tab }
    fun close(targets: Set<Tab>) {
        undo=browser.closeCards(targets)
        finish()
    }
    val list = key(privateOnly,group,query) { rememberLazyListState(shown.indexOf(browser.tab).coerceAtLeast(0)) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                FilterRibbon(listOf(false,true),privateOnly, { p ->
                    (if (p) "无痕 " else "普通 ") + tabs.count { it.privateMode == p }
                }) { privateOnly = it; group = null; query = "" }
            }
            if (selecting) TextButton({ chosen=if (selected.size==shown.size) emptySet() else shown.toSet() },enabled=shown.isNotEmpty()) {
                Text(if (selected.isNotEmpty() && selected.size==shown.size) "取消全选" else "全选")
            }
            else if (privateOnly && area.isNotEmpty()) TextButton({ browser.closePrivateTabs() }) { Text("关闭无痕",color=colors.error) }
            else if (!privateOnly && browser.recent.isNotEmpty()) TextButton({ browser.panel=Panel.RECENT }) {
                Glyph(R.drawable.ic_undo,size=16.dp,tint=colors.primary)
                Text("  最近关闭")
            }
        }
        if (area.size > 4 || query.isNotEmpty()) FilterInput(query,"查找标签、域名或分组") { query = it }
        if (groups.isNotEmpty()) FilterRibbon(listOf<String?>(null)+groups, group, { it ?: "全部分组" }) { group = it }
        if (shown.isEmpty()) EmptyState(if (privateOnly) R.drawable.ic_hat_glasses else R.drawable.ic_square_stack,
            if (query.isNotBlank()) "没有匹配的标签" else "还没有打开标签", "可从下方新建标签")
        if (browser.library.tabGrid) key(privateOnly,group,query) {
            TabGrid(browser,shown,choices,::toggle) { close(setOf(it)) }
        }
        else LazyColumn(Modifier.weight(1f, fill = false), state = list, verticalArrangement = Arrangement.spacedBy(9.dp)) {
            items(shown,key={it.cardId}) { tab ->
                val current = tab === browser.tab
                val accent = toolTints()[Math.floorMod(tab.group.hashCode(),4)]
                fun menu() { browser.tabTarget = tab; browser.panel = Panel.TAB_ACTIONS }
                val highlight = if (selecting) tab in selected else current
                val interaction = if (selecting) Modifier.tabChoice(highlight) { toggle(tab) }
                    else Modifier.combinedClickable(onClick={browser.select(tab)},onLongClick=::menu,onLongClickLabel="整理标签")
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(if (highlight) colors.primaryContainer else colors.surface)
                    .then(interaction)
                    .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    when {
                        tab.privateMode -> RoundGlyph(R.drawable.ic_hat_glasses)
                        tab.home -> Brand(39.dp)
                        else -> SiteIcon(tab.page)
                    }
                    Column(Modifier.weight(1f).padding(start=11.dp)) {
                        Line(if (tab.home) (if (tab.privateMode) "无痕标签" else "伊涅首页") else tab.page.title)
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                            if (tab.pinned) Glyph(R.drawable.ic_pin,"已固定",13.dp,colors.primary)
                            if (tab.group.isNotEmpty()) {
                                Spacer(Modifier.size(7.dp).background(accent,CircleShape))
                                Text(tab.group.take(9),fontSize=11.sp,color=accent,maxLines=1)
                            }
                            Line(if (tab.home) (if (current) "当前标签" else "新标签") else Address.originLabel(tab.url),
                                secondary = true)
                        }
                    }
                    if (current) Glyph(R.drawable.ic_check, "当前标签", 17.dp, colors.primary)
                    if (selecting) ChoiceMark(highlight,Modifier.padding(horizontal=12.dp))
                    else {
                        Action(R.drawable.ic_menu_dots,"整理标签",colors.onSurfaceVariant,size=18.dp,onClick=::menu)
                        if (!tab.pinned) Action(R.drawable.ic_x,"关闭标签",colors.onSurfaceVariant,size=18.dp) {
                            close(setOf(tab))
                        }
                    }
                }
            }
        }
        if (selecting) {
            TabBatchBar(browser,shown,selected,groups,{ chosen=it },::close,finish)
        } else if (undo!=null) {
            undo?.let { batch -> UndoBar(batch.items.size) {
                browser.undoCloseCards(batch)
                undo=null
            } }
        } else Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton({ browser.newTab(true) }, Modifier.weight(1f).height(48.dp)) {
                Glyph(R.drawable.ic_hat_glasses, size = 19.dp, tint = colors.onPrimaryContainer)
                Spacer(Modifier.width(7.dp)); Text("无痕标签")
            }
            Button({ browser.newTab(false) }, Modifier.weight(1f).height(48.dp)) {
                Glyph(R.drawable.ic_plus, size = 19.dp, tint = colors.onPrimary)
                Spacer(Modifier.width(6.dp)); Text("普通标签")
            }
        }
    }
}

@Composable
fun TabActions(browser: Browser, target: Tab) {
    var group by remember(target) { mutableStateOf(target.group) }
    var pinned by remember(target) { mutableStateOf(target.pinned) }
    val groups = browser.tabs.filter { it.privateMode == target.privateMode }.map { it.group }.filter(String::isNotBlank).distinct()
    val index = browser.tabs.indexOf(target)
    Line(if (target.home) "伊涅首页" else target.page.title)
    OutlinedTextField(group,{ group = it.take(24) },Modifier.fillMaxWidth(),label={Text("标签组名称，留空可移出分组")},
        singleLine=true,shape=RoundedCornerShape(18.dp))
    if (groups.isNotEmpty()) FilterRibbon(listOf("")+groups,group,{it.ifEmpty { "无分组" }}) { group = it }
    Group {
        Setting(R.drawable.ic_pin,"固定在前面","批量整理时保留",trailing={ Switch(pinned,null) }) { pinned = !pinned }
        Setting(R.drawable.ic_move,"调整顺序","第 ${index+1} 个标签",trailing={
            Row {
                Action(R.drawable.ic_chevron_up,"上移标签",enabled=browser.tabs.getOrNull(index-1)?.pinned == target.pinned) { browser.moveTab(target,-1) }
                Action(R.drawable.ic_chevron_down,"下移标签",enabled=browser.tabs.getOrNull(index+1)?.pinned == target.pinned) { browser.moveTab(target,1) }
            }
        }) {}
    }
    Button({ browser.organize(target,group,pinned) },Modifier.fillMaxWidth().height(46.dp)) { Text("保存分组与固定状态") }
    var closing by remember { mutableStateOf<Boolean?>(null) }
    Group {
        if (!target.home) Setting(R.drawable.ic_copy,"复制标签页","新标签打开当前网址") {
            browser.openLater(target.page,target,true)
        }
        if (target.group.isNotBlank()) Setting(R.drawable.ic_square_stack,"关闭同组其他标签") { closing = true }
        Setting(R.drawable.ic_square_stack,"关闭其他${if(target.privateMode) "无痕" else "普通"}标签") { closing = false }
        Setting(R.drawable.ic_x,"关闭此标签",warning=true) { browser.panel = Panel.TABS; browser.close(target) }
    }
    closing?.let { groupOnly ->
        AlertDialog(onDismissRequest = { closing=null }, title={ Text(if (groupOnly) "关闭同组其他标签？" else "关闭其他标签？") },
            text={ Text("当前选择和已固定的标签会保留，未提交的内容会丢失。") },
            confirmButton={ TextButton({ browser.closeOthers(target,groupOnly) }) { Text("确认关闭",color=colors.error) } },
            dismissButton={ TextButton({ closing=null }) { Text("取消") } })
    }
}

@Composable
fun RecentList(browser: Browser) {
    if (browser.recent.isEmpty()) EmptyState(R.drawable.ic_undo,"暂无记录","这里只保留本次使用中关闭的普通网页")
    else LazyColumn(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(colors.surface)) {
        items(browser.recent,key={it.link.url}) { item ->
            Setting(R.drawable.ic_undo,item.link.title,Address.originLabel(item.link.url),
                trailing={ Action(R.drawable.ic_x,"移除关闭记录") { browser.recent.remove(item) } }) { browser.reopen(item) }
        }
    }
}

@Composable
fun Journey(browser: Browser) {
    val tab = browser.tab
    val entries = tab.journey.asReversed()
    if (entries.isEmpty()) EmptyState(R.drawable.ic_history,"还没有跳转记录","当前标签访问过的页面会显示在这里")
    else LazyColumn(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(colors.surface),
        state=rememberLazyListState(entries.indexOfFirst { it.first == tab.journeyIndex }.coerceAtLeast(0))) {
        items(entries) { (index,item) ->
            Setting(if(index == tab.journeyIndex) R.drawable.ic_check else R.drawable.ic_history,
                item.title,Address.originLabel(item.url)) { browser.jumpTo(index) }
        }
    }
}
