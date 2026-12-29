package org.yine.browser.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.yine.browser.R
import org.yine.browser.data.*
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel
import org.yine.browser.engine.Transfer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun LibraryList(browser: Browser, bookmarks: Boolean, actions: Actions) {
    val library = browser.library
    val items = if (bookmarks) library.bookmarks else library.history
    var filter by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf<String?>(null) }
    var sorted by remember { mutableStateOf(false) }
    var period by remember { mutableStateOf(Period.ALL) }
    var renaming by remember { mutableStateOf<String?>(null) }
    val folders = remember(items) { items.map { it.folder }.distinct().sorted() }
    val matches = remember(items,filter,folder,sorted,period) {
        val from = period.from()
        val result = items.filter {
            (folder == null || it.folder == folder) && (bookmarks || it.time >= from) &&
                (it.title.contains(filter,true) || it.url.contains(filter,true) || it.folder.contains(filter,true))
        }
        if (sorted) result.sortedBy { it.title.lowercase() } else result
    }
    val time = remember { DateTimeFormatter.ofPattern("MM/dd HH:mm").withZone(ZoneId.systemDefault()) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && uri.scheme == "content") scope.launch {
            busy = true
            val links = withContext(Dispatchers.IO) {
                runCatching { actions.context.contentResolver.openInputStream(uri)?.use(BookmarkFiles::read) }.getOrNull()
            }
            busy = false
            if (browser.panel != Panel.BOOKMARKS) return@launch
            if (links.isNullOrEmpty()) browser.notifyUser("没有可读取的网页书签，请选择 8 MB 以内的 HTML 文件")
            else { browser.pendingBookmarks = links; browser.panel = Panel.IMPORT_BOOKMARKS }
        }
    }
    Column(Modifier.fillMaxWidth()) {
        if (bookmarks) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                FilledTonalButton({ browser.editBookmark(Link("","",folder=folder.orEmpty())) },
                    contentPadding=PaddingValues(horizontal=12.dp)) {
                    Glyph(R.drawable.ic_plus,size=17.dp,tint=colors.primary)
                    Text(" 新建")
                }
                TextButton({
                    runCatching { open.launch(arrayOf("text/html","application/xhtml+xml","text/plain","application/octet-stream")) }
                        .onFailure { browser.notifyUser("找不到系统文件选择器") }
                },enabled=!busy) { Text("导入") }
                TextButton({
                    val export = matches
                    busy = true
                    scope.launch {
                        val bytes = withContext(Dispatchers.Default) { BookmarkFiles.export(export) }
                        busy = false
                        if (browser.panel == Panel.BOOKMARKS) browser.transfers.offer(Transfer("伊涅书签.html","text/html",
                            bytes.size.toLong(),bytes.inputStream(),browser.tab.privateMode))
                    }
                },enabled=matches.isNotEmpty() && !busy) { Text("导出 ${matches.size}") }
                Action(R.drawable.ic_move, "书签排序",if (sorted) colors.primary else colors.onSurfaceVariant) {
                    sorted = !sorted
                    browser.notifyUser(if (sorted) "按名称排序" else "按收藏顺序排列")
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (items.isEmpty()) {
            if (bookmarks) EmptyState(R.drawable.ic_bookmark, "还没有书签", "可新建书签，或从其他浏览器导入 HTML 书签文件")
            else EmptyState(R.drawable.ic_history, "暂无历史记录", if (library.saveHistory)
                "普通标签中访问的网页会出现在这里" else "已关闭浏览历史记录")
            return@Column
        }
        FilterInput(filter,"搜索名称、网址或文件夹") { filter = it }
        if (!bookmarks) FilterRibbon(Period.entries.reversed(),period,{it.title}) { period = it }
        else if (folders.any { it.isNotEmpty() }) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    FilterRibbon(listOf<String?>(null)+folders,folder,{ it?.ifBlank { "未分类" } ?: "全部" }) { folder = it }
                }
                if (!folder.isNullOrEmpty()) Action(R.drawable.ic_pencil,"更改文件夹名称") { renaming = folder }
            }
        }
        if (matches.isEmpty()) EmptyState(R.drawable.ic_search_x, "没有找到", "可更改筛选条件")
        LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false).clip(RoundedCornerShape(22.dp)).background(colors.surface)) {
            items(matches, key = { it.url }) { link ->
                Row(Modifier.fillMaxWidth().combinedClickable(onClick = { browser.navigate(link.url) }, onLongClick = {
                    browser.contextLink = link
                    browser.panel = Panel.LINK
                }).padding(start = 14.dp, top = 9.dp, bottom = 9.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    SiteIcon(link)
                    Column(Modifier.weight(1f).padding(start=12.dp)) {
                        Line(link.title)
                        val stamp = if (bookmarks) link.folder.takeIf { it.isNotBlank() }?.let { "  ·  $it" }.orEmpty()
                            else "  ·  ${time.format(Instant.ofEpochMilli(link.time))}"
                        Line(Address.originLabel(link.url) + stamp, secondary = true)
                    }
                    if (bookmarks) Action(R.drawable.ic_pencil,"编辑书签",colors.onSurfaceVariant,size=18.dp) {
                        browser.editBookmark(link,link)
                    } else Action(R.drawable.ic_x,"删除记录",colors.onSurfaceVariant,size=18.dp) {
                        library.forget(link)
                        browser.recent.removeAll { it.link.url == link.url }
                    }
                }
            }
        }
    }
    renaming?.let { value ->
        AlertDialog(onDismissRequest={ renaming=null },title={ Text("整理文件夹") },text={
            OutlinedTextField(value,{renaming=it.take(48)},label={ Text("留空可移到未分类") },singleLine=true)
        },confirmButton={ TextButton({
            library.renameFolder(folder.orEmpty(),value)
            folder = BookmarkFiles.folder(value)
            renaming = null
        }) { Text("保存") } },dismissButton={ TextButton({ renaming=null }) { Text("取消") } })
    }
}

