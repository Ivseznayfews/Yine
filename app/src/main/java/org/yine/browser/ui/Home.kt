package org.yine.browser.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.yine.browser.R
import org.yine.browser.data.Address
import org.yine.browser.data.Link
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.absoluteValue

@Composable
fun Home(browser: Browser, scan: () -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth().background(colors.background)) {
        val compact = maxHeight < 735.dp
        val landscape = maxWidth > maxHeight && maxWidth >= 540.dp
        if (landscape) {
            val height = (maxHeight - 46.dp).coerceIn(225.dp, 500.dp)
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Hero(browser, scan, height)
                }
                Shortcuts(browser, true, Modifier.weight(1f).statusBarsPadding().verticalScroll(rememberScrollState()))
            }
        } else {
            val empty = browser.library.pins.isEmpty() && !browser.tab.privateMode
            val reserved = if (empty) 257.dp else if (compact) 335.dp else 399.dp
            val widthLimit = if (empty) maxWidth * 1.18f else maxWidth
            val height = minOf(widthLimit, maxHeight - reserved).coerceIn(282.dp, 540.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Hero(browser, scan, height)
                Shortcuts(browser, compact, Modifier)
            }
        }
    }
}

@Composable
private fun Hero(browser: Browser, scan: () -> Unit, heroHeight: Dp) {
    val night = LocalNight.current
    val privateMode = browser.tab.privateMode
    val sky = if (night) Color(0xFF03092D) else Color(0xFFB7D7F8)
    val ink = if (night) Color(0xFFF4F6FF) else Color(0xFF162C51)
    Box(Modifier.fillMaxWidth().height(heroHeight + 34.dp)) {
        Box(Modifier.fillMaxWidth().height(heroHeight).background(sky)) {
            Image(painterResource(if (night) R.drawable.night else R.drawable.dawn), null,
                Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = androidx.compose.ui.BiasAlignment(0f, .27f))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0.78f to Color.Transparent, 0.90f to colors.background.copy(alpha = .22f), 1f to colors.background)))
            Row(Modifier.align(Alignment.TopCenter).statusBarsPadding().widthIn(max = 640.dp)
                .fillMaxWidth().padding(start = 21.dp, end = 10.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Brand(28.dp)
                Text("伊涅", color = ink, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp, modifier = Modifier.padding(start = 8.dp).weight(1f))
                if (privateMode) {
                    Row(Modifier.clip(CircleShape).background(colors.primaryContainer.copy(alpha = .86f))
                        .clickable { browser.newTab(false) }.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Glyph(R.drawable.ic_hat_glasses, size = 17.dp, tint = colors.primary)
                        Text("无痕", color = colors.primary, fontSize = 12.sp)
                    }
                } else {
                    browser.updates.notice?.let { message ->
                        Text(message, color=colors.primary, fontWeight=FontWeight.Bold, fontSize=12.sp,
                            modifier=Modifier.clip(CircleShape).background(colors.surface.copy(alpha=.92f))
                                .clickable { browser.panel=Panel.UPDATES }.padding(horizontal=11.dp,vertical=8.dp))
                    }
                    Action(R.drawable.ic_hat_glasses, "新建无痕标签", ink) { browser.newTab(true) }
                }
                Action(R.drawable.ic_settings_2, "首页设置", ink) { browser.panel = Panel.SETTINGS }
            }
            Clock(Modifier.align(Alignment.TopCenter).padding(top = (heroHeight * .235f).coerceAtLeast(73.dp)), ink, heroHeight < 365.dp)
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(horizontal = 21.dp).widthIn(max = 560.dp)
            .fillMaxWidth().height(60.dp)
            .shadow(14.dp, CircleShape, ambientColor = Color(0xFF7B9EE3), spotColor = Color(0xFF365EAA))
            .clip(CircleShape).background(colors.surface)
            .border(1.dp, Color.White.copy(alpha = if (night) .12f else .70f), CircleShape),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.fillMaxHeight().weight(1f).clickable { browser.search("") }.padding(start = 20.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Glyph(R.drawable.ic_search, tint = colors.primary, size = 23.dp)
                Text(if (privateMode) "无痕搜索或输入网址" else "搜索或输入网址",
                    color = colors.onSurfaceVariant, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            VerticalDivider(Modifier.height(19.dp), color = colors.outlineVariant)
            Action(R.drawable.ic_scan_line, "扫一扫", colors.onSurfaceVariant, onClick = scan)
            Spacer(Modifier.width(7.dp))
        }
    }
}

