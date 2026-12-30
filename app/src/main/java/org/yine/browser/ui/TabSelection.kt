package org.yine.browser.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yine.browser.R
import org.yine.browser.engine.*

internal fun Modifier.tabChoice(checked: Boolean, toggle: () -> Unit) =
    toggleable(checked,role=Role.Checkbox) { toggle() }

@Composable
internal fun ChoiceMark(checked: Boolean, modifier: Modifier) {
    Box(modifier.size(27.dp).background(if (checked) colors.primary else colors.surface.copy(alpha=.92f),CircleShape)
        .border(2.dp,if (checked) colors.onPrimary else colors.outline,CircleShape),contentAlignment=Alignment.Center) {
        if (checked) Glyph(R.drawable.ic_check,size=17.dp,tint=colors.onPrimary)
    }
}

@Composable
internal fun UndoBar(count: Int, undo: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top=12.dp).background(colors.inverseSurface,RoundedCornerShape(19.dp))
        .padding(start=17.dp,end=6.dp,top=3.dp,bottom=3.dp),verticalAlignment=Alignment.CenterVertically) {
        Text("已关闭 $count 个标签",Modifier.weight(1f),color=colors.inverseOnSurface,fontSize=14.sp)
        TextButton(undo) {
            Glyph(R.drawable.ic_undo,size=16.dp,tint=colors.inversePrimary)
            Spacer(Modifier.width(6.dp))
            Text("撤销关闭",color=colors.inversePrimary)
        }
    }
}

@Composable
private fun RowScope.BatchAction(icon: Int, label: String, enabled: Boolean, tint: Color=colors.primary, click: () -> Unit) {
    val fg=if (enabled) tint else colors.onSurfaceVariant.copy(alpha=.48f)
    Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(enabled=enabled,role=Role.Button,onClick=click)
        .padding(vertical=9.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Glyph(icon,size=20.dp,tint=fg)
        Text(label,color=fg,fontSize=12.sp,fontWeight=FontWeight.Medium,maxLines=1)
    }
}

@Composable
internal fun TabBatchBar(browser: Browser, visible: List<Tab>, selected: Set<Tab>, groups: List<String>,
                         choose: (Set<Tab>)->Unit, close: (Set<Tab>)->Unit, finish: ()->Unit) {
    val pinned=selected.isNotEmpty() && selected.all { it.pinned }
    val closable=selected.filterNot { it.pinned }.toSet()
    val duplicates=duplicateTabs(visible,browser.tab)
    var confirm by remember(selected) { mutableStateOf(false) }
    var grouping by remember(selected) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top=10.dp).background(colors.surface,RoundedCornerShape(21.dp))
        .padding(horizontal=6.dp,vertical=5.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("已选 ${selected.size} 项",fontSize=14.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
            if (selected.size>closable.size) Text("固定项保留",fontSize=12.sp,color=colors.onSurfaceVariant)
            else if (duplicates.isNotEmpty()) Text("发现 ${duplicates.size} 个重复页",fontSize=12.sp,color=colors.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth()) {
            BatchAction(R.drawable.ic_copy,"选重复页",duplicates.isNotEmpty()) { choose(duplicates) }
            BatchAction(R.drawable.ic_folder,"移入分组",selected.isNotEmpty()) { grouping=true }
            BatchAction(R.drawable.ic_pin,if (pinned) "取消固定" else "固定",selected.isNotEmpty()) {
                browser.pinCards(selected,!pinned)
                finish()
            }
            BatchAction(R.drawable.ic_trash_2,"关闭所选",closable.isNotEmpty(),colors.error) { confirm=true }
        }
    }
    if (grouping) {
        var group by remember { mutableStateOf(selected.map { it.group }.distinct().singleOrNull().orEmpty()) }
        AlertDialog(onDismissRequest={grouping=false},title={Text("整理 ${selected.size} 个标签")},text={
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(group,{ group=it.take(24) },Modifier.fillMaxWidth(),singleLine=true,
                    label={Text("分组名称，留空可移出分组")},shape=RoundedCornerShape(15.dp))
                if (groups.isNotEmpty()) FilterRibbon(listOf("")+groups,group,{it.ifEmpty { "无分组" }}) {group=it}
            }
        },confirmButton={TextButton({
            browser.groupCards(selected,group)
            grouping=false
            finish()
        }) { Text(if (group.isBlank()) "移出分组" else "保存分组") }},dismissButton={TextButton({ grouping=false }) { Text("取消") }})
    }
    if (confirm && closable.isNotEmpty()) {
        val privateMode=closable.first().privateMode
        AlertDialog(onDismissRequest={confirm=false},title={Text("关闭 ${closable.size} 个${if (privateMode) "无痕" else ""}标签？")},
            text={Text("已固定的标签会保留。未提交的内容将丢失。" + when {
                privateMode -> "无痕标签关闭后无法恢复。"
                !browser.library.saveHistory -> "已关闭浏览历史，无法撤销。"
                else -> "撤销时只会恢复网址与标签设置。"
            })},
            confirmButton={TextButton({ confirm=false; close(closable) }) {Text("确认关闭",color=colors.error)}},
            dismissButton={TextButton({confirm=false}) {Text("取消")}})
    }
}
