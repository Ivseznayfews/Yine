package org.yine.browser.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.yine.browser.R
import org.yine.browser.data.*
import org.yine.browser.engine.*
import kotlin.math.roundToInt

@Composable
fun SavedArticles(browser: Browser) {
    val shelf = browser.reader.shelf
    var query by remember { mutableStateOf("") }
    var deletion by remember { mutableStateOf<SavedArticle?>(null) }
    val shown = shelf.books.filter { it.source.title.contains(query,true) || it.source.url.contains(query,true) }
    Column(Modifier.fillMaxWidth()) {
        if (shelf.books.isEmpty()) EmptyState(R.drawable.ic_shelf,"随时离线阅读","在网页工具箱打开「阅读模式」，点右上角的书签图标即可保存正文。")
        else {
            FilterInput(query,"按标题或网站搜索") { query=it }
            if (shown.isEmpty()) EmptyState(R.drawable.ic_search_x,"没有匹配的文章","尝试其他关键词")
            LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                items(shown,key={it.id}) { item ->
                    Group {
                        Row(Modifier.fillMaxWidth().clickable { browser.reader.open(item) }
                            .padding(start=14.dp,top=14.dp,bottom=14.dp,end=5.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            SiteIcon(item.source,37.dp)
                            Column(Modifier.weight(1f)) {
                                Line(item.source.title)
                                Spacer(Modifier.height(5.dp))
                                Line(Address.originLabel(item.source.url)+"  ·  ${item.characters} 字",secondary=true)
                                if (item.progress > 0) Text("继续阅读",color=colors.tertiary,fontSize=12.sp)
                            }
                            Action(R.drawable.ic_trash_2,"移除离线文章",colors.onSurfaceVariant,size=18.dp) { deletion=item }
                        }
                    }
                }
                item { Text("仅保存正文。共 ${shelf.books.size} / 200 篇",fontSize=12.sp,color=colors.onSurfaceVariant) }
            }
        }
    }
    deletion?.let { item ->
        AlertDialog(onDismissRequest={ deletion=null },title={Text("删除本机副本？")},
            text={Text(item.source.title)},confirmButton={TextButton({browser.reader.remove(item); deletion=null}){Text("删除",color=colors.error)}},
            dismissButton={TextButton({deletion=null}){Text("取消")}})
    }
}

@Composable
fun ReaderScreen(browser: Browser, actions: Actions) {
    val reader = browser.reader
    val shelf = reader.shelf
    val page = reader.article
    val (paper,ink) = when(shelf.theme) {
        1 -> Color(0xFFFFFEFB) to Color(0xFF232B3C)
        2 -> Color(0xFFF8EED9) to Color(0xFF4B3B2C)
        3 -> Color(0xFF111B29) to Color(0xFFD8E0EE)
        else -> colors.background to colors.onSurface
    }
    Surface(Modifier.fillMaxSize(),color=paper,contentColor=ink) {
        Column(Modifier.safeDrawingPadding().fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max=740.dp).fillMaxWidth().padding(horizontal=5.dp,vertical=4.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Action(R.drawable.ic_arrow_left,"退出阅读",ink,onClick=browser::back)
                Column(Modifier.weight(1f).padding(horizontal=4.dp)) {
                    Text(if (reader.saved != null) "离线阅读" else "阅读模式",fontSize=16.sp,fontWeight=FontWeight.SemiBold)
                    if (page!=null) Text(Address.originLabel(page.link.url),fontSize=11.sp,maxLines=1,color=ink.copy(alpha=.7f))
                }
                if (page!=null) {
                    if (!browser.tab.privateMode) {
                        val stored = shelf.books.any { it.source.url == page.link.url }
                        Action(if (stored) R.drawable.ic_bookmark_check else R.drawable.ic_bookmark_plus,
                            if (stored) "已保存，打开离线阅读列表" else "保存离线正文",ink) {
                            if (stored) browser.panel = Panel.SAVED else reader.save()
                        }
                    }
                    Action(R.drawable.ic_share_2,"分享原文链接",ink) { actions.share(page.link.url) }
                    Action(R.drawable.ic_external_link,"访问原网页",ink) {
                        if (reader.saved != null) browser.navigate(page.link.url) else browser.panel=null
                    }
                }
            }
            when {
                reader.error.isNotEmpty() -> Column(Modifier.weight(1f),verticalArrangement=Arrangement.Center,
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(reader.error,modifier=Modifier.padding(horizontal=24.dp))
                    Button({ reader.open(reader.saved) },Modifier.padding(16.dp)) { Text("重试") }
                }
                page==null -> Box(Modifier.weight(1f),contentAlignment=Alignment.Center) { CircularProgressIndicator() }
                else -> key(page) { ReaderBody(page, browser, actions, ink) }
            }
        }
    }
}

