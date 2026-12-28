package org.yine.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.yine.browser.R
import org.yine.browser.data.*
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel

/** The engine stays attached for its navigation history. No HTML is drawn in this surface. */
@Composable
fun NativeResults(browser: Browser, page: SearchPage) {
    val tab = browser.tab
    val search = tab.search
    val batch = search.batch
    val filtering = browser.panel == Panel.FIND
    var filter by remember(tab, page, filtering) { mutableStateOf("") }
    val term = filter.trim()
    val all = batch?.cards.orEmpty()
    val showAnswer = batch?.answer?.let { term.isEmpty() || it.text.contains(term,true) } == true
    val showMap = batch?.map?.let { term.isEmpty() || it.title.contains(term,true) } == true
    val extras = listOfNotNull(batch?.answer,batch?.map).size
    val rows = remember(all, term) {
        if (term.isEmpty()) all else all.filter {
            it.link.title.contains(term, true) || it.snippet.contains(term, true) ||
                it.publisher.contains(term,true) || Address.originLabel(it.link.url).contains(term, true)
        }
    }
    val generation = search.generation
    val localStart = batch?.localStart ?: 0
    var turning by remember(tab, generation, localStart) { mutableStateOf(false) }
    LaunchedEffect(turning) {
        if (turning) {
            delay(9000L)
            turning = false
            browser.notifyUser("暂时没有加载到更多结果")
        }
    }
    fun turn(forward: Boolean) {
        val change = search.turnPage ?: return
        turning = true
        runCatching { change(forward) }.onFailure { turning = false; browser.notifyUser("请刷新搜索结果后重试") }
    }
    val mapPreview = remember(tab, generation, batch?.map?.image) { MapPreview() }
    val canFill = browser.foreground && all.size in 3..19 && batch?.next != null && !filtering && browser.panel == null
    LaunchedEffect(tab, generation, canFill) {
        if (canFill) browser.fillSearch(tab,page,generation)
    }
    var delayed by remember(tab, generation) { mutableStateOf(false) }
    LaunchedEffect(tab, generation, tab.loading) {
        delay(if (tab.loading) 10_000 else 2_600)
        delayed = true
    }
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (filtering) FilterBar(filter, { filter = it.take(140) },
                rows.size + listOf(showAnswer,showMap).count { it }, all.size + extras) { browser.panel = null }
            else ResultsHeader(browser, page)
            when {
                rows.isNotEmpty() || showMap || showAnswer -> key(tab, page, localStart, term.isNotEmpty()) {
                    val positionKey = if (localStart > 0) page.copy(offset = localStart) else page
                    val saved = remember { if (term.isEmpty()) search.savedPosition(positionKey) else 0 to 0 }
                    val state = remember { LazyListState() }
                    // A saved row can belong to the second or third provider page.
                    // Restore it once it exists, unless the user already started scrolling.
                    var pending by remember { mutableStateOf(saved.first != 0 || saved.second != 0) }
                    if (pending) LaunchedEffect(rows.size, extras, state.isScrollInProgress) {
                        if (state.isScrollInProgress || state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0) {
                            pending = false
                        } else if (saved.first < rows.size + extras) {
                            state.scrollToItem(saved.first, saved.second)
                            pending = false
                        }
                    }
                    LaunchedEffect(term) { if (term.isNotEmpty()) state.scrollToItem(0) }
                    DisposableEffect(state) {
                        onDispose {
                            if (term.isEmpty() && !pending) search.rememberPosition(positionKey, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
                        }
                    }
                    LazyColumn(state = state, modifier = Modifier.widthIn(max = 700.dp).fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (showAnswer) item("bing-ai") { AnswerCard(browser, batch.answer) }
                        if (showMap) item("bing-map") { MapCard(browser, batch.map, mapPreview) }
                        items(rows, key = { it.link.url }) { item -> ResultCard(browser, item, term.ifEmpty { page.query }) }
                        if ((search.filling || turning) && !filtering) item("more") {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(if (turning) "正在翻页" else "正在补充本页结果", fontSize = 13.sp, color = colors.onSurfaceVariant)
                            }
                        }
                        if (!filtering) item {
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (localStart > 0) OutlinedButton({ turn(false) }, Modifier.weight(1f),
                                    enabled = !turning && search.turnPage != null) { Text("上一页") }
                                else if (page.offset > 0) OutlinedButton({
                                    browser.navigate(page.pageUrl(batch?.previous ?: 0))
                                }, Modifier.weight(1f)) { Text("上一页") }
                                if (batch?.moreRows == true) FilledTonalButton({ turn(true) }, Modifier.weight(1f),
                                    enabled = !turning && search.turnPage != null) { Text("下一页") }
                                else batch?.next?.let { offset ->
                                    FilledTonalButton({ browser.navigate(page.pageUrl(offset)) }, Modifier.weight(1f)) {
                                        Text("下一页")
                                        Spacer(Modifier.width(6.dp))
                                        Glyph(R.drawable.ic_chevron_right, size = 16.dp, tint = colors.onSecondaryContainer)
                                    }
                                }
                            }
                        }
                    }
                }
                filtering && (all.isNotEmpty() || extras > 0) -> {
                    Text("本页没有匹配的结果", color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 32.dp))
                    TextButton({ filter = "" }) { Text("清空筛选") }
                }
                !tab.scripts || batch?.verification == true || batch?.empty == true || delayed -> {
                    val (title, description) = when {
                        !tab.scripts -> "此标签已关闭脚本" to "启用 JavaScript 后可以整理搜索结果。"
                        batch?.verification == true -> "搜索引擎要求验证" to "在原网页完成验证后，可点地址栏的「原生」返回。"
                        batch?.empty == true -> "没有找到相关结果" to "可以修改关键词，或试试另一个搜索引擎。"
                        else -> "暂时无法整理结果" to "网页可能仍在加载，或需要在原网页中完成验证。"
                    }
                    Column(Modifier.widthIn(max = 480.dp).verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        EmptyState(R.drawable.ic_search_x, title, description)
                        FilledTonalButton({
                            when {
                                !tab.scripts -> browser.toggleScripts()
                                batch?.verification == true -> search.displayWeb(true)
                                batch?.empty == true -> browser.search(page.query, page.engine)
                                else -> browser.reload()
                            }
                        }) { Text(when {
                            !tab.scripts -> "启用脚本并重试"
                            batch?.verification == true -> "前往验证"
                            batch?.empty == true -> "修改关键词"
                            else -> "重新加载"
                        }) }
                        if (batch?.verification != true) TextButton({ search.displayWeb(true) }) { Text("查看原网页") }
                    }
                }
                else -> Column(Modifier.widthIn(max = 700.dp).fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                    repeat(3) {
                        Group {
                            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                                listOf(.35f, .78f, 1f, .6f).forEachIndexed { i, percent ->
                                    Spacer(Modifier.fillMaxWidth(percent).height(if (i == 1) 18.dp else 11.dp)
                                        .background(colors.surfaceVariant, CircleShape))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterBar(text: String, change: (String) -> Unit, count: Int, total: Int, close: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(Modifier.widthIn(max = 700.dp).fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
        .clip(CircleShape).background(colors.surface).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(R.drawable.ic_search, size = 19.dp, tint = colors.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        BasicTextField(text, change, Modifier.weight(1f).focusRequester(focus)
            .semantics { contentDescription = "筛选本页结果" },
            textStyle = TextStyle(fontSize = 16.sp, color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary), singleLine = true,
            decorationBox = { inner ->
                if (text.isEmpty()) Text("筛选本页结果", color = colors.onSurfaceVariant, maxLines = 1)
                inner()
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }))
        Text("$count/$total", color = colors.onSurfaceVariant, fontSize = 13.sp)
        Action(R.drawable.ic_x, "关闭筛选", onClick = close)
    }
}

@Composable
private fun ResultsHeader(browser: Browser, page: SearchPage) {
    val tab = browser.tab
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(
        colors.primaryContainer.copy(alpha = .7f), colors.background))),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 700.dp).fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clip(CircleShape).background(colors.surface)
                    .clickable { browser.search(page.query, page.engine) }
                    .semantics { contentDescription = "修改搜索词" }
                    .heightIn(min = 49.dp).padding(horizontal = 15.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    if (tab.privateMode) Glyph(R.drawable.ic_hat_glasses, size = 23.dp, tint = colors.primary) else Brand(24.dp)
                    Text(page.query, color = colors.onSurface, fontWeight = FontWeight.Medium, fontSize = 17.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Glyph(R.drawable.ic_search, size = 19.dp, tint = colors.onSurfaceVariant)
                }
                TextButton({ tab.search.displayWeb(true) }, contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text("原网页", fontSize = 14.sp)
                    Spacer(Modifier.width(4.dp))
                    Glyph(R.drawable.ic_external_link, size = 15.dp, tint = colors.primary)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp, end = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                val scroll = rememberScrollState()
                LaunchedEffect(page.engine, scroll.maxValue) {
                    if (scroll.maxValue < Int.MAX_VALUE) scroll.scrollTo(if (page.engine.ordinal >= 2) scroll.maxValue else 0)
                }
                Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
                for (provider in SearchEngine.entries) {
                    val active = page.engine == provider
                    Column(Modifier.clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = !active) { browser.navigate(provider.search(page.query)) }
                        .widthIn(min = 51.dp).padding(horizontal = 9.dp, vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(provider.label, fontSize = 15.sp, maxLines = 1, color = if (active) colors.primary else colors.onSurfaceVariant,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                        Spacer(Modifier.height(6.dp))
                        Spacer(Modifier.width(21.dp).height(3.dp)
                            .background(if (active) colors.primary else androidx.compose.ui.graphics.Color.Transparent, CircleShape))
                    }
                }
                }
                Spacer(Modifier.width(6.dp))
                Glyph(R.drawable.ic_feather, label = "原生搜索", size = 15.dp, tint = colors.tertiary)
                Spacer(Modifier.width(5.dp))
                val count = tab.search.batch?.cards?.size ?: 0
                Text(if (count == 0) "原生" else "$count 条", fontWeight = FontWeight.Medium, fontSize = 12.sp, color = colors.tertiary)
            }
        }
    }
}

