package org.yine.browser.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.TranslationsController.RuntimeTranslation
import org.mozilla.geckoview.TranslationsController.SessionTranslation
import org.yine.browser.R
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel
import java.util.Locale

private suspend fun <T> GeckoResult<T>.result(): T? {
    val answer = CompletableDeferred<T?>()
    accept({ answer.complete(it) },{answer.complete(null)})
    return withTimeoutOrNull(14000L) { answer.await() }
}

private fun label(code: String): String {
    if (code.isBlank()) return "选择语言"
    return Locale.forLanguageTag(code).getDisplayName(Locale.SIMPLIFIED_CHINESE).ifBlank { code }
}

@Composable
fun Translate(browser: Browser) {
    val tab = browser.tab
    val owner = tab.session
    val context = LocalContext.current
    if (tab.system) {
        EmptyState(R.drawable.ic_translate,"使用 Gecko 翻译","切换会重新加载原网页，未提交的表单可能丢失。")
        Button({ browser.switchEngine(false); browser.panel=Panel.TRANSLATE },Modifier.fillMaxWidth()) { Text("切换并继续") }
        return
    }
    val translator = owner?.sessionTranslation
    if (owner == null || translator == null || tab.search.showing || !tab.hasPage) {
        Text("请先打开需要翻译的原网页。")
        return
    }
    var loading by remember(owner) { mutableStateOf(true) }
    var source by remember(owner,tab.url) { mutableStateOf<List<String>>(emptyList()) }
    var target by remember(owner,tab.url) { mutableStateOf<List<String>>(emptyList()) }
    var from by remember(owner,tab.url) { mutableStateOf("") }
    var to by remember(owner,tab.url) { mutableStateOf("") }
    var pick by remember { mutableIntStateOf(0) }
    var query by remember(pick) { mutableStateOf("") }
    var bytes by remember(from,to) { mutableStateOf<Long?>(null) }
    var permit by remember(from,to) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val visible = tab.url
    LaunchedEffect(owner,visible,tab.loading,attempt) {
        loading=true
        if (tab.loading) return@LaunchedEffect
        if (RuntimeTranslation.isTranslationsEngineSupported().result() == true) {
            val pairs = RuntimeTranslation.listSupportedLanguages().result()
            source=pairs?.fromLanguages.orEmpty().map { it.code }.distinct()
            target=pairs?.toLanguages.orEmpty().map { it.code }.distinct()
            if (source.isNotEmpty() && target.isNotEmpty()) {
                val detected=tab.detectedLanguage.substringBefore('-')
                from=source.firstOrNull { it.substringBefore('-')==detected }
                    ?: source.firstOrNull { it=="en" } ?: source.first()
                val preferred=if (from.startsWith("zh")) "en" else "zh"
                to=target.firstOrNull { it.startsWith(preferred) } ?: target.firstOrNull { it!=from }.orEmpty()
            }
        }
        loading=false
    }
    LaunchedEffect(from,to) {
        if (from.isNotEmpty() && to.isNotEmpty() && from!=to) bytes=RuntimeTranslation.checkPairDownloadSize(from,to).result()
    }
    if (tab.translated) FilledTonalButton({
        translator.restoreOriginalPage().accept({
            if (owner === tab.session && tab.url==visible) { tab.translated=false; browser.notifyUser("已请求显示原文") }
        },{ browser.notifyUser("恢复失败，可刷新网页") })
        browser.panel=null
    },Modifier.fillMaxWidth()) { Text("还原网页") }
    if (loading) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(if (tab.loading) "正在加载网页" else "正在检查本机翻译支持",color=colors.onSurfaceVariant)
        return
    }
    if (source.isEmpty() || target.isEmpty()) {
        EmptyState(R.drawable.ic_translate,"本机翻译暂不可用","当前设备、Gecko 版本或网络未提供语言列表。可稍后重试。")
        FilledTonalButton({attempt++},Modifier.fillMaxWidth()) { Text("重新检查") }
        return
    }
    if (pick!=0) {
        FilterInput(query,"查找语言") {query=it}
        TextButton({pick=0}) {Text("返回翻译设置")}
        Group {
            (if (pick==1) source else target).filter { label(it).contains(query,true) || it.contains(query,true) }.forEach { code ->
                Setting(R.drawable.ic_globe,label(code),code) {
                    if (pick==1) from=code else to=code
                    pick=0
                }
            }
        }
        return
    }
    Group {
        Setting(R.drawable.ic_globe,"原文语言",label(from)) { pick=1 }
        Setting(R.drawable.ic_translate,"翻译为",label(to)) { pick=2 }
        if (from in target && to in source) Setting(R.drawable.ic_move,"交换语言") { val swap=from; from=to; to=swap }
    }
    val size = bytes?.takeIf { it>0 }?.let { Formatter.formatShortFileSize(context,it) }
    Group {
        ToggleSetting(R.drawable.ic_download,"允许本次下载语言模型",
            if (size!=null) "预计需要 $size" else "关闭时只使用已有的语言模型",permit) { permit=it }
    }
    Text("由 Gecko 在本机翻译网页正文。获取可用语言和模型需要网络，部分语言组合可能不可用。",fontSize=13.sp,lineHeight=21.sp,color=colors.onSurfaceVariant)
    Button({
        if (tab.session !== owner || tab.url!=visible) return@Button
        val options=SessionTranslation.TranslationOptions.Builder().downloadModel(permit).build()
        tab.translating=true
        translator.translate(from,to,options).accept({
            if (tab.session===owner && tab.url==visible) browser.notifyUser("已提交翻译请求")
        },{
            if (tab.session===owner && tab.url==visible) {
                tab.translating=false
                browser.notifyUser(if (permit) "翻译失败，请检查语言组合与网络" else "本机翻译不可用，可能需要下载语言模型")
            }
        })
        browser.panel=null
    },Modifier.fillMaxWidth(),enabled=from.isNotEmpty() && to.isNotEmpty() && from!=to && (size==null || permit)) {
        Text(if (permit) "允许下载并翻译" else "使用本机模型翻译")
    }
}
