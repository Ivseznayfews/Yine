package org.yine.browser.engine

import android.app.Activity
import android.graphics.Bitmap
import android.os.*
import android.print.*
import android.view.PixelCopy
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Explicit exports are bound to a single selected document. Do not capture a hidden search page. */
object PageOutput {
    suspend fun pixels(activity: Activity, owner: Tab): Bitmap? {
        if (owner.privateMode || owner.home || owner.error!=null || owner.fullScreen) return null
        val result = CompletableDeferred<Bitmap?>()
        if (owner.system || owner.search.showing) {
            val bounds = owner.pageBounds ?: return null
            if (bounds.isEmpty || bounds.width().toLong()*bounds.height()>12_000_000) return null
            val bitmap = createBitmap(bounds.width(),bounds.height())
            runCatching {
                PixelCopy.request(activity.window, bounds, bitmap, { status ->
                    if (status == PixelCopy.SUCCESS && result.complete(bitmap)) Unit
                    else { bitmap.recycle(); result.complete(null) }
                },Handler(Looper.getMainLooper()))
            }.onFailure { bitmap.recycle(); result.complete(null) }
        } else {
            val view = owner.display?.get()?.takeIf { it.session === owner.session && it.isAttachedToWindow } ?: return null
            view.capturePixels().accept({ image ->
                if (!result.complete(image)) image?.recycle()
            },{ result.complete(null) })
        }
        return try { withTimeoutOrNull(6000L) { result.await() } } finally { result.cancel() }
    }

    suspend fun screenshot(browser: Browser, activity: Activity) {
        val owner=browser.tab
        val url=owner.url
        val native=owner.search.showing
        if (owner.privateMode || !owner.hasPage) return
        browser.panel=null
        fun same() = browser.tab === owner && browser.foreground && browser.panel==null &&
            !owner.home && owner.url==url && native==owner.search.showing && !owner.fullScreen &&
            browser.prompts.current==null && browser.webPermissions.request==null && browser.uploads.pending==null
        delay(320)
        if (!same()) return
        val image=runCatching { pixels(activity,owner) }.getOrNull() ?: return browser.notifyUser("当前页面无法截图")
        val data=try {
            if (!same()) return
            withContext(Dispatchers.Default) {
                ByteArrayOutputStream().use { bytes ->
                    if (image.compress(Bitmap.CompressFormat.PNG,100,bytes)) bytes.toByteArray() else null
                }
            }
        } finally { image.recycle() }
        if (!same()) return
        if (data == null) return browser.notifyUser("无法生成截图")
        browser.transfers.offer(Transfer(fileName(owner.page.title)+".png","image/png",data.size.toLong(),data.inputStream(),false))
    }

    fun print(browser: Browser, activity: Activity, scope: CoroutineScope) {
        val owner = browser.tab
        val url = owner.url
        val name = fileName(owner.page.title)
        browser.panel = null
        fun show(input: InputStream) {
            if (browser.tab !== owner || owner.url!=url || !browser.pageCanExport(owner) || activity.isFinishing ||
                activity.isDestroyed) { runCatching { input.close() }; return }
            runCatching {
                activity.getSystemService(PrintManager::class.java).print(name, PdfAdapter(name,input), null)
            }.onFailure { runCatching { input.close() }; browser.notifyUser("系统打印服务不可用") }
        }
        val search = owner.search.page
        if (search!=null && owner.search.showing) {
            val rows=owner.search.batch?.cards.orEmpty()
            if (rows.isEmpty()) return browser.notifyUser("当前没有可打印的搜索结果")
            scope.launch {
                val bytes=withContext(Dispatchers.Default){ runCatching { SearchPdf.render(search,rows) }.getOrNull() }
                if (bytes!=null) show(bytes.inputStream()) else browser.notifyUser("生成打印文档失败")
            }
        } else if (owner.blink!=null) owner.blink?.savePdf(activity)
        else owner.session?.saveAsPdf()?.accept({ pdf ->
            if (pdf!=null) show(pdf) else browser.notifyUser("无法打印当前页面")
        },{ browser.notifyUser("生成打印文档失败") })
    }
}

/** A system print job may request the PDF again when printer options change. */
private class PdfAdapter(private val name: String, private val input: InputStream): PrintDocumentAdapter() {
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val pdf = scope.async(Dispatchers.IO) {
        input.use { stream ->
            val result = ByteArrayOutputStream()
            val buf=ByteArray(32768)
            while (true) {
                ensureActive()
                val n=stream.read(buf)
                if (n<0) break
                require(n+result.size()<=32*1024*1024)
                result.write(buf,0,n)
            }
            result.toByteArray()
        }
    }
    override fun onLayout(oldAttributes: PrintAttributes?, newAttributes: PrintAttributes, signal: CancellationSignal,
                          callback: LayoutResultCallback, extras: Bundle?) {
        if (signal.isCanceled) return callback.onLayoutCancelled()
        val info=PrintDocumentInfo.Builder(name+".pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN).build()
        callback.onLayoutFinished(info,false)
    }
    override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor, signal: CancellationSignal,
                         callback: WriteResultCallback) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    ParcelFileDescriptor.AutoCloseOutputStream(destination).use { out ->
                        signal.throwIfCanceled()
                        out.write(pdf.await())
                    }
                }
                if (signal.isCanceled) callback.onWriteCancelled() else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (_: Exception) {
                if (signal.isCanceled) callback.onWriteCancelled() else callback.onWriteFailed("无法打印，请尝试先保存 PDF")
            }
        }
    }
    override fun onFinish() { scope.cancel(); runCatching { input.close() } }
}
