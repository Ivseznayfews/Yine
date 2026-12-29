package org.yine.browser.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yine.browser.data.AdFilters
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel
import org.yine.browser.engine.Transfer

@Composable
fun CustomFilters(browser: Browser) {
    if (browser.tab.privateMode) return
    val context=LocalContext.current
    val shield=browser.shield
    val scope=rememberCoroutineScope()
    var text by remember { mutableStateOf(shield.personal.text()) }
    var error by remember { mutableStateOf("") }
    var incoming by remember { mutableStateOf<AdFilters.Parsed?>(null) }
    var busy by remember { mutableStateOf(false) }
    var examples by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    fun parse(value: String): AdFilters? {
        val result=runCatching { AdFilters.parse(value) }.getOrElse { error=it.message ?: "规则无法解析"; return null }
        if (result.skipped!=0) {
            error="第 ${result.firstBadLine} 行格式不支持，共 ${result.skipped} 行需要修改。尚未保存。"
            return null
        }
        error=""
        return result.filters
    }
    fun save(value: AdFilters) {
        shield.replaceRules(value)
        browser.notifyUser("已保存 ${value.size} 条个人规则")
        if (browser.tab.hasPage) browser.filtersChanged() else browser.panel=Panel.SHIELD
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri=result.data?.data
        if (result.resultCode!=android.app.Activity.RESULT_OK || uri?.scheme!="content") return@rememberLauncherForActivityResult
        busy=true
        scope.launch {
            val parsed=withContext(Dispatchers.IO) {
                runCatching { requireNotNull(context.contentResolver.openInputStream(uri)).use { AdFilters.read(it) } }.getOrNull()
            }
            if (parsed==null) error="未能读取。请选择 192 KB 以内、使用 UTF-8 的纯文本规则。"
            else if (parsed.filters.size==0) error="文件中没有受支持的规则，已跳过 ${parsed.skipped} 行。"
            else incoming=parsed
            busy=false
        }
    }
    Text("每行一条，支持域名、路径前缀、本站放行和元素规则。个人规则最多 2000 条，资源放行优先。",color=colors.onSurfaceVariant,fontSize=14.sp,lineHeight=21.sp)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        FilledTonalButton({
            val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_LOCAL_ONLY,true).setType("text/plain")
            runCatching { picker.launch(intent) }.onFailure { error="找不到系统文件选择器" }
        },Modifier.weight(1f),enabled=!busy) {Text("导入 TXT")}
        FilledTonalButton({
            val value=parse(text) ?: return@FilledTonalButton
            val data=(value.text()+"\n").toByteArray()
            browser.transfers.offer(Transfer("Yine-filters.txt","text/plain",data.size.toLong(),data.inputStream(),false))
        },Modifier.weight(1f),enabled=!busy && text.isNotBlank()) { Text("导出 TXT") }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    OutlinedTextField(text,{ value->
        if (value.length<=AdFilters.MAX_TEXT) { text=value; error="" } else error="内容过长，请分批整理"
    },Modifier.fillMaxWidth(),minLines=5,maxLines=11,enabled=!busy,textStyle=LocalTextStyle.current.copy(fontFamily=FontFamily.Monospace,fontSize=14.sp),
        label={Text("个人规则")},placeholder={Text("ads.example.org")},isError=error.isNotEmpty(),shape=RoundedCornerShape(18.dp))
    if (error.isNotEmpty()) Text(error,color=colors.error,fontSize=13.sp,lineHeight=19.sp)
    Button({
        val next=parse(text) ?: return@Button
        if (next.size==0 && shield.personal.size>0) confirmClear=true else save(next)
    },Modifier.fillMaxWidth().height(48.dp),enabled=!busy) {Text("保存并应用")}
    TextButton({examples=!examples},Modifier.fillMaxWidth()) {Text(if (examples) "收起格式说明" else "查看规则写法")}
    if (examples) Group {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            for ((label,sample) in listOf("拦截资源域名及其子域名" to "ads.example.org",
                "拦截指定路径前缀" to "||cdn.example.org/promo/",
                "仅在一个网站放行" to AdFilters.siteAllow("news.example.org","cdn.example.org"),
                "在指定网站隐藏元素" to "news.example.org##.promo-card")) {
                Text(label,fontSize=13.sp,color=colors.onSurfaceVariant)
                Text(sample,fontFamily=FontFamily.Monospace,fontSize=13.sp)
            }
            Text("放行规则以 @@ 开头。支持简单类名、ID 和点选生成的路径。仅支持规则子集，忽略以 ! 开头的注释。请从可信文件导入。",fontSize=13.sp,lineHeight=20.sp,color=colors.onSurfaceVariant)
        }
    }
    TextButton(browser::back,Modifier.fillMaxWidth()) {Text("返回广告过滤")}
    incoming?.let { result ->
        val added=result.filters
        AlertDialog(onDismissRequest={ incoming=null },title={Text("预览导入规则")},text={
            Text("拦截 ${added.blockedCount} 条，放行 ${added.allowedCount} 条，隐藏元素 ${added.elementCount} 条。跳过 ${result.skipped} 行，文件内重复 ${result.duplicate} 条。\n\n合并后可以继续编辑，点击「保存并应用」才会生效。")
        },confirmButton={TextButton({
            val old=parse(text)
            if (old!=null) {
                val merged=parse((old.lines+added.lines).joinToString("\n"))
                if (merged!=null) text=merged.text()
            }
            incoming=null
        }) {Text("合并去重")}},dismissButton={TextButton({incoming=null}) {Text("取消")}})
    }
    if (confirmClear) AlertDialog(onDismissRequest={confirmClear=false},title={Text("清空全部个人规则？")},
        text={Text("点选屏蔽和资源放行规则会一并移除，内置规则保留。")},
        confirmButton={TextButton({save(AdFilters.parse("").filters)}) {Text("清空",color=colors.error)}},
        dismissButton={TextButton({confirmClear=false}) {Text("取消")}})
}
