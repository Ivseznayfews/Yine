package org.yine.browser.ui

import android.text.format.Formatter
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yine.browser.R
import org.yine.browser.data.Address
import org.yine.browser.data.LibraryFormat
import org.yine.browser.data.Link
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun TabList(browser: Browser) {
    val list = rememberLazyListState(browser.tabs.indexOf(browser.tab).coerceAtLeast(0))
    Column(Modifier.fillMaxWidth()) {
        LazyColumn(Modifier.weight(1f, fill = false), state = list, verticalArrangement = Arrangement.spacedBy(9.dp)) {
            items(browser.tabs) { tab ->
                val current = tab === browser.tab
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(if (current) colors.primaryContainer else colors.surface)
                    .clickable { browser.select(tab) }.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    when {
                        tab.privateMode -> RoundGlyph(R.drawable.ic_hat_glasses)
                        tab.home -> Brand(39.dp)
                        else -> SiteIcon(tab.page)
                    }
                    Column(Modifier.weight(1f)) {
                        Line(if (tab.home) (if (tab.privateMode) "无痕标签" else "伊涅首页") else tab.page.title)
                        Line(if (tab.home) (if (current) "当前标签" else "新标签") else Address.originLabel(tab.url),
                            secondary = true)
                    }
                    if (current) Glyph(R.drawable.ic_check, "当前标签", 18.dp, colors.primary)
                    Action(R.drawable.ic_x, "关闭标签", colors.onSurfaceVariant, size = 19.dp) { browser.close(tab) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton({ browser.newTab(true) }, Modifier.weight(1f).height(48.dp)) {
                Glyph(R.drawable.ic_hat_glasses, size = 19.dp, tint = colors.onPrimaryContainer)
                Spacer(Modifier.width(7.dp))
                Text("无痕标签")
            }
            Button({ browser.newTab(false) }, Modifier.weight(1f).height(48.dp)) {
                Glyph(R.drawable.ic_plus, size = 19.dp, tint = colors.onPrimary)
                Spacer(Modifier.width(6.dp))
                Text("普通标签")
            }
        }
    }
}

@Composable
fun LibraryList(browser: Browser, bookmarks: Boolean) {
    val items = if (bookmarks) browser.library.bookmarks else browser.library.history
    var filter by remember { mutableStateOf("") }
    val matches = items.filter { it.title.contains(filter, true) || it.url.contains(filter, true) }
    val time = remember { DateTimeFormatter.ofPattern("MM/dd HH:mm").withZone(ZoneId.systemDefault()) }
    if (items.isEmpty()) {
        if (bookmarks) EmptyState(R.drawable.ic_bookmark, "还没有书签", "浏览时打开工具箱，轻点「添加书签」")
        else EmptyState(R.drawable.ic_history, "暂无历史记录", "普通标签中访问的网页会出现在这里")
        return
    }
    Column(Modifier.fillMaxWidth()) {
        if (items.size > 5 || filter.isNotEmpty()) {
            OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth().padding(bottom = 12.dp),
                placeholder = { Text("按名称或网址搜索") }, singleLine = true, shape = RoundedCornerShape(20.dp),
                leadingIcon = { Glyph(R.drawable.ic_search) })
        }
        if (matches.isEmpty()) EmptyState(R.drawable.ic_search_x, "没有找到", "试试其他关键词")
        LazyColumn(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(colors.surface)) {
            items(matches, key = { it.url }) { link ->
                Row(Modifier.fillMaxWidth().combinedClickable(onClick = { browser.navigate(link.url) }, onLongClick = {
                    browser.contextLink = link
                    browser.panel = Panel.LINK
                }).padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SiteIcon(link)
                    Column(Modifier.weight(1f)) {
                        Line(link.title)
                        val stamp = if (bookmarks) "" else "  ·  ${time.format(Instant.ofEpochMilli(link.time))}"
                        Line(Address.originLabel(link.url) + stamp, secondary = true)
                    }
                    Action(R.drawable.ic_x, if (bookmarks) "移除书签" else "删除记录", colors.onSurfaceVariant, size = 18.dp) {
                        if (bookmarks) browser.library.unbookmark(link.url) else browser.library.forget(link)
                    }
                }
            }
        }
    }
}

@Composable
fun Downloads(browser: Browser, actions: Actions) {
    val transfers = browser.transfers
    fun size(bytes: Long) = Formatter.formatShortFileSize(actions.context, bytes)
    val active = transfers.active.filter { !it.privateMode || browser.tab.privateMode }
    if (transfers.saved.isEmpty() && active.isEmpty()) {
        EmptyState(R.drawable.ic_folder_down, "暂无下载", "在网页中下载文件或在工具箱中保存 PDF")
        return
    }
    LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        items(active) { file ->
            Group {
                Setting(R.drawable.ic_download, file.name, size(file.bytes) +
                    if (file.length > 0) " / ${size(file.length)}" else " · 保存中",
                    trailing = { Action(R.drawable.ic_x, "取消下载") { transfers.cancel(file) } }) {}
                if (file.length > 0) LinearProgressIndicator({ (file.bytes.toFloat() / file.length).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        items(transfers.saved) { file ->
            Group {
                Setting(R.drawable.ic_file, file.name, size(file.bytes),
                    trailing = { Action(R.drawable.ic_x, "移除下载记录") { transfers.forget(file) } }) { actions.open(file) }
            }
        }
        item { Text("移除记录不会删除已保存的文件。", fontSize = 12.sp, color = colors.onSurfaceVariant) }
    }
}

@Composable
fun ManagePins(browser: Browser) {
    Text("长按首页图标也可以编辑。最多保留 ${LibraryFormat.MAX_PINS} 个网站。", fontSize = 13.sp, color = colors.onSurfaceVariant)
    Group {
        browser.library.pins.forEach { pin ->
            Row(Modifier.fillMaxWidth().clickable { browser.editing = pin; browser.panel = Panel.EDIT_PIN }
                .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SiteIcon(pin, 35.dp)
                Line(pin.title, Modifier.weight(1f))
                Action(R.drawable.ic_pencil, "编辑${pin.title}", colors.onSurfaceVariant, size = 17.dp) {
                    browser.editing = pin
                    browser.panel = Panel.EDIT_PIN
                }
            }
        }
    }
    if (browser.library.pins.size < LibraryFormat.MAX_PINS) Button({
        browser.editing = null
        browser.panel = Panel.EDIT_PIN
    }, Modifier.fillMaxWidth()) { Text("添加网站") }
}

@Composable
fun PinEditor(browser: Browser) {
    val original = browser.editing
    var name by remember { mutableStateOf(original?.title.orEmpty().take(24)) }
    var url by remember { mutableStateOf(original?.url.orEmpty()) }
    var error by remember { mutableStateOf("") }
    val exists = original != null && browser.library.pins.any { it.url == original.url }
    OutlinedTextField(name, { name = it.take(24) }, Modifier.fillMaxWidth(), label = { Text("名称") },
        shape = RoundedCornerShape(18.dp), singleLine = true)
    OutlinedTextField(url, { url = it; error = "" }, Modifier.fillMaxWidth(), label = { Text("网址") }, singleLine = true,
        isError = error.isNotEmpty(), shape = RoundedCornerShape(18.dp))
    if (error.isNotEmpty()) Text(error, color = colors.error, fontSize = 13.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (exists) TextButton({
            browser.library.unpin(original)
            browser.panel = null
        }) { Text("从首页移除", color = colors.error) }
        Button({
            val target = Address.web(url)
            when {
                target == null -> error = "请输入有效网址，例如 example.com"
                browser.library.pins.any { it.url == target && it != original } -> error = "首页已有这个网址"
                browser.library.pin(Link(Address.safeTitle(name, target), target), original) -> browser.panel = null
                else -> error = "快捷访问已满，请先移除一个网站"
            }
        }, Modifier.weight(1f).height(46.dp)) { Text("保存") }
    }
}
