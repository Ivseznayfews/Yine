package org.yine.browser.engine

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.core.content.FileProvider
import org.yine.browser.data.Address
import org.yine.browser.data.Link
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID

data class ImageTarget(val src: String, val title: String, val link: Link?, val referrer: String, val userAgent: String?) {
    val url get() = if (src.startsWith("data:",true)) null else src
    companion object {
        fun from(raw: String?, caption: String?, link: Link?, pageUrl: String, userAgent: String? = null): ImageTarget? {
            val src = raw?.takeIf { it.length <= 12 * 1024 * 1024 && it.startsWith("data:image/",true) }
                ?: Address.external(raw) ?: return null
            val referrer = Address.external(pageUrl)?.let { URI(it).resolve("/").toString() }.orEmpty()
            return ImageTarget(src, caption.orEmpty().trim().take(110), link, referrer, userAgent)
        }
    }
}

class ImageFile(val bytes: ByteArray, val mime: String, val name: String) {
    fun bitmap(limit: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (maxOf(options.outWidth,options.outHeight) / options.inSampleSize > limit) options.inSampleSize *= 2
        return BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
    }
    fun transfer(privateMode: Boolean) = Transfer(name, mime, bytes.size.toLong(), bytes.inputStream(), privateMode)
}

object Images {
    private const val MAX_BYTES = 24 * 1024 * 1024
    private val types = mapOf("image/png" to "png","image/jpeg" to "jpg","image/gif" to "gif","image/webp" to "webp",
        "image/bmp" to "bmp","image/x-ico" to "ico","image/x-icon" to "ico","image/heif" to "heif","image/avif" to "avif")
    private fun directory(context: Context) = File(context.cacheDir,"shared-images")
    fun purge(context: Context) {
        val until = System.currentTimeMillis() - 60 * 60 * 1000L
        directory(context).listFiles()?.filter { it.isFile && it.lastModified() < until }?.forEach { it.delete() }
    }

    fun share(context: Context, image: ImageFile): Intent {
        purge(context)
        val dir = directory(context).apply { mkdirs() }
        val file = File(dir, UUID.randomUUID().toString() + "." + types.getValue(image.mime))
        file.writeBytes(image.bytes)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".images", file, image.name)
        return Intent(Intent.ACTION_SEND).apply {
            type = image.mime
            putExtra(Intent.EXTRA_STREAM,uri)
            clipData = ClipData.newUri(context.contentResolver, image.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Anonymous downloads. Never move cookies or login data between the two engines. */
    private fun fetch(target: ImageTarget, mapOnly: Boolean): ByteArray {
        var current = requireNotNull(target.url)
        val limit = if (mapOnly) 4 * 1024 * 1024 else MAX_BYTES
        repeat(5) {
            if (mapOnly) require(org.yine.browser.data.MapResult.safeImage(current))
            val connection = URL(current).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 8500
                connection.readTimeout = 12000
                connection.setRequestProperty("Accept","image/webp,image/png,image/jpeg,image/gif,image/*;q=0.8")
                connection.setRequestProperty("User-Agent",target.userAgent ?: "Mozilla/5.0 (Android 14; Mobile; rv:162.0) Gecko/162.0 Firefox/162.0")
                if (target.referrer.isNotEmpty() && current.startsWith(target.referrer))
                    connection.setRequestProperty("Referer",target.referrer)
                val status = connection.responseCode
                if (status in listOf(301,302,303,307,308)) {
                    val resolved = URI(current).resolve(requireNotNull(connection.getHeaderField("Location"))).toASCIIString()
                    val next = requireNotNull(Address.external(resolved))
                    require(!current.startsWith("https:") || next.startsWith("https:"))
                    current = next
                    return@repeat
                }
                require(status == 200 && connection.contentLengthLong <= limit)
                connection.inputStream.use { input ->
                    val sink = ByteArrayOutputStream()
                    val buffer = ByteArray(32 * 1024)
                    val deadline = android.os.SystemClock.elapsedRealtime() + 30_000L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(sink.size() + count <= limit && android.os.SystemClock.elapsedRealtime() < deadline)
                        sink.write(buffer,0,count)
                    }
                    return sink.toByteArray()
                }
            } finally { connection.disconnect() }
        }
        error("Too many redirects")
    }

    fun read(target: ImageTarget, mapOnly: Boolean = false): ImageFile {
        val data = if (target.url != null) fetch(target,mapOnly) else {
            require(!mapOnly && target.src.substringBefore(',').endsWith(";base64", true))
            Base64.decode(target.src.substringAfter(','), Base64.DEFAULT)
        }
        require(data.size in 1..MAX_BYTES)
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data,0,data.size,info)
        val mime = requireNotNull(info.outMimeType)
        require(info.outWidth > 0 && info.outHeight > 0)
        val ext = requireNotNull(types[mime])
        val hint = target.url?.let { URI(it).path?.substringAfterLast('/')?.substringBeforeLast('.') }
            ?.takeIf { it.isNotBlank() } ?: target.title.ifBlank { "伊涅图片" }
        return ImageFile(data,mime, fileName(hint).take(54) + "." + ext)
    }
}
