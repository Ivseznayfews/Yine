package org.yine.browser.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yine.browser.R
import org.yine.browser.data.*
import org.yine.browser.engine.*

@Composable
fun NovelLibrary(browser: Browser) {
    if (browser.tab.privateMode) return
    val novel = browser.novel
    val shelf = novel.shelf
    var query by remember { mutableStateOf("") }
    var remove by remember { mutableStateOf<NovelBook?>(null) }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) novel.importText(uri)
    }
    val shown = shelf.books.filter { it.name.contains(query,true) || it.page.title.contains(query,true) }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Button({
            try { opener.launch(arrayOf("text/plain","application/octet-stream")) }
            catch (_: ActivityNotFoundException) { browser.notifyUser("未找到系统文件选择器") }
        },Modifier.fillMaxWidth().height(49.dp),enabled=!novel.importing) {
            Glyph(R.drawable.ic_upload,size=19.dp,tint=colors.onPrimary)
            Spacer(Modifier.width(9.dp))
            Text(if (novel.importing) "正在识别章节…" else "导入本地 TXT")
        }
        if (novel.importing) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (shelf.books.isEmpty()) EmptyState(R.drawable.ic_feather,"从第一章开始",
            "在小说网页打开「小说模式」加入书架，也可以导入 16 MB 以内的 TXT。支持 UTF-8、GB18030 和带字节序标记的 UTF-16。")
        else {
            if (shelf.books.size > 3 || query.isNotEmpty()) FilterInput(query,"查找书名或章节") { query=it }
            if (shown.isEmpty()) Text("没有匹配的书籍",color=colors.onSurfaceVariant)
            LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                items(shown,key={it.id}) { item ->
                    Group {
                        Row(Modifier.fillMaxWidth().clickable { novel.open(item) }
                            .padding(start=13.dp,top=14.dp,bottom=14.dp,end=3.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)) {
                            val tint = if (item.local) Color(0xFF39786C) else Color(0xFF385EA2)
                            Box(Modifier.size(48.dp,65.dp).background(
                                Brush.linearGradient(listOf(tint,tint.copy(alpha=.76f))),RoundedCornerShape(3.dp,9.dp,9.dp,3.dp)),
                                contentAlignment=Alignment.Center) {
                                Box(Modifier.align(Alignment.CenterStart).offset(x=5.dp).width(1.dp).fillMaxHeight()
                                    .background(Color.White.copy(alpha=.23f)))
                                Glyph(R.drawable.ic_feather,size=22.dp,tint=Color.White)
                            }
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Line(item.name)
                                Line(item.page.title,secondary=true)
                                Text(if (item.local) "本地 TXT    ${item.number+1} / ${item.count} 章"
                                    else "网页   ·   ${Address.originLabel(item.page.url)}",color=colors.tertiary,
                                    fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                            Action(R.drawable.ic_trash_2,"移出书架",colors.onSurfaceVariant,size=18.dp) { remove=item }
                        }
                    }
                }
            }
            Text("已收录 ${shelf.books.size} / 100 本。网页小说仅保留最近阅读的一章。",fontSize=12.sp,color=colors.onSurfaceVariant)
        }
    }
    remove?.let { book ->
        AlertDialog(onDismissRequest={ remove=null },title={Text("移出书架？")},
            text={Text("将删除《${book.name}》在伊涅内的正文副本和阅读进度。导入的原始文件会保留。")},
            confirmButton={TextButton({novel.remove(book); remove=null}) {Text("移出",color=colors.error)}},
            dismissButton={TextButton({remove=null}) {Text("取消")}})
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentsSheet(browser: Browser) {
    val novel = browser.novel
    val links = novel.contents
    val at = novel.currentIndex
    var query by remember { mutableStateOf("") }
    var reverse by remember { mutableStateOf(false) }
    val order = remember(query,reverse,links) {
        val entries = links.indices.filter { query.isBlank() || links[it].title.contains(query,true) }
        if (reverse) entries.asReversed() else entries
    }
    fun close() {
        novel.showContents = false
        if (novel.chapter?.directory == true) browser.back()
    }
    ModalBottomSheet(onDismissRequest=::close,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        containerColor=colors.background) {
        Column(Modifier.fillMaxWidth().heightIn(max=590.dp).padding(horizontal=18.dp).padding(bottom=14.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(if (links.isEmpty()) "章节目录" else "目录  ·  ${links.size} 章",fontSize=21.sp,
                    fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                if (links.size > 1) TextButton({ reverse=!reverse }) { Text(if (reverse) "正序" else "倒序") }
                Action(R.drawable.ic_x,"关闭目录") { close() }
            }
            if (links.size > 5) FilterInput(query,"查找章节") { query=it }
            if (novel.hasDirectory && novel.chapter?.directory != true)
                TextButton(novel::directory) { Text(if (links.isEmpty()) "读取网站目录" else "更新网站目录") }
            if (links.isEmpty()) Text(if (novel.hasDirectory) "点上方按钮加载网站提供的章节列表。"
                else "本页没有提供可识别的目录。可以从原网页的目录页再次打开小说模式。",
                color=colors.onSurfaceVariant,modifier=Modifier.padding(vertical=18.dp))
            else if (order.isEmpty()) Text("没有找到相关章节",modifier=Modifier.padding(12.dp))
            else key(order) {
                val state = rememberLazyListState(order.indexOf(at).coerceAtLeast(0))
                LazyColumn(Modifier.weight(1f,fill=false),state=state) {
                    items(order,key={it}) { index ->
                        val active = at == index
                        Row(Modifier.fillMaxWidth().background(if (active) colors.primaryContainer else Color.Transparent,RoundedCornerShape(16.dp))
                            .clickable { novel.choose(index) }.padding(horizontal=15.dp,vertical=14.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text(links[index].title,fontSize=16.sp,color=if (active) colors.primary else colors.onSurface,
                                modifier=Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis)
                            if (active) Glyph(R.drawable.ic_book,size=18.dp,tint=colors.primary)
                        }
                    }
                }
            }
        }
    }
}
