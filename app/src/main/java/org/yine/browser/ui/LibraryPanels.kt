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
fun Downloads(browser: Browser, actions: Actions) {
    val transfers = browser.transfers
    fun size(bytes: Long) = Formatter.formatShortFileSize(actions.context, bytes)
    val active = transfers.active.filter { !it.privateMode || browser.tab.privateMode }
    var filter by remember { mutableStateOf("") }
    var largeFirst by remember { mutableStateOf(false) }
    val files = transfers.saved.filter { it.name.contains(filter,true) || it.type.contains(filter,true) }
    if (transfers.saved.isEmpty() && active.isEmpty()) {
        EmptyState(R.drawable.ic_folder_down, "暂无下载", "在网页中下载文件或在工具箱中保存 PDF")
        FilledTonalButton(actions::downloads,Modifier.fillMaxWidth()) { Text("打开系统下载管理器") }
        return
    }
    LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        item {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(actions::downloads) { Text("系统下载管理器") }
                TextButton({ largeFirst = !largeFirst }) { Text(if (largeFirst) "按大小排序" else "按时间排序") }
            }
            if (transfers.saved.size > 3) FilterInput(filter,"搜索文件名或格式") { filter=it }
        }
        items(active) { file ->
            Group {
                Setting(R.drawable.ic_download, file.name, size(file.bytes) +
                    if (file.length > 0) " / ${size(file.length)}" else " · 保存中",
                    trailing = { Row {
                        Action(if (file.paused) R.drawable.ic_arrow_right else R.drawable.ic_pause,
                            if (file.paused) "继续下载" else "暂停下载",size=18.dp) { file.paused = !file.paused }
                        Action(R.drawable.ic_x, "取消下载") { transfers.cancel(file) }
                    } }) { file.paused = !file.paused }
                if (file.length > 0) LinearProgressIndicator({ (file.bytes.toFloat() / file.length).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        items(if (largeFirst) files.sortedByDescending { it.bytes } else files) { file ->
            Group {
                Setting(R.drawable.ic_file, file.name, size(file.bytes),
                    trailing = { Row {
                        Action(R.drawable.ic_share_2,"分享文件",size=18.dp) { actions.shareFile(file) }
                        Action(R.drawable.ic_x, "移除下载记录") { transfers.forget(file) }
                    } }) { actions.open(file) }
            }
        }
        item { Text("移除记录不会删除已保存的文件。", fontSize = 12.sp, color = colors.onSurfaceVariant) }
    }
}

@Composable
fun ManagePins(browser: Browser) {
    Text("长按首页图标也可以编辑。最多保留 ${LibraryFormat.MAX_PINS} 个网站。", fontSize = 13.sp, color = colors.onSurfaceVariant)
    Group {
        browser.library.pins.forEachIndexed { index, pin ->
            Row(Modifier.fillMaxWidth().clickable { browser.editing = pin; browser.panel = Panel.EDIT_PIN }
                .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SiteIcon(pin, 35.dp)
                Line(pin.title, Modifier.weight(1f))
                if (browser.library.pins.size > 1) {
                    Action(R.drawable.ic_chevron_up,"前移快捷访问",enabled=index>0) { browser.library.movePin(index,-1) }
                    Action(R.drawable.ic_chevron_down,"后移快捷访问",enabled=index<browser.library.pins.lastIndex) { browser.library.movePin(index,1) }
                }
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