@Composable
private fun ResultCard(browser: Browser, row: SearchCard, query: String) {
    val host = Address.originLabel(row.link.url).removePrefix("www.")
    val label = if (row.publisher.isBlank()) host else "${row.publisher} · 经 Google 跳转"
    val scale = (browser.library.font / 100f).coerceIn(.85f, 1.45f)
    val accent = colors.primary
    val title = remember(row.link.title, query, accent) {
        buildAnnotatedString {
            append(row.link.title)
            val pos = row.link.title.indexOf(query, ignoreCase = true)
            if (pos >= 0 && query.length <= 30) addStyle(SpanStyle(color = accent), pos, pos + query.length)
        }
    }
    fun options() {
        browser.contextLink = row.link
        browser.panel = Panel.LINK
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surface)
        .combinedClickable(onClick = { browser.navigate(row.link.url) }, onLongClick = ::options,
            onLongClickLabel = "链接操作").padding(start = 17.dp,end = 17.dp,top = 10.dp,bottom = 17.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SiteIcon(Link(row.publisher.ifBlank { host }, row.link.url), 25.dp)
            Spacer(Modifier.width(9.dp))
            Text(label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
            Box(Modifier.size(42.dp).clip(CircleShape).clickable { options() }
                .semantics { contentDescription = "更多链接操作" },contentAlignment = Alignment.Center) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(3) { Spacer(Modifier.size(3.dp).background(colors.outline,CircleShape)) }
                }
            }
        }
        Text(title, fontWeight = FontWeight.SemiBold, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
            fontSize = (18 * scale).sp, lineHeight = (26 * scale).sp, modifier = Modifier.padding(top = 5.dp))
        if (row.snippet.isNotEmpty()) Text(row.snippet, maxLines = 3, overflow = TextOverflow.Ellipsis,
            color = colors.onSurfaceVariant, fontSize = (14 * scale).sp, lineHeight = (22 * scale).sp,
            modifier = Modifier.padding(top = 7.dp))
    }
}
