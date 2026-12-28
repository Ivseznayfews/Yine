package org.yine.browser.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yine.browser.R
import org.yine.browser.data.Address
import org.yine.browser.data.Tools
import org.yine.browser.engine.*

@Composable
fun ImageActions(browser: Browser, actions: Actions, target: ImageTarget) {
    val owner = browser.tab
    val scope = rememberCoroutineScope()
    var busy by remember(target) { mutableStateOf(false) }
    val origin = target.url?.let { Address.originLabel(it) } ?: "网页内嵌图片"
    Column(Modifier.padding(horizontal = 8.dp)) {
        if (target.title.isNotBlank()) Text(target.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(origin, color = colors.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    fun current() = browser.image === target && browser.tab === owner && browser.foreground && browser.panel == Panel.IMAGE
    fun load(action: suspend (ImageFile) -> Unit) {
        if (busy || !current()) return
        busy = true
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { Images.read(target) }
                if (current()) action(file)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (current()) browser.notifyUser("无法读取图片，可能需要登录、格式不支持或超过 24 MB") }
            finally { busy = false }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Group {
        Setting(R.drawable.ic_download, "下载图片", "保存原图到所选位置") {
            load { image ->
                browser.panel = null
                browser.transfers.offer(image.transfer(owner.privateMode))
            }
        }
        Setting(R.drawable.ic_share_2, "分享图片") {
            load { image ->
                val intent = withContext(Dispatchers.IO) { Images.share(actions.context,image) }
                if (current()) {
                    browser.panel = null
                    runCatching { actions.context.startActivity(Intent.createChooser(intent,"分享图片")) }
                        .onFailure { browser.notifyUser("没有可分享的应用") }
                }
            }
        }
        Setting(R.drawable.ic_scan_qr_code, "识别图中二维码") {
            load { image ->
                val result = withContext(Dispatchers.Default) { image.bitmap(2048)?.let(Tools::scanBitmap) }
                if (current()) {
                    if (result.isNullOrBlank()) browser.notifyUser("没有识别到二维码")
                    else { browser.qrResult = result; browser.panel = Panel.QR_READ }
                }
            }
        }
    }
    target.url?.let { url ->
        Group {
            Setting(R.drawable.ic_square_plus, "在新标签打开图片") { if (browser.newTab() != null) browser.navigate(url) }
            Setting(R.drawable.ic_copy, "复制图片地址") { actions.copy(url); browser.panel = null }
        }
    }
    target.link?.takeIf { it.url != target.url }?.let { link ->
        Group {
            Setting(R.drawable.ic_external_link, "图片指向的链接", Address.originLabel(link.url)) {
                browser.contextLink = link
                browser.panel = Panel.LINK
            }
        }
    }
}