@Composable
private fun ColumnScope.ReaderBody(page: Article, browser: Browser, actions: Actions, ink: Color) {
    val reader=browser.reader
    val shelf=reader.shelf
    val saved = remember { reader.saved }
    val state=rememberLazyListState(saved?.progress?.coerceIn(0,page.paragraphs.size) ?: 0,saved?.offset ?: 0)
    val voice=remember { ReaderVoice(actions.context,page,browser::notifyUser) }
    val privateMode = browser.tab.privateMode
    val scope=rememberCoroutineScope()
    var style by remember { mutableStateOf(false) }
    val family=if (shelf.serif) FontFamily.Serif else FontFamily.SansSerif
    val size=shelf.size
    val ratio = listOf(1.45f,1.75f,2.05f)[shelf.spacing]
    fun keep() {
        if (!privateMode) shelf.bookmark(page.link.url,state.firstVisibleItemIndex,state.firstVisibleItemScrollOffset)
    }
    DisposableEffect(Unit) { onDispose { keep(); voice.dispose() } }
    LaunchedEffect(browser.foreground) { if (!browser.foreground) { voice.pause(); keep() } }
    LaunchedEffect(voice.at,voice.active) {
        if (voice.active && voice.at >= 0) state.animateScrollToItem(voice.at+1)
    }
    val progress by remember { derivedStateOf {
        if (!state.canScrollForward && state.layoutInfo.totalItemsCount > 0) 1f
        else state.firstVisibleItemIndex.toFloat()/page.paragraphs.size
    } }
    LinearProgressIndicator(progress={ progress },modifier=Modifier.fillMaxWidth().height(2.dp),
        color=ink.copy(alpha=.6f),trackColor=ink.copy(alpha=.07f))
    LazyColumn(Modifier.widthIn(max=700.dp).fillMaxWidth().weight(1f),state=state,
        contentPadding=PaddingValues(horizontal=24.dp,vertical=20.dp)) {
        item {
            Text(page.link.title,fontWeight=FontWeight.Bold,fontFamily=family,fontSize=(size+8).sp,lineHeight=(size+18).sp)
            Row(Modifier.padding(top=14.dp,bottom=24.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("${page.characters} 字   ·   约 ${(page.characters/450+1).coerceAtLeast(1)} 分钟",
                    fontSize=13.sp,color=ink.copy(alpha=.63f))
                if (page.limited) Text("   ·   长文节选",fontSize=13.sp,color=ink.copy(alpha=.63f))
            }
        }
        itemsIndexed(page.paragraphs) { i,line ->
            SelectionContainer {
                Text(line,modifier=Modifier.fillMaxWidth().padding(bottom=(size*.85f).dp)
                    .background(if (voice.at == i && voice.active) ink.copy(alpha=.10f) else Color.Transparent,
                        RoundedCornerShape(6.dp)),fontSize=size.sp,lineHeight=(size*ratio).sp,fontFamily=family)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(vertical=14.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Text(if (page.limited) "节选结束" else "全文结束",color=ink.copy(alpha=.52f),fontSize=13.sp)
                TextButton({ scope.launch { state.scrollToItem(0) } }) {Text("回到开头",color=ink)}
            }
        }
    }
    if (style) Surface(Modifier.widthIn(max=680.dp).fillMaxWidth().heightIn(max=220.dp),shape=RoundedCornerShape(24.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=16.dp,vertical=12.dp)) {
            FilterRibbon(listOf(0,1,2,3),shelf.theme,{listOf("跟随","纸白","暖纸","暗夜")[it]}) {shelf.style(theme=it)}
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                Action(R.drawable.ic_minus,"缩小正文",enabled=size>14) { shelf.style(size=size-1) }
                Text("${size}sp")
                Action(R.drawable.ic_plus,"放大正文",enabled=size<34) { shelf.style(size=size+1) }
                TextButton({shelf.style(serif=!shelf.serif)}) {Text(if(shelf.serif) "衬线" else "无衬线")}
                TextButton({shelf.style(spacing=(shelf.spacing+1)%3)}) {Text("行距 ${shelf.spacing+1}")}
            }
            FilterRibbon(listOf(.75f,1f,1.25f,1.5f,2f),voice.speed,{ "$it ×" }) {voice.rate(it)}
        }
    }
    Row(Modifier.widthIn(max=700.dp).fillMaxWidth().padding(vertical=4.dp,horizontal=10.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceAround) {
        Action(R.drawable.ic_type,"调整排版和语速",ink) { style=!style }
        Action(if (voice.active) R.drawable.ic_pause else R.drawable.ic_listen, if (voice.active) "暂停朗读" else "离线朗读",ink) {
            if (voice.active) voice.pause() else voice.start((state.firstVisibleItemIndex-1).coerceAtLeast(0))
        }
        Text("${(progress*100).roundToInt()}%",fontSize=13.sp,modifier=Modifier.clip(CircleShape).clickable {
            scope.launch { state.scrollToItem(0) }
        }.padding(horizontal=14.dp,vertical=10.dp))
        Action(R.drawable.ic_copy,"复制正文",ink) { actions.copy(page.plainText()) }
        Action(R.drawable.ic_file_down,"导出文本",ink) {
            val body = page.plainText().toByteArray()
            browser.transfers.offer(Transfer(fileName(page.link.title)+".txt","text/plain",body.size.toLong(),body.inputStream(),privateMode))
        }
    }
}
