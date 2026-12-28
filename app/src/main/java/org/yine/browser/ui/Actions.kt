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

class Actions(
    val context: Context,
    val browser: Browser,
    val scan: () -> Unit,
    val album: () -> Unit,
    val upload: (WebPrompt) -> Unit,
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
        val request = browser.prompts.current ?: return@rememberLauncherForActivityResult
        val prompt = request.prompt as? FilePrompt ?: return@rememberLauncherForActivityResult
        val safe = uris.filter { it.scheme == "content" }
        browser.prompts.respond(request) {
            when {
                safe.isEmpty() -> prompt.dismiss()
                prompt.type == FilePrompt.Type.MULTIPLE -> prompt.confirm(context, safe.toTypedArray())
                else -> prompt.confirm(context, safe.first())
            }
        }
    }
    return Actions(context, browser, scan = { browser.panel = Panel.SCAN }, album = {
        runCatching { scan.launch("image/*") }.onFailure { browser.notifyUser("无法打开相册") }
    }, upload = { request ->
        val prompt = request.prompt as FilePrompt
        val types = prompt.mimeTypes.orEmpty().filter { '/' in it }.ifEmpty { listOf("*/*") }
        runCatching { upload.launch(types.toTypedArray()) }.onFailure {
            browser.prompts.dismiss()
            browser.notifyUser("无法选择文件")
        }
    })
}
