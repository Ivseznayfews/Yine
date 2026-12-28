package org.yine.browser

import android.content.Intent
import android.graphics.Bitmap
import android.util.Base64
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.yine.browser.data.Tools
import org.yine.browser.data.Link
import org.yine.browser.engine.*
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class MediaTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val payload = "https://example.org/yine-check"
    private fun image(): ImageTarget {
        val bitmap = requireNotNull(Tools.qr(payload))
        val bytes = ByteArrayOutputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG,100,it)
            bitmap.recycle()
            it.toByteArray()
        }
        return requireNotNull(ImageTarget.from("data:image/png;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP),
            "二维码",Link("链接","https://example.org/page"), "https://example.org/"))
    }

    @Test fun cameraPaddedYPlaneDecodesBothPolarities() {
        val code = requireNotNull(Tools.qr(payload))
        val stride = code.width + 18
        val bytes = ByteArray(stride*code.height)
        for (y in 0 until code.height) for (x in 0 until code.width) {
            bytes[y*stride+x] = (code.getPixel(x,y) shr 8).toByte()
        }
        assertEquals(payload,Tools.scanFrame(bytes,code.width,code.height,stride))
        for (i in bytes.indices) bytes[i] = bytes[i].toInt().inv().toByte()
        assertEquals(payload,Tools.scanFrame(bytes,code.width,code.height,stride))
        assertNull(Tools.scanFrame(byteArrayOf(0),code.width,code.height,stride))
        code.recycle()
    }

    @Test fun imageUsesOriginalBytesAndAScopedReadOnlyShare() {
        val target = image()
        val file = Images.read(target)
        assertEquals("image/png",file.mime)
        assertEquals("二维码.png",file.name)
        assertArrayEquals(file.bytes,file.transfer(true).source.use { it.readBytes() })
        assertTrue(file.transfer(true).privateMode)
        val share = Images.share(rule.activity,file)
        val uri = requireNotNull(share.clipData?.getItemAt(0)?.uri)
        assertEquals(Intent.ACTION_SEND,share.action)
        assertEquals("image/png",share.type)
        assertTrue(share.hasExtra(Intent.EXTRA_STREAM))
        assertEquals("content",uri.scheme)
        assertEquals(rule.activity.packageName+".images",uri.authority)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, share.flags)
        assertArrayEquals(file.bytes,rule.activity.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
        assertNull(ImageTarget.from("file:///secret",null,null,""))
        assertNull(ImageTarget.from("content://private/data",null,null,""))
        assertTrue(runCatching { Images.read(ImageTarget("data:image/png;base64,QUJD","bad",null,"",null)) }.isFailure)
        rule.activity.contentResolver.delete(uri,null,null)
    }

    @Test fun imageMenuPreservesBothTargetsAndConfirmsQr() {
        val model = rule.runOnIdle { ViewModelProvider(rule.activity)[Browser::class.java] }
        val target = image()
        val before = model.tab.url
        rule.runOnIdle { model.showImage(target) }
        rule.onNodeWithText("下载图片").assertExists()
        rule.onNodeWithText("分享图片").assertExists()
        rule.onNodeWithText("图片指向的链接").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(target.link,model.contextLink)
            assertNull(model.image)
            model.showImage(target)
        }
        rule.onNodeWithText("识别图中二维码").performScrollTo().performClick()
        rule.waitUntil(5000) { rule.runOnUiThread { model.panel == Panel.QR_READ } }
        rule.onNodeWithText(payload).assertIsDisplayed()
        assertEquals(before, model.tab.url)
        rule.runOnIdle { model.panel=null; assertTrue(model.qrResult.isEmpty()) }
    }
}
