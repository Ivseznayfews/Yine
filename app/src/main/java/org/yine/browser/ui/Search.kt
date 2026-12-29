package org.yine.browser.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yine.browser.R
import org.yine.browser.data.Address
import org.yine.browser.data.SearchEngine
import org.yine.browser.engine.Browser

@Composable
fun SearchScreen(browser: Browser, actions: Actions) {
    val focus = remember { FocusRequester() }
    val library = browser.library
    var field by remember { mutableStateOf(TextFieldValue(browser.draft, TextRange(0, browser.draft.length))) }
    val text = field.text
    val privateMode = browser.tab.privateMode
    LaunchedEffect(Unit) { focus.requestFocus() }
    val matches = remember(text, library.history, library.bookmarks, privateMode,library.localSuggestions) {
        if (privateMode || !library.localSuggestions) emptyList() else (library.bookmarks + library.history).asSequence()
            .distinctBy { it.url }
            .filter { it.title.contains(text.trim(), true) || it.url.contains(text.trim(), true) }.take(6).toList()
    }
    fun choose(value: String) {
        field = TextFieldValue(value, TextRange(value.length))
        browser.draft = value
        focus.requestFocus()
    }
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
            .padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().height(57.dp), verticalAlignment = Alignment.CenterVertically) {
                Brand(26.dp)
                Text(if (privateMode) "无痕搜索" else "伊涅搜索", fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp, modifier = Modifier.padding(start = 9.dp).weight(1f))
                TextButton({ browser.panel = null }) { Text("取消") }
            }
            Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                if (text.isNotBlank()) {
                    val url = Address.web(text)
                    Group {
                        Setting(if (url == null) R.drawable.ic_search else R.drawable.ic_globe,
                            if (url != null) "前往网站" else "用${browser.draftEngine.label}搜索",
                            text.take(90), trailing = { Glyph(R.drawable.ic_corner_down_left, tint = colors.primary) }) {
                            browser.submit(text)
                        }
                    }
                }
                val tabs = if (text.isBlank() || !library.localSuggestions) emptyList() else browser.tabs.filter {
                    it !== browser.tab && !it.home && it.privateMode == privateMode &&
                        (it.url.contains(text.trim(),true) || it.title.contains(text.trim(),true))
                }.take(3)
                if (tabs.isNotEmpty()) {
                    SectionTitle("已打开的标签")
                    Group { tabs.forEach { item ->
                        Setting(R.drawable.ic_square_stack,item.page.title,"切换到 " + Address.originLabel(item.url)) {
                            browser.select(item)
                        }
                    } }
                }
                if (matches.isNotEmpty()) {
                    SectionTitle(if (text.isBlank()) "书签与最近访问" else "本地匹配")
                    Group {
                        matches.forEach { link ->
                            Row(Modifier.fillMaxWidth().clickable { browser.navigate(link.url) }.padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                                SiteIcon(link, 34.dp)
                                Column(Modifier.weight(1f)) {
                                    Line(link.title)
                                    Line(Address.originLabel(link.url), secondary = true)
                                }
                                Action(R.drawable.ic_arrow_up_right, "填入网址", colors.onSurfaceVariant, size = 18.dp) { choose(link.url) }
                            }
                        }
                    }
                } else if (text.isEmpty()) {
                    EmptyState(if (privateMode) R.drawable.ic_hat_glasses else R.drawable.ic_compass,
                        if (privateMode) "无痕浏览" else "想去哪里？", "输入网址，或选择下方的搜索引擎")
                }
            }
            Row(Modifier.widthIn(max = 620.dp).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                SearchEngine.entries.forEach { engine ->
                    val selected = engine == browser.draftEngine
                    Text(engine.label, modifier = Modifier.clip(CircleShape)
                        .background(if (selected) colors.primaryContainer else colors.surface)
                        .clickable { browser.draftEngine = engine; if (!privateMode) library.choose(engine) }.padding(horizontal = 14.dp, vertical = 10.dp),
                        fontWeight = FontWeight.Medium, fontSize = 13.sp,
                        color = if (selected) colors.primary else colors.onSurfaceVariant)
                }
            }
            Row(Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(27.dp))
                .background(colors.surface).border(1.dp, colors.primary.copy(alpha = .4f), RoundedCornerShape(27.dp))
                .padding(start = 16.dp, end = 6.dp).height(54.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Glyph(R.drawable.ic_search, size = 20.dp, tint = colors.primary)
                BasicTextField(field, {
                    if (it.text.length <= 8192) { field = it; browser.draft = it.text }
                }, Modifier.weight(1f).padding(horizontal = 10.dp).focusRequester(focus)
                    .semantics { contentDescription = "地址或搜索词" },
                    singleLine = true, textStyle = TextStyle(color = colors.onSurface, fontSize = 16.sp),
                    cursorBrush = SolidColor(colors.primary), keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onGo = { browser.submit(text) }),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (text.isEmpty()) Text("搜索或输入网址", color = colors.onSurfaceVariant, maxLines = 1)
                            inner()
                        }
                    })
                if (text.isNotEmpty()) Action(R.drawable.ic_x, "清空输入", colors.onSurfaceVariant, size = 18.dp) { choose("") }
                else Action(R.drawable.ic_scan_qr_code, "扫一扫", colors.onSurfaceVariant, onClick = actions.scan)
                Box(Modifier.size(41.dp).clip(CircleShape).background(colors.primary)
                    .clickable { browser.submit(text) }, contentAlignment = Alignment.Center) {
                    Glyph(R.drawable.ic_arrow_right, "前往", tint = colors.onPrimary)
                }
            }
        }
    }
}
