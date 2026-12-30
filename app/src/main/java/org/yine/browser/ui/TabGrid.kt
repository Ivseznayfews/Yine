package org.yine.browser.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yine.browser.R
import org.yine.browser.data.Address
import org.yine.browser.engine.*

@Composable
fun ColumnScope.TabGrid(browser: Browser, shown: List<Tab>, selected: Set<Tab>?,
                        toggle: (Tab)->Unit, close: (Tab)->Unit) {
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex=shown.indexOf(browser.tab).coerceAtLeast(0))
    // The selection toolbar is taller than the new-tab row. Keep the title of a
    // visible active card above the toolbar without jumping back from a scrolled-away tab.
    LaunchedEffect(grid,selected!=null,browser.tab) {
        withFrameNanos { }
        val layout=grid.layoutInfo
        val item=layout.visibleItemsInfo.firstOrNull { it.key==browser.tab.cardId } ?: return@LaunchedEffect
        val overflow=item.offset.y+item.size.height-layout.viewportEndOffset+layout.afterContentPadding
        if (overflow>0 && item.offset.y>=0) grid.scrollBy(overflow.toFloat())
    }
    LazyVerticalGrid(columns=GridCells.Adaptive(144.dp),state=grid,
        modifier=Modifier.fillMaxWidth().weight(1f,fill=false),contentPadding=PaddingValues(vertical=3.dp),
        horizontalArrangement=Arrangement.spacedBy(11.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        items(shown,key={it.cardId}) { tab -> TabCard(browser,tab,selected,toggle,close) }
    }
}

@Composable
private fun TabCard(browser: Browser, tab: Tab, selected: Set<Tab>?, toggle: (Tab)->Unit, close: (Tab)->Unit) {
    val active = tab===browser.tab
    val checked = selected?.contains(tab) ?: false
    val highlight = if (selected==null) active else checked
    val accent=toolTints()[Math.floorMod(tab.group.hashCode(),4)]
    val title=if (tab.home) (if (tab.privateMode) "无痕标签" else "伊涅首页") else tab.page.title
    val domain=if (tab.home) "新标签" else Address.originLabel(tab.url)
    val shape=RoundedCornerShape(19.dp)
    val preview=tab.preview?.takeIf { browser.library.tabPreviews && !tab.privateMode && !tab.home && tab.error==null }
    fun menu() { browser.tabTarget=tab; browser.panel=Panel.TAB_ACTIONS }
    val interaction = if (selected==null) Modifier.combinedClickable(
        onClick={browser.select(tab)},onLongClick=::menu,onLongClickLabel="整理标签")
        else Modifier.tabChoice(checked) { toggle(tab) }
    Column(Modifier.fillMaxWidth().clip(shape).background(if (highlight) colors.primaryContainer else colors.surface)
        .border(if (highlight) 2.dp else 1.dp,if (highlight) colors.primary else colors.outlineVariant,shape)
        .then(interaction)
        .padding(4.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.14f).clip(RoundedCornerShape(15.dp))
            .background(colors.surfaceVariant),contentAlignment=Alignment.Center) {
            when {
                tab.privateMode -> Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    RoundGlyph(R.drawable.ic_hat_glasses,size=38.dp)
                    Text("无痕 · 不生成预览",fontSize=11.sp,color=colors.onSurfaceVariant)
                }
                tab.home -> {
                    Image(painterResource(if (LocalNight.current) R.drawable.night else R.drawable.dawn),
                        null,Modifier.matchParentSize(),contentScale=ContentScale.Crop)
                    Brand(38.dp)
                }
                preview!=null -> Image(remember(preview){preview.asImageBitmap()},"网页缩略图 · $title",
                    Modifier.matchParentSize(),contentScale=ContentScale.Crop,alignment=Alignment.TopCenter)
                else -> Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(7.dp)) {
                    SiteIcon(tab.page,38.dp)
                    Text(when {
                        tab.error!=null -> "加载失败"
                        tab.loading -> "正在加载"
                        !tab.hasEngine -> "等待打开"
                        !browser.library.tabPreviews -> "预览已关闭"
                        else -> "暂无预览"
                    },color=colors.onSurfaceVariant,fontSize=11.sp)
                }
            }
            Box(Modifier.height(42.dp).fillMaxWidth().align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color(0x33111F36),Color.Transparent))))
            if (active) Row(Modifier.align(Alignment.TopStart).padding(7.dp).background(colors.primary,CircleShape)
                .padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                Glyph(R.drawable.ic_check,size=12.dp,tint=colors.onPrimary)
                Text("当前",fontSize=11.sp,fontWeight=FontWeight.SemiBold,color=colors.onPrimary,
                    modifier=Modifier.padding(start=2.dp))
            }
            if (selected!=null) {
                ChoiceMark(checked,Modifier.align(Alignment.TopEnd).padding(8.dp))
            } else if (!tab.pinned) Box(Modifier.align(Alignment.TopEnd).size(42.dp).clip(CircleShape)
                .clickable(onClickLabel="关闭标签") {close(tab)},contentAlignment=Alignment.Center) {
                Box(Modifier.size(27.dp).background(Color(0xD01A2940),CircleShape),contentAlignment=Alignment.Center) {
                    Glyph(R.drawable.ic_x,"关闭标签",size=15.dp,tint=Color.White)
                }
            } else Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(27.dp)
                .background(Color(0xD01A2940),CircleShape),contentAlignment=Alignment.Center) {
                Glyph(R.drawable.ic_pin,"已固定",size=15.dp,tint=Color.White)
            }
            if (tab.group.isNotBlank()) Row(Modifier.align(Alignment.BottomStart).padding(7.dp)
                .background(colors.surface.copy(alpha=.95f),CircleShape).padding(horizontal=8.dp,vertical=4.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Spacer(Modifier.size(6.dp).background(accent,CircleShape))
                Text(tab.group,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=colors.onSurface,
                    modifier=Modifier.padding(start=5.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start=8.dp,top=4.dp,bottom=2.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(title,fontSize=14.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis,color=colors.onSurface)
                Text(domain,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=colors.onSurfaceVariant)
            }
            if (selected!=null) Box(Modifier.size(29.dp,43.dp),contentAlignment=Alignment.Center) {
                if (tab.pinned) Glyph(R.drawable.ic_pin,"已固定",16.dp,colors.primary)
            } else Box(Modifier.size(37.dp,43.dp).clip(CircleShape).clickable(onClick=::menu),contentAlignment=Alignment.Center) {
                Glyph(R.drawable.ic_menu_dots,"整理标签",18.dp,colors.onSurfaceVariant)
            }
        }
    }
}