@Composable
private fun Shortcuts(browser: Browser, compact: Boolean, modifier: Modifier) {
    val library = browser.library
    val privateMode = browser.tab.privateMode
    val iconSize = if (compact) 43.dp else 51.dp
    Column(modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 19.dp)) {
        if (privateMode) {
            Spacer(Modifier.height(32.dp))
            Group {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Glyph(R.drawable.ic_hat_glasses, tint = colors.primary)
                        Text("无痕浏览", fontWeight = FontWeight.Bold, color = colors.onSurface, fontSize = 18.sp)
                    }
                    Text("伊涅不会保存本次浏览历史，也不会在重启时恢复无痕标签。你主动保存的书签和文件会保留。", color = colors.onSurfaceVariant,
                        fontSize = 14.sp, lineHeight = 23.sp)
                    Text("网站和网络服务商仍可能看到你的访问。", color = colors.onSurfaceVariant, fontSize = 13.sp)
                    FilledTonalButton({ browser.close(browser.tab) }, Modifier.fillMaxWidth()) { Text("关闭无痕标签") }
                }
            }
        } else {
            if (library.pins.isNotEmpty()) {
                Spacer(Modifier.height(if (compact) 5.dp else 12.dp))
                Row(Modifier.fillMaxWidth().padding(start = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("快捷访问", color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f))
                    Action(R.drawable.ic_sliders_horizontal, "管理快捷访问", colors.onSurfaceVariant, size = 18.dp) {
                        browser.panel = Panel.APPEARANCE
                    }
                    if (library.pins.size < org.yine.browser.data.LibraryFormat.MAX_PINS) {
                        Action(R.drawable.ic_plus, "添加快捷访问", colors.primary, size = 21.dp) {
                            browser.editing = null
                            browser.panel = Panel.EDIT_PIN
                        }
                    }
                }
                library.pins.chunked(4).forEach { items ->
                    Row(Modifier.fillMaxWidth()) {
                        items.forEach { entry ->
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                                .combinedClickable(onClick = { browser.navigate(entry.url) },
                                    onLongClick = { browser.editing = entry; browser.panel = Panel.EDIT_PIN },
                                    onLongClickLabel = "编辑快捷访问")
                                .padding(vertical = if (compact) 5.dp else 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp)) {
                                SiteIcon(entry, iconSize)
                                Text(entry.title, color = colors.onSurface, fontSize = 13.sp, lineHeight = 18.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (items.size < 4) Spacer(Modifier.weight((4 - items.size).toFloat()))
                    }
                }
            }
            val empty = library.pins.isEmpty()
            Spacer(Modifier.height(if (empty) (if (compact) 24.dp else 36.dp) else if (compact) 9.dp else 16.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                .background(if (empty) Color.Transparent else colors.surface)
                .padding(vertical = if (compact) 0.dp else 5.dp), verticalAlignment = Alignment.CenterVertically) {
                HomeTool(R.drawable.ic_bookmark, "书签", 0, empty) { browser.panel = Panel.BOOKMARKS }
                HomeTool(R.drawable.ic_history, "历史", 1, empty) { browser.panel = Panel.HISTORY }
                HomeTool(R.drawable.ic_download, "下载", 2, empty) { browser.panel = Panel.DOWNLOADS }
                HomeTool(R.drawable.ic_layout_grid, "工具箱", 3, empty) { browser.panel = Panel.TOOLS }
            }
            if (empty) {
                Spacer(Modifier.height(if (compact) 12.dp else 25.dp))
                Row(Modifier.align(Alignment.CenterHorizontally).clip(CircleShape).background(colors.surface)
                    .border(1.dp, colors.outlineVariant, CircleShape)
                    .clickable { browser.editing = null; browser.panel = Panel.EDIT_PIN }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Glyph(R.drawable.ic_plus, size = 17.dp, tint = colors.primary)
                    Text("添加快捷访问", fontWeight = FontWeight.Medium, color = colors.onSurfaceVariant, fontSize = 14.sp)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun Clock(modifier: Modifier, ink: Color, compact: Boolean) {
    var time by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            time = LocalDateTime.now()
            delay(60000 - System.currentTimeMillis() % 60000)
        }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(time.format(DateTimeFormatter.ofPattern("HH:mm")), style = TextStyle(
            color = ink, fontSize = if (compact) 48.sp else 58.sp, letterSpacing = (-1.8).sp,
            fontWeight = FontWeight.Light, fontFeatureSettings = "tnum"))
        Text(time.format(DateTimeFormatter.ofPattern("M月d日   EEEE", Locale.SIMPLIFIED_CHINESE)),
            fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ink.copy(alpha = .83f), letterSpacing = .6.sp)
    }
}

@Composable
private fun RowScope.HomeTool(icon: Int, title: String, index: Int, featured: Boolean, action: () -> Unit) {
    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(onClick = action)
        .padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (featured) {
            val tint = toolTints()[index]
            RoundGlyph(icon, tint, tint.copy(alpha = if (LocalNight.current) .16f else .11f), size = 52.dp)
        } else Glyph(icon, size = 21.dp, tint = colors.primary)
        Text(title, color = colors.onSurface, fontSize = if (featured) 14.sp else 12.sp, lineHeight = 16.sp)
    }
}

private val accents = listOf(0xFF317A98, 0xFF5261C9, 0xFFB54177, 0xFF338665, 0xFFBC632D)

@Composable
fun SiteIcon(link: Link, size: Dp = 40.dp) {
    val host = Address.originLabel(link.url).removePrefix("www.")
    val bg = Color(accents[(host.hashCode() % accents.size).absoluteValue])
    Box(Modifier.size(size).background(Brush.linearGradient(listOf(bg,
        androidx.compose.ui.graphics.lerp(bg, Color.Black, .10f))), RoundedCornerShape(size * .335f)),
        contentAlignment = Alignment.Center) {
        Text(link.title.take(1).uppercase(), color = Color.White, fontSize = (size.value * .48f).sp,
            fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
