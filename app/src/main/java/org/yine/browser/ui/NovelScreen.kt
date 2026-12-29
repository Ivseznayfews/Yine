package org.yine.browser.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.yine.browser.R
import org.yine.browser.data.*
import org.yine.browser.engine.*
import kotlin.math.roundToInt

@Composable
fun NovelScreen(browser: Browser) {
    val reader = browser.novel
    val chapter = reader.chapter
    val book = reader.book
    val privateMode = browser.tab.privateMode
    val (paper,ink,accent) = when (browser.reader.shelf.theme) {
        1 -> Triple(Color(0xFFFFFEFB),Color(0xFF253146),Color(0xFF3C6196))
        2 -> Triple(Color(0xFFF8EED9),Color(0xFF493A2B),Color(0xFF916039))
        3 -> Triple(Color(0xFF111B29),Color(0xFFD8E0EE),Color(0xFF93C4B5))
        else -> if (LocalNight.current) Triple(Color(0xFF151E25),Color(0xFFD9E3E1),Color(0xFFA3CFC0))
            else Triple(Color(0xFFF4F5ED),Color(0xFF263A33),Color(0xFF3D7060))
    }
    var naming by remember { mutableStateOf(false) }
    BackHandler(enabled=!reader.showControls) { reader.showControls=true }
    Surface(Modifier.fillMaxSize(),color=paper,contentColor=ink) {
        Column(Modifier.fillMaxSize().safeDrawingPadding(),horizontalAlignment=Alignment.CenterHorizontally) {
            if (reader.showControls) Row(Modifier.widthIn(max=760.dp).fillMaxWidth().padding(horizontal=4.dp,vertical=4.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Action(R.drawable.ic_arrow_left,"退出小说模式",ink,onClick=browser::back)
                Column(Modifier.weight(1f).padding(horizontal=4.dp)) {
                    val title = book?.name ?: chapter?.bookTitle?.takeIf { it != chapter.article.link.title } ?: "小说模式"
                    Text(title,fontWeight=FontWeight.SemiBold,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    val detail = when {
                        privateMode -> "无痕阅读 · 不保存进度"
                        chapter == null -> "正在整理章节"
                        chapter.local -> "本地 TXT   ·   ${chapter.number+1} / ${chapter.contents.size} 章"
                        else -> Address.originLabel(chapter.article.link.url) +
                            (if (book != null && reader.openFromShelf && browser.tab.url != chapter.article.link.url) "   ·   本机副本" else "")
                    }
                    Text(detail,color=ink.copy(alpha=.63f),fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                if (!privateMode) {
                    if (chapter != null && !chapter.local && !chapter.directory && book == null)
                        Action(R.drawable.ic_bookmark_plus,"加入小说书架",accent,!reader.busy) { naming=true }
                    Action(R.drawable.ic_shelf,"打开小说书架",accent) { browser.panel=Panel.NOVELS }
                }
                if (chapter != null && !chapter.local) Action(R.drawable.ic_external_link,"打开章节原文",ink) {
                    if (browser.tab.hasPage && browser.tab.url == chapter.article.link.url) browser.panel=null
                    else browser.navigate(chapter.article.link.url)
                }
            }
            if (reader.busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp),color=accent)
            if (reader.message.isNotEmpty()) Row(Modifier.fillMaxWidth().background(accent.copy(alpha=.09f)).padding(horizontal=18.dp,vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Text(reader.message,modifier=Modifier.weight(1f),fontSize=14.sp)
                if (chapter == null) TextButton({reader.open(book)}) {Text("重试",color=accent)}
                TextButton({ browser.panel=null }) { Text("退出",color=accent) }
            }
            if (chapter == null || chapter.directory) Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                if (reader.busy) CircularProgressIndicator(color=accent)
                else if (chapter?.directory == true) Button({reader.showContents=true}) { Text("查看目录") }
                else Glyph(R.drawable.ic_feather,size=42.dp,tint=accent.copy(alpha=.64f))
            }
            else key(chapter) { ChapterBody(browser,chapter,ink,accent) }
        }
    }
    if (reader.showContents) ContentsSheet(browser)
    if (naming && chapter != null) {
        var name by remember { mutableStateOf(chapter.bookTitle) }
        AlertDialog(onDismissRequest={naming=false},title={Text("加入小说书架")},text={
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name,{name=it.take(90)},singleLine=true,label={Text("书名")})
                Text("保存在本机，自动记录进度和最近阅读的一章。其余章节需要联网打开。",fontSize=14.sp)
            }
        },confirmButton={TextButton({reader.add(name); naming=false},enabled=name.isNotBlank()) { Text("加入") }},
            dismissButton={TextButton({naming=false}) {Text("取消")}})
    }
}

@Composable
private fun ColumnScope.ChapterBody(browser: Browser, chapter: Chapter, ink: Color, accent: Color) {
    val novel = browser.novel
    val book = novel.book
    val shelf = novel.shelf
    val style = browser.reader.shelf
    val page = chapter.article
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val voice = remember { ReaderVoice(context,page,browser::notifyUser) }
    val scope = rememberCoroutineScope()
    val count = page.paragraphs.size
    val saved = remember { book?.takeIf { it.matches(chapter) } }
    val state = rememberLazyListState(saved?.paragraph?.coerceIn(0,count+1) ?: 0,saved?.offset ?: 0)
    val bookKey by rememberUpdatedState(book?.id?.takeUnless { browser.tab.privateMode })
    var styleSheet by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(false) }
    var jump by remember { mutableStateOf(false) }
    val dragged by state.interactionSource.collectIsDraggedAsState()
    val size = style.size
    val family = if (style.serif) FontFamily.Serif else FontFamily.SansSerif
    val height = size * listOf(1.45f,1.8f,2.1f)[style.spacing]
    val progress by remember { derivedStateOf {
        val at = state.firstVisibleItemIndex
        val itemHeight = state.layoutInfo.visibleItemsInfo.firstOrNull()?.size?.coerceAtLeast(1) ?: 1
        if (!state.canScrollForward && state.layoutInfo.totalItemsCount > 0) 1f
        else ((at + state.firstVisibleItemScrollOffset.toFloat()/itemHeight)/(count+1)).coerceIn(0f,1f)
    } }
    fun keep() {
        bookKey?.let { shelf.keep(it,chapter,state.firstVisibleItemIndex,state.firstVisibleItemScrollOffset) }
    }
    fun pause() { auto=false; voice.pause() }
    fun turn(direction: Int) {
        if (novel.busy) return
        pause()
        if (direction > 0 && !state.canScrollForward || direction < 0 && !state.canScrollBackward) {
            if (novel.available(direction)) novel.step(direction) else novel.showControls=true
        } else scope.launch {
            val distance = (state.layoutInfo.viewportSize.height - height*density*1.35f).coerceAtLeast(64f)
            state.animateScrollBy(distance*direction)
        }
    }
    val turnLatest by rememberUpdatedState<(Int) -> Unit> { turn(it) }
    DisposableEffect(Unit) {
        novel.turnPage = { turnLatest(it) }
        onDispose { novel.turnPage = null; keep(); voice.dispose() }
    }
    LaunchedEffect(bookKey) {
        if (bookKey != null) snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .collectLatest { delay(800); keep() }
    }
    LaunchedEffect(browser.foreground,novel.busy,novel.showContents) {
        if (!browser.foreground || novel.busy || novel.showContents) { pause(); keep() }
    }
    LaunchedEffect(voice.at,voice.active) {
        if (voice.active && voice.at >= 0) state.animateScrollToItem(voice.at+1)
    }
    LaunchedEffect(auto,shelf.speed,dragged) {
        if (dragged) auto = false
        if (!auto) return@LaunchedEffect
        val rate = listOf(10f,18f,28f,42f,62f)[shelf.speed]*density
        var last = withFrameNanos { it }
        while (auto && state.canScrollForward) {
            val now = withFrameNanos { it }
            state.scrollBy(rate*((now-last).coerceAtMost(100_000_000L)/1_000_000_000f))
            last = now
        }
        auto=false
        if (!state.canScrollForward) novel.showControls=true
    }
    if (novel.showControls) LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth().height(2.dp),
        color=accent,trackColor=ink.copy(alpha=.07f))
    else Row(Modifier.widthIn(max=700.dp).fillMaxWidth().padding(horizontal=21.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(page.link.title,fontSize=12.sp,color=ink.copy(alpha=.58f),maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f))
        Text("${(progress*100).roundToInt()}%",fontSize=12.sp,color=accent)
    }
    LazyColumn(Modifier.widthIn(max=700.dp).fillMaxWidth().weight(1f).pointerInput(shelf.tapPages) {
        detectTapGestures { point ->
            when {
                novel.busy -> Unit
                shelf.tapPages && point.x < this.size.width*.29f -> turnLatest(-1)
                shelf.tapPages && point.x > this.size.width*.71f -> turnLatest(1)
                else -> novel.showControls=!novel.showControls
            }
        }
    },state=state,contentPadding=PaddingValues(horizontal=23.dp,vertical=16.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(top=10.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(32.dp,3.dp).background(accent,CircleShape))
                Text(page.link.title,fontSize=(size+6).sp,fontWeight=FontWeight.Bold,lineHeight=(size+16).sp,fontFamily=family)
                Text("${page.characters} 字     ·     约 ${page.characters/450+1} 分钟" + if (page.limited) "     ·     长文节选" else "",
                    fontSize=12.sp,color=ink.copy(alpha=.63f))
            }
        }
        itemsIndexed(page.paragraphs) { index,line ->
            SelectionContainer {
                Text(line,fontFamily=family,fontSize=size.sp,lineHeight=height.sp,
                    style=LocalTextStyle.current.copy(textIndent=TextIndent(firstLine=(if (shelf.indent) size*2 else 0).sp)),
                    modifier=Modifier.fillMaxWidth().padding(bottom=(size*.64f).dp)
                        .background(if (voice.active && voice.at == index) accent.copy(alpha=.14f) else Color.Transparent,
                            RoundedCornerShape(6.dp)))
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(vertical=24.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Text(if (page.limited) "节选结束" else "本章完",color=accent,fontSize=13.sp)
                Spacer(Modifier.height(12.dp))
                if (novel.available(1)) FilledTonalButton({ novel.step(1) },colors=ButtonDefaults.filledTonalButtonColors(
                    containerColor=accent.copy(alpha=.13f),contentColor=accent)) { Text("继续下一章") }
                else TextButton({ scope.launch { state.scrollToItem(0) } }) { Text("回到章首",color=accent) }
            }
        }
    }
    if (novel.showControls) {
        HorizontalDivider(color=ink.copy(alpha=.08f))
        Row(Modifier.widthIn(max=700.dp).fillMaxWidth().padding(horizontal=13.dp),
            horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            TextButton({ novel.step(-1) },enabled=novel.available(-1),
                colors=ButtonDefaults.textButtonColors(contentColor=accent,disabledContentColor=ink.copy(alpha=.28f))) { Text("上一章") }
            TextButton({ jump=true; pause() }) { Text("本章 ${(progress*100).roundToInt()}%",color=accent) }
            TextButton({ novel.step(1) },enabled=novel.available(1),
                colors=ButtonDefaults.textButtonColors(contentColor=accent,disabledContentColor=ink.copy(alpha=.28f))) { Text("下一章") }
        }
        Row(Modifier.widthIn(max=700.dp).fillMaxWidth().padding(bottom=6.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
            NovelTool(R.drawable.ic_menu,"目录",ink) { novel.showContents=true }
            NovelTool(R.drawable.ic_type,"排版",ink) { styleSheet=true }
            NovelTool(if (auto) R.drawable.ic_pause else R.drawable.ic_chevron_down,if (auto) "暂停" else "自动",if (auto) accent else ink) {
                voice.pause()
                if (!state.canScrollForward) browser.notifyUser("已读到本章末尾") else auto=!auto
            }
            NovelTool(if (voice.active) R.drawable.ic_pause else R.drawable.ic_listen,if (voice.active) "暂停听书" else "听书",if (voice.active) accent else ink) {
                auto=false
                if (voice.active) voice.pause() else voice.start((state.firstVisibleItemIndex-1).coerceAtLeast(0))
            }
            NovelTool(R.drawable.ic_fullscreen,"沉浸",ink) { novel.showControls=false }
        }
    }
    if (jump) {
        var percent by remember { mutableFloatStateOf(progress) }
        AlertDialog(onDismissRequest={jump=false},title={Text("本章进度  ${(100*percent).roundToInt()}%")},
            text={Slider(percent,{percent=it})},confirmButton={TextButton({
                jump=false
                scope.launch { state.scrollToItem(((count+1)*percent).roundToInt()) }
            }) { Text("跳转") }},dismissButton={TextButton({jump=false}) { Text("取消") }})
    }
    if (styleSheet) ReadingOptions(browser,voice) { styleSheet=false }
}

