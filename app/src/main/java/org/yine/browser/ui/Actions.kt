package org.yine.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoSession.PromptDelegate.FilePrompt
import org.yine.browser.data.Tools
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel
import org.yine.browser.engine.SavedFile
import org.yine.browser.engine.WebPrompt
import org.yine.browser.engine.SystemUpload

class Actions(
    val context: Context,
    val browser: Browser,
    val scan: () -> Unit,
    val album: () -> Unit,
    val upload: (WebPrompt) -> Unit,
    val blinkUpload: (SystemUpload) -> Unit,
) {
    fun copy(value: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("伊涅", value))
        if (android.os.Build.VERSION.SDK_INT < 33) browser.notifyUser("已复制")
    }

    fun share(value: String) {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, value)
        runCatching { context.startActivity(Intent.createChooser(intent, "分享")) }
            .onFailure { browser.notifyUser("没有可分享的应用") }
    }

    fun open(file: SavedFile) {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, file.type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(intent) }.onFailure { browser.notifyUser("找不到文件或没有可打开的应用") }
    }

    fun shareFile(file: SavedFile) {
        if (file.uri.scheme != "content") return
        runCatching {
            val intent=Intent(Intent.ACTION_SEND).setType(file.type)
                .putExtra(Intent.EXTRA_STREAM,file.uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.clipData = ClipData.newUri(context.contentResolver,file.name,file.uri)
            context.startActivity(Intent.createChooser(intent,"分享文件"))
        }.onFailure { browser.notifyUser("文件已移动或无法分享") }
    }

    fun downloads() {
        runCatching { context.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)) }
            .onFailure { browser.notifyUser("找不到系统下载管理器") }
    }
}

@Composable
fun rememberActions(browser: Browser): Actions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scan = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val value = withContext(Dispatchers.IO) { Tools.scan(context, uri) }
            if (value.isNullOrBlank()) browser.notifyUser("没有识别到二维码，请选择清晰的图片")
            else {
                browser.qrResult = value
                browser.panel = Panel.QR_READ
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        browser.transfers.finishPicker(if (it.resultCode == android.app.Activity.RESULT_OK) it.data?.data else null)
    }
    val file = browser.transfers.pending
    if (file != null) {
        // A pending picker survives configuration changes and should launch only once.
        LaunchedEffect(file.id) {
            if (!file.pickerLaunched) {
                file.pickerLaunched = true
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(file.type).putExtra(Intent.EXTRA_TITLE, file.name)
                    .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                runCatching { picker.launch(intent) }.onFailure {
                    browser.transfers.finishPicker(null)
                    browser.notifyUser("无法打开系统文件选择器")
                }
            }
        }
    }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val owner = browser.uploads.finish() ?: return@rememberLauncherForActivityResult
        val safe = uris.filter { it.scheme == "content" && !it.authority.isNullOrEmpty() &&
            it.authority != context.packageName+".images" }.distinct().take(100)
        if (owner is SystemUpload) {
            browser.uploads.respond(owner,safe)
            return@rememberLauncherForActivityResult
        }
        val request = owner as? WebPrompt ?: return@rememberLauncherForActivityResult
        if (request !== browser.prompts.current || request.owner !== browser.tab.session) return@rememberLauncherForActivityResult
        val prompt = request.prompt as? FilePrompt ?: return@rememberLauncherForActivityResult
        browser.prompts.respond(request) {
            when {
                safe.isEmpty() -> prompt.dismiss()
                prompt.type == FilePrompt.Type.MULTIPLE -> prompt.confirm(context, safe.toTypedArray())
                else -> prompt.confirm(context, safe.first())
            }
        }
    }
    fun launch(owner: Any, types: List<String>) {
        if (!browser.uploads.begin(owner)) return
        val accepted = types.flatMap { it.split(',') }.map(String::trim)
            .filter { it.length < 128 && '/' in it }.take(30).ifEmpty { listOf("*/*") }
        runCatching { upload.launch(accepted.toTypedArray()) }.onFailure {
            browser.uploads.finish()
            if (owner is SystemUpload) browser.uploads.dismiss() else browser.prompts.dismiss()
            browser.notifyUser("无法选择文件")
        }
    }
    return Actions(context, browser, scan = { browser.panel = Panel.SCAN }, album = {
        runCatching { scan.launch("image/*") }.onFailure { browser.notifyUser("无法打开相册") }
    }, upload = { request ->
        val prompt = request.prompt as FilePrompt
        launch(request,prompt.mimeTypes.orEmpty().toList())
    },blinkUpload = { launch(it,it.types.toList()) })
}
