package org.yine.browser.ui

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.yine.browser.R
import org.yine.browser.data.AiAnswer
import org.yine.browser.data.MapResult
import org.yine.browser.engine.Browser
import org.yine.browser.engine.ImageTarget
import org.yine.browser.engine.Images

@Composable
fun AnswerCard(browser: Browser, answer: AiAnswer) {
    var expanded by remember { mutableStateOf(false) }
    var overflow by remember { mutableStateOf(false) }
    val dark = LocalNight.current
    val scale = (browser.library.font/100f).coerceIn(.85f,1.45f)
    val shape = RoundedCornerShape(22.dp)
    val tints = if (dark) listOf(Color(0xff202d4e),colors.surface,Color(0xff192c35))
        else listOf(Color(0xffe5eeff),colors.surface,Color(0xffeffbf9))
    Column(Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(tints))
        .border(1.dp, colors.primary.copy(alpha = .16f), shape).padding(horizontal = 17.dp,vertical = 15.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).background(Brush.linearGradient(listOf(Color(0xff4167ed), Color(0xff177d9a))),
                RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                Glyph(R.drawable.ic_wand_sparkles, size = 17.dp, tint = Color.White)
            }
            Spacer(Modifier.width(9.dp))
            Text("必应 AI 总结",fontWeight = FontWeight.Bold, fontSize = 16.sp, color = colors.onSurface)
            Spacer(Modifier.weight(1f))
            Text("由必应生成",color = colors.onSurfaceVariant, fontSize = 11.sp)
        }
        Spacer(Modifier.height(11.dp))
        SelectionContainer {
            Text(answer.text, fontSize = (15*scale).sp,lineHeight = (24*scale).sp, color = colors.onSurface,
                maxLines = if (expanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow })
        }
        if (answer.sources.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 11.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("来源", fontSize = 12.sp,color = colors.onSurfaceVariant)
                answer.sources.forEach { link ->
                    val style = Modifier.widthIn(max = 144.dp).clip(CircleShape)
                        .background(colors.primary.copy(alpha=.075f))
                    Text(link.title, fontSize = 12.sp, color = if (link.url.isNotEmpty()) colors.primary else colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier =
                            (if (link.url.isBlank()) style else style.clickable { browser.navigate(link.url) })
                                .padding(horizontal = 10.dp, vertical = 6.dp))
                }
            }
        }
        if (overflow || expanded) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().clip(CircleShape).clickable { expanded = !expanded }.heightIn(min = 36.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text(if (expanded) "收起总结" else "展开总结",fontSize=14.sp,color=colors.primary,fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(4.dp))
                Glyph(if (expanded) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down,size=17.dp,tint=colors.primary)
            }
        }
    }
}

/** Held only while the native results screen is present, even when the row scrolls off screen. */
internal class MapPreview {
    var bitmap by mutableStateOf<Bitmap?>(null)
}

@Composable
internal fun MapCard(browser: Browser, map: MapResult, preview: MapPreview) {
    val tab = browser.tab
    val target = remember(map) { ImageTarget.from(map.image,map.title,null,tab.url) } ?: return
    var attempt by remember(map) { mutableIntStateOf(0) }
    var failed by remember(map) { mutableStateOf(false) }
    LaunchedEffect(preview,attempt) {
        if (preview.bitmap != null) return@LaunchedEffect
        failed = false
        preview.bitmap = withContext(Dispatchers.IO) { runCatching { Images.read(target,mapOnly=true).bitmap(1280) }.getOrNull() }
        failed = preview.bitmap == null
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surface)) {
        Box(Modifier.fillMaxWidth().height(186.dp).background(colors.surfaceVariant)
            .combinedClickable(onClick = { if (failed) attempt++ else browser.navigate(map.url) },
                onLongClick = { browser.showImage(target) },onLongClickLabel = "地图图片操作"),
            contentAlignment = Alignment.Center) {
            val picture = preview.bitmap
            if (picture != null) Image(picture.asImageBitmap(), "必应地图预览", Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            else if (failed) Text("地图预览加载失败，点此重试",color = colors.primary,fontSize = 14.sp)
            else CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
            Text("必应地图",fontSize = 11.sp, color = colors.onSurface, modifier = Modifier.align(Alignment.BottomEnd)
                .padding(9.dp).background(colors.surface.copy(alpha=.94f), CircleShape).padding(horizontal = 9.dp,vertical = 4.dp))
        }
        Row(Modifier.fillMaxWidth().clickable { browser.navigate(map.url) }.padding(horizontal = 15.dp,vertical = 14.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Glyph(R.drawable.ic_compass, size=21.dp,tint=colors.tertiary)
            Spacer(Modifier.width(8.dp))
            Text(map.title, fontWeight=FontWeight.SemiBold, maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=15.sp,
                modifier=Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            Text("完整地图",fontSize=13.sp,color=colors.primary)
            Glyph(R.drawable.ic_chevron_right,size=17.dp,tint=colors.primary)
        }
    }
}
