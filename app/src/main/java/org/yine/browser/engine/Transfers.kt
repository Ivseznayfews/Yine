package org.yine.browser.engine

import androidx.core.content.edit
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import android.webkit.URLUtil
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.WebResponse
import java.io.InputStream
import java.util.UUID

data class SavedFile(val name: String, val uri: Uri, val bytes: Long, val type: String)
class Transfer(val name: String, val type: String, val length: Long, val source: InputStream, val privateMode: Boolean) {
    val id = UUID.randomUUID().toString()
    var bytes by mutableLongStateOf(0L)
    var job: Job? = null
    var pickerLaunched = false
    var paused by mutableStateOf(false)
}

fun fileName(input: String): String = input.replace(Regex("""[\p{Cc}\p{Cf}/\\:*?"<>|]"""), "_")
    .trim().trim('.').take(110).ifEmpty { "伊涅下载" }

internal fun downloadName(url: String, disposition: String?, mime: String?): String =
    runCatching {
        val type = mime?.substringBefore(';')?.trim()?.takeUnless { it.equals("application/octet-stream", true) }
        fileName(URLUtil.guessFileName(url, disposition, type))
    }.getOrDefault("伊涅下载")

/** Save the original Gecko response via the Android document picker. Never reissue a GET. */
class Transfers(private val context: Context, private val scope: CoroutineScope, private val notify: (String) -> Unit) {
    private val prefs = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver
    var pending by mutableStateOf<Transfer?>(null)
        private set
    val active = mutableStateListOf<Transfer>()
    var saved by mutableStateOf(readFiles())
        private set

    private fun readFiles(): List<SavedFile> = runCatching {
        val items = JSONArray(prefs.getString("items", "[]"))
        List(items.length()) { index ->
            val row = items.getJSONObject(index)
            SavedFile(row.getString("name"), row.getString("uri").toUri(), row.getLong("bytes"), row.getString("type"))
        }.filter { it.uri.scheme == "content" }
    }.getOrDefault(emptyList())

    private fun update(items: List<SavedFile>) {
        val kept = items.take(60)
        for (item in saved) if (kept.none { it.uri == item.uri }) {
            runCatching { resolver.releasePersistableUriPermission(item.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        saved = kept
        val list = JSONArray()
        kept.forEach {
            list.put(JSONObject().put("name", it.name).put("uri", it.uri.toString()).put("bytes", it.bytes).put("type", it.type))
        }
        prefs.edit { putString("items", list.toString()) }
    }

    fun forget(file: SavedFile) = update(saved - file)
    fun clearRecords() = update(emptyList())

    fun offer(response: WebResponse, privateMode: Boolean) {
        val stream = response.body ?: return notify("无法读取下载内容")
        val mime = response.headers["Content-Type"]?.substringBefore(';')?.trim()
            ?.takeIf { it.matches(Regex("[a-zA-Z0-9.+_-]+/[a-zA-Z0-9.+_-]+")) } ?: "application/octet-stream"
        val name = downloadName(response.uri, response.headers["Content-Disposition"], mime)
        val type = if (mime.equals("application/octet-stream", true)) {
            android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: mime
        } else mime
        offer(Transfer(name, type, response.headers["Content-Length"]?.toLongOrNull() ?: -1L, stream, privateMode))
    }

    fun offer(file: Transfer) {
        if (pending != null || active.size >= 3) {
            runCatching { file.source.close() }
            notify("请先完成当前保存操作")
        } else pending = file
    }

    fun finishPicker(uri: Uri?) {
        val file = pending ?: return
        pending = null
        if (uri?.scheme != "content") {
            runCatching { file.source.close() }
            return
        }
        active.add(file)
        file.job = scope.launch {
            try {
                val (bytes, actualName) = withContext(Dispatchers.IO) {
                    var count = 0L
                    var last = 0L
                    file.source.use { input ->
                        requireNotNull(resolver.openOutputStream(uri, "wt")).use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                while (file.paused) kotlinx.coroutines.delay(180)
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                count += n
                                if (count - last >= 256 * 1024) {
                                    last = count
                                    file.bytes = count
                                }
                            }
                        }
                    }
                    val actual = runCatching {
                        val nameColumn = android.provider.OpenableColumns.DISPLAY_NAME
                        resolver.query(uri, arrayOf(nameColumn), null, null, null)?.use {
                            if (it.moveToFirst()) it.getString(0) else null
                        }
                    }.getOrNull()
                    count to fileName(actual ?: file.name)
                }
                if (!file.privateMode) {
                    runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    update(listOf(SavedFile(actualName, uri, bytes, file.type)) + saved.filterNot { it.uri == uri })
                }
                notify("文件已保存")
            } catch (e: Exception) {
                notify(if (e is CancellationException) "已取消保存" else "保存失败，请检查剩余空间和文件权限")
            } finally {
                active.remove(file)
                runCatching { file.source.close() }
            }
        }
    }

    fun cancel(file: Transfer) {
        file.job?.cancel()
        runCatching { file.source.close() }
    }

    fun close() {
        finishPicker(null)
        active.toList().forEach(::cancel)
    }
}
