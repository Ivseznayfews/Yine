package org.yine.browser.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yine.browser.data.Address
import org.yine.browser.data.Tools
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Transfer
import java.io.ByteArrayOutputStream

@Composable
fun QrPanel(browser: Browser, actions: Actions) {
    val text = browser.qrText
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(text) {
        bitmap = null
        error = false
        if (text.isNotBlank()) {
            delay(180)
            bitmap = withContext(Dispatchers.Default) { Tools.qr(text) }
            error = bitmap == null
        }
    }
    OutlinedTextField(text, { browser.qrText = it.take(8192) }, Modifier.fillMaxWidth(), maxLines = 3,
        label = { Text("文本或网址") }, shape = RoundedCornerShape(18.dp))
    if (error) Text("内容过长，无法生成二维码", color = colors.error)
    bitmap?.let { code ->
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Image(code.asImageBitmap(), "二维码", Modifier.size(240.dp).background(Color.White, RoundedCornerShape(18.dp)).padding(10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton({ actions.copy(text) }, Modifier.weight(1f)) { Text("复制内容") }
            Button({
                val privateMode = browser.tab.privateMode
                scope.launch {
                    val bytes = withContext(Dispatchers.Default) {
                        ByteArrayOutputStream().use { out -> code.compress(Bitmap.CompressFormat.PNG, 100, out); out.toByteArray() }
                    }
                    browser.transfers.offer(Transfer("伊涅二维码.png", "image/png", bytes.size.toLong(), bytes.inputStream(), privateMode))
                }
            }, Modifier.weight(1f)) { Text("保存图片") }
        }
    }
}

@Composable
fun ReadQr(browser: Browser, actions: Actions) {
    val value = browser.qrResult
    val url = Address.web(value)
    Group { SelectionContainer { Text(value, color = colors.onSurface, modifier = Modifier.padding(16.dp)) } }
    if (url != null) Button({ browser.navigate(url) }, Modifier.fillMaxWidth()) {
        Text("访问 ${Address.originLabel(url)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    FilledTonalButton({ actions.copy(value) }, Modifier.fillMaxWidth()) { Text("复制内容") }
    TextButton(actions.scan, Modifier.fillMaxWidth()) { Text("继续扫码") }
}

@Composable
fun CleanPanel(browser: Browser, actions: Actions) {
    var raw by remember { mutableStateOf(if (browser.tab.hasPage) browser.tab.url else "") }
    val clean = remember(raw) { Tools.clean(raw) }
    Text("仅移除常见跟踪参数，保留其他参数和页内锚点。复制前请核对结果。", fontSize = 13.sp,
        lineHeight = 20.sp, color = colors.onSurfaceVariant)
    OutlinedTextField(raw, { raw = it.take(8192) }, Modifier.fillMaxWidth(), maxLines = 4,
        label = { Text("原始链接") }, shape = RoundedCornerShape(18.dp))
    if (clean != null) {
        Group {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (clean == Address.web(raw)) "未发现常见跟踪参数" else "净化结果", color = colors.tertiary, fontSize = 13.sp)
                SelectionContainer { Text(clean, fontSize = 15.sp, color = colors.onSurface) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton({ actions.copy(clean) }, Modifier.weight(1f)) { Text("复制链接") }
            Button({ actions.share(clean) }, Modifier.weight(1f)) { Text("分享") }
        }
    } else if (raw.isNotEmpty()) Text("请输入 HTTP 或 HTTPS 网址", color = colors.error, fontSize = 13.sp)
}