@Composable
fun ImportBookmarks(browser: Browser) {
    val pending = browser.pendingBookmarks
    val new = browser.library.importable(pending)
    RoundGlyph(R.drawable.ic_folder)
    Text("将添加 ${new.size} 条书签",style=MaterialTheme.typography.titleLarge)
    Text("共读取 ${pending.size} 条有效链接。自动跳过重复网址，保留现有书签。最多保存 ${LibraryFormat.MAX_BOOKMARKS} 条，嵌套文件夹取最近一级。",
        color=colors.onSurfaceVariant,lineHeight=22.sp)
    Group {
        new.take(4).forEach { row -> Column(Modifier.padding(horizontal=16.dp,vertical=10.dp)) {
            Line(row.title)
            Line(listOf(row.folder,Address.originLabel(row.url)).filter(String::isNotBlank).joinToString("  ·  "),secondary=true)
        } }
    }
    Button({
        val count = browser.library.mergeBookmarks(new)
        browser.panel=Panel.BOOKMARKS
        browser.notifyUser("已导入 $count 条书签")
    },Modifier.fillMaxWidth(),enabled=new.isNotEmpty()) { Text("确认导入") }
    TextButton({ browser.panel=Panel.BOOKMARKS },Modifier.fillMaxWidth()) { Text("返回书签") }
}

@Composable
fun BookmarkEditor(browser: Browser) {
    val original = browser.bookmarkTarget
    val link = browser.bookmarkDraft
    var name by remember { mutableStateOf(link.title) }
    var url by remember { mutableStateOf(link.url) }
    var folder by remember { mutableStateOf(link.folder) }
    var error by remember { mutableStateOf("") }
    val groups = browser.library.bookmarks.map { it.folder }.filter(String::isNotBlank).distinct()
    val shape = RoundedCornerShape(18.dp)
    OutlinedTextField(name,{name=it.take(140)},Modifier.fillMaxWidth(),label={Text("书签名称")},singleLine=true,shape=shape)
    OutlinedTextField(url,{url=it.take(8192); error=""},Modifier.fillMaxWidth(),label={Text("网址")},singleLine=true,shape=shape)
    OutlinedTextField(folder,{folder=it.take(48)},Modifier.fillMaxWidth(),label={Text("文件夹，可输入新名称")},singleLine=true,shape=shape)
    if (groups.isNotEmpty()) FilterRibbon(listOf("")+groups,folder,{it.ifEmpty { "未分类" }}) {folder=it}
    if (error.isNotEmpty()) Text(error,color=colors.error)
    Button({
        val target = Address.web(url)
        when {
            target == null -> error="请输入有效的网页地址"
            browser.library.editBookmark(original,Link(name,target,folder=folder)) -> browser.panel=Panel.BOOKMARKS
            else -> error="书签已存在或数量已达上限"
        }
    },Modifier.fillMaxWidth().height(46.dp)) {Text("保存书签")}
    if (original != null) TextButton({
        browser.library.unbookmark(original.url)
        browser.panel=Panel.BOOKMARKS
    },Modifier.fillMaxWidth()) { Text("移除书签",color=colors.error) }
}
