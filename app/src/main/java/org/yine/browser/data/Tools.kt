package org.yine.browser.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.BarcodeFormat
import java.net.URLDecoder

object Tools {
    private val trackingKeys = setOf("gclid", "fbclid", "msclkid", "igshid", "mc_cid", "mc_eid",
        "spm", "from_source", "share_source", "share_medium", "share_campaign", "vd_source", "si")

    fun clean(raw: String): String? {
        val url = Address.web(raw) ?: return null
        val fragment = url.substringAfter('#', "")
        val base = url.substringBefore('#')
        if ('?' !in base) return url
        val host = Address.originLabel(url)
        val query = base.substringAfter('?').split('&').filterNot {
            val key = URLDecoder.decode(it.substringBefore('='), "UTF-8").lowercase()
            key.startsWith("utm_") || (key in trackingKeys && (key != "si" ||
                host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com")))
        }.joinToString("&")
        return base.substringBefore('?') + (if (query.isNotEmpty()) "?$query" else "") +
            if ('#' in url) "#$fragment" else ""
    }

    fun qr(text: String): Bitmap? = runCatching {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 720, 720,
            mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 4))
        val pixels = IntArray(matrix.width * matrix.height) {
            if (matrix[it % matrix.width, it / matrix.width]) Color.rgb(12, 26, 53) else Color.WHITE
        }
        Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    }.getOrNull()

    fun scan(context: Context, uri: Uri): String? = runCatching {
        require(uri.scheme == "content")
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        require(options.outWidth > 0 && options.outHeight > 0)
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 2048) options.inSampleSize *= 2
        val bitmap = requireNotNull(context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
        scanBitmap(bitmap)
    }.getOrNull()

    fun scanBitmap(bitmap: Bitmap): String? {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        bitmap.recycle()
        return decode(RGBLuminanceSource(w, h, pixels))
    }

    /** The Y plane can have padded rows. Never retain frames or write them to disk. */
    fun scanFrame(bytes: ByteArray, width: Int, height: Int, rowStride: Int): String? {
        if (width <= 0 || height <= 0 || rowStride < width ||
            (height - 1L) * rowStride + width > bytes.size) return null
        val image = PlanarYUVLuminanceSource(bytes, rowStride, height, 0, 0, width, height, false)
        return decode(image)
    }

    private fun decode(image: LuminanceSource): String? = runCatching {
        val hints = mapOf(DecodeHintType.TRY_HARDER to true)
        runCatching { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(image)), hints) }
            .getOrElse { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(image.invert())), hints) }.text
    }.getOrNull()
}
