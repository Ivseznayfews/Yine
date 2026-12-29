package org.yine.browser.engine

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.min

/** Small, in-memory viewport crops. Never trigger a load just to create a thumbnail. */
object TabPreview {
    private const val WIDTH=360
    private const val HEIGHT=320

    private fun sourceRect(full: Rect): Rect {
        val h=min(full.height(),(full.width()*HEIGHT)/WIDTH)
        val w=min(full.width(),(h*WIDTH)/HEIGHT)
        val left=full.left+(full.width()-w)/2
        return Rect(left,full.top,left+w,full.top+h)
    }

    private suspend fun window(activity: Activity, owner: Tab): Bitmap? {
        val bounds=owner.pageBounds?.takeIf { it.width()>=24 && it.height()>=24 } ?: return null
        val out=createBitmap(WIDTH,HEIGHT)
        val result=CompletableDeferred<Bitmap?>()
        try {
            PixelCopy.request(activity.window,sourceRect(bounds),out,{ status ->
                if (status!=PixelCopy.SUCCESS || !result.complete(out)) {
                    out.recycle()
                    result.complete(null)
                }
            },Handler(Looper.getMainLooper()))
            return result.await()
        } finally { result.cancel() }
    }

    private suspend fun gecko(activity: Activity, owner: Tab): Bitmap? {
        val bounds=owner.pageBounds ?: return null
        if (bounds.width().toLong()*bounds.height() !in 576L..12000000L) return null
        val raw=PageOutput.pixels(activity,owner) ?: return null
        try {
            if (raw.width<24 || raw.height<24) return null
            val image=if (raw.config==Bitmap.Config.HARDWARE) raw.copy(Bitmap.Config.ARGB_8888,false) ?: return null else raw
            try {
                val out=createBitmap(WIDTH,HEIGHT)
                Canvas(out).drawBitmap(image,sourceRect(Rect(0,0,image.width,image.height)),
                    Rect(0,0,WIDTH,HEIGHT),Paint(Paint.FILTER_BITMAP_FLAG))
                return out
            } finally { if (image!==raw) image.recycle() }
        } finally { raw.recycle() }
    }

    suspend fun update(browser: Browser, owner: Tab, activity: Activity) {
        val native=owner.search.showing
        val target=owner.url
        val generation=owner.blocks.generation
        fun eligible() = !owner.privateMode && !owner.loading && !owner.fullScreen && !owner.deviceAccess &&
            owner.hasEngine && browser.pageCanExport(owner) && owner.url==target && owner.blocks.generation==generation &&
            browser.library.tabPreviews && !activity.isFinishing && !activity.isDestroyed && native==owner.search.showing &&
            (!native || owner.search.batch?.hasContent==true)
        if (!eligible()) return
        try {
            if (!native && !browser.inspector.previewAllowed(owner,target)) {
                if (eligible()) owner.preview=null
                return
            }
            if (!eligible()) return
            val image=withTimeoutOrNull(1600L) {
                if (native || owner.system) window(activity,owner) else gecko(activity,owner)
            } ?: return
            if (!eligible()) { image.recycle(); return }
            owner.preview=image
            owner.previewTime=SystemClock.elapsedRealtime()
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { /* The tab remains usable without a snapshot. */ }
    }
}
