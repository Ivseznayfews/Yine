package org.yine.browser.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.yine.browser.R
import org.yine.browser.engine.*

/** Taps land on a Compose layer. Picking a link or iframe must never follow it. */
@Composable
fun BoxScope.ElementPicker(browser: Browser) {
    val owner=browser.tab
    val url=owner.url
    val scope=rememberCoroutineScope()
    var candidates by remember(owner,url) { mutableStateOf(emptyList<PickedElement>()) }
    var index by remember { mutableIntStateOf(0) }
    var top by remember { mutableStateOf(true) }
    var pending by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val chosen=candidates.getOrNull(index)
    val accent=Color(0xFF66E4C1)
    val panel=Color(0xFF122339)
    fun select(x: Float,y: Float) {
        if (pending) return
        pending=true
        scope.launch {
            candidates=browser.inspector.pick(owner,url,x,y)
            index=0
            top=y>.47f
            message=if (candidates.isEmpty()) "这里无法单独屏蔽，请点选广告的其他位置" else ""
            pending=false
        }
    }
    val latest by rememberUpdatedState<(Float,Float)->Unit> { x,y -> select(x,y) }
    LaunchedEffect(owner,url,browser.foreground) {
        if (!browser.foreground || !browser.inspector.supported(owner)) browser.panel=null
    }
    Box(Modifier.matchParentSize().semantics { contentDescription="点选要屏蔽的网页元素" }
        .pointerInput(owner,url) {
            detectTapGestures { point ->
                if (size.width>0 && size.height>0) latest(point.x/size.width,point.y/size.height)
            }
        }) {
        Canvas(Modifier.matchParentSize()) {
            drawRect(Color(0x16041630))
            if (chosen!=null) {
                val pos=Offset(chosen.left*size.width,chosen.top*size.height)
                val area=Size((chosen.right-chosen.left)*size.width,(chosen.bottom-chosen.top)*size.height)
                val curve=CornerRadius(7.dp.toPx())
                drawRoundRect(Color(0x3343EBBF),pos,area,curve)
                drawRoundRect(Color(0xFF00725D),pos,area,curve,style=Stroke(4.dp.toPx()))
                drawRoundRect(accent,pos,area,curve,style=Stroke(2.dp.toPx()))
            }
        }
        Surface(modifier=Modifier.align(if (top) Alignment.TopCenter else Alignment.BottomCenter)
            .padding(12.dp).widthIn(max=520.dp).fillMaxWidth(),color=panel,contentColor=Color.White,
            shape=RoundedCornerShape(22.dp),shadowElevation=12.dp) {
            Column(Modifier.padding(horizontal=12.dp,vertical=5.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_scan_qr_code,size=22.dp,tint=accent)
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (chosen==null) "点选要隐藏的广告" else "仅在此网站屏蔽",fontWeight=FontWeight.SemiBold,fontSize=15.sp)
                        Text(browser.shield.host(url),fontSize=12.sp,color=Color(0xFFB5C5DB),maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    Action(if (top) R.drawable.ic_chevron_down else R.drawable.ic_chevron_up,"移动工具条",Color.White) {top=!top}
                    Action(R.drawable.ic_x,"退出点选",Color.White) {browser.panel=null}
                }
                if (pending) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp),color=accent)
                if (message.isNotBlank()) Text(message,fontSize=13.sp,color=Color(0xFFFFD49C),modifier=Modifier.padding(6.dp))
                if (chosen!=null) {
                    Text(chosen.selector,modifier=Modifier.padding(horizontal=6.dp,vertical=3.dp),color=accent,fontSize=12.sp,
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Action(R.drawable.ic_minus,"缩小屏蔽范围",Color.White,index>0 && !pending) { index-- }
                        Text("${index+1} / ${candidates.size}",fontSize=13.sp,color=Color.White)
                        Action(R.drawable.ic_plus,"扩大屏蔽范围",Color.White,index<candidates.lastIndex && !pending) { index++ }
                        Spacer(Modifier.weight(1f))
                        Button({
                            pending=true
                            scope.launch {
                                if (browser.inspector.save(owner,url,chosen)) {
                                    browser.panel=null
                                    owner.undoElement=browser.shield.host(url)+"##"+chosen.selector
                                } else message="元素已变化或规则已满，请重选或清理规则"
                                pending=false
                            }
                        },enabled=!pending,colors=ButtonDefaults.buttonColors(containerColor=accent,contentColor=panel)) {
                            Text("确认屏蔽",fontWeight=FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BoxScope.UndoElement(browser: Browser) {
    val owner=browser.tab
    val rule=owner.undoElement ?: return
    LaunchedEffect(owner,rule) {
        delay(6000)
        if (owner.undoElement==rule) owner.undoElement=null
    }
    if (browser.panel!=null) return
    Row(Modifier.align(Alignment.BottomCenter).padding(14.dp).clip(CircleShape)
        .background(Color(0xFF122339)).padding(start=18.dp,end=5.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Glyph(R.drawable.ic_check,size=17.dp,tint=Color(0xFF66E4C1))
        Text("已屏蔽此元素",fontSize=14.sp,color=Color.White,modifier=Modifier.padding(horizontal=9.dp))
        TextButton({
            owner.undoElement=null
            if (browser.shield.adjustRule(rule,false)) browser.filtersChanged()
        }) {Text("撤销",color=Color(0xFF66E4C1))}
    }
}