@Composable
private fun NovelTool(icon: Int, title: String, ink: Color, action: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick=action)
        .widthIn(min=54.dp).padding(horizontal=4.dp,vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Glyph(icon,size=20.dp,tint=ink)
        Text(title,color=ink,fontSize=12.sp,modifier=Modifier.padding(top=4.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadingOptions(browser: Browser, voice: ReaderVoice, close: () -> Unit) {
    val shelf = browser.reader.shelf
    val mode = browser.novel.shelf
    ModalBottomSheet(onDismissRequest=close,containerColor=colors.background,
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=19.dp).padding(bottom=16.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text("阅读设置",fontSize=20.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
                Action(R.drawable.ic_x,"关闭阅读设置",onClick=close)
            }
            FilterRibbon(listOf(0,1,2,3),shelf.theme,{listOf("跟随","纸白","暖纸","暗夜")[it]}) {shelf.style(theme=it)}
            Group {
                Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),horizontalArrangement=Arrangement.SpaceBetween,
                    verticalAlignment=Alignment.CenterVertically) {
                    Action(R.drawable.ic_minus,"缩小字号",enabled=shelf.size>14) { shelf.style(size=shelf.size-1) }
                    Text("${shelf.size} sp")
                    Action(R.drawable.ic_plus,"放大字号",enabled=shelf.size<34) { shelf.style(size=shelf.size+1) }
                    TextButton({shelf.style(serif=!shelf.serif)}) {Text(if (shelf.serif) "衬线" else "无衬线")}
                    TextButton({shelf.style(spacing=(shelf.spacing+1)%3)}) {Text("行距 ${shelf.spacing+1}")}
                }
                Setting(R.drawable.ic_type,"段首缩进",trailing={Switch(mode.indent,null)}) { mode.options(indent=!mode.indent) }
                Setting(R.drawable.ic_move,"点按翻页","两侧翻页，中间显示或收起工具栏",trailing={Switch(mode.tapPages,null)}) {
                    mode.options(tap=!mode.tapPages)
                }
                Setting(R.drawable.ic_phone,"音量键翻页","仅在阅读正文时生效",trailing={Switch(mode.volume,null)}) { mode.options(volume=!mode.volume) }
            }
            Text("自动滚动速度",fontWeight=FontWeight.Medium)
            FilterRibbon((0..4).toList(),mode.speed,{ listOf("慢","舒缓","中","快","更快")[it] }) {mode.options(speed=it)}
            Text("离线听书语速",fontWeight=FontWeight.Medium)
            FilterRibbon(listOf(.75f,1f,1.25f,1.5f,2f),voice.speed,{ "$it ×" }) {voice.rate(it)}
        }
    }
}
