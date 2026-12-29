package org.yine.browser

import android.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.yine.browser.engine.*

@RunWith(AndroidJUnit4::class)
class PreviewTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    private val browser get()=rule.runOnUiThread { ViewModelProvider(rule.activity)[Browser::class.java] }

    @Test fun realThumbnailsAreDistinctAndCardSwitchingWorks() = LocalPage().use { server ->
        val model=browser
        val original=model.tab
        val previous=model.library.tabGrid
        val enabled=model.library.tabPreviews
        val added=mutableListOf<Tab>()
        fun open(path:String,blink:Boolean,privateMode:Boolean=false):Tab {
            val tab=rule.runOnUiThread {
                val t=requireNotNull(model.newTab(privateMode))
                added.add(t)
                t.system=blink
                model.navigate(server.base+path)
                t
            }
            rule.waitUntil(14000) { rule.runOnUiThread { tab.title.endsWith(path) && !tab.loading } }
            return tab
        }
        fun ready(tab: Tab):Int {
            rule.waitUntil(9500) { rule.runOnUiThread { tab.preview!=null } }
            val image=requireNotNull(tab.preview)
            assertEquals(360,image.width)
            return image.getPixel(150,170)
        }
        try {
            rule.runOnIdle {model.library.tabGrid=true; model.library.tabPreviews=true}
            val blue=open("/blue",false)
            val pixel=ready(blue)
            assertTrue("Gecko color $pixel",Color.blue(pixel)>Color.red(pixel)+50)
            val gold=open("/gold",true)
            val alt=ready(gold)
            assertTrue("Blink color $alt",Color.red(alt)>Color.blue(alt)+50)
            rule.onNodeWithContentDescription("标签页").performClick()
            rule.waitUntil(4000) {rule.runOnUiThread { model.panel==Panel.TABS } }
            rule.onNodeWithContentDescription("网页缩略图 · 本地 /gold").assertIsDisplayed()
            rule.onNodeWithContentDescription("切换列表视图").performClick()
            rule.onNodeWithContentDescription("网页缩略图 · 本地 /gold").assertDoesNotExist()
            rule.onNodeWithContentDescription("切换卡片视图").performClick()
            rule.onNodeWithContentDescription("网页缩略图 · 本地 /blue").performClick()
            rule.runOnIdle {assertSame(blue,model.tab); assertNull(model.panel)}
            val privateTab=open("/blue",false,true)
            rule.onNodeWithContentDescription("标签页").performClick()
            rule.waitUntil(4000) { rule.runOnUiThread { model.panel==Panel.TABS } }
            rule.onAllNodesWithText("无痕 · 不生成预览").onFirst().assertExists()
            rule.runOnIdle { assertNull(privateTab.preview); model.panel=null; model.close(privateTab) }
            val sensitive=open("/login",true)
            rule.onNodeWithContentDescription("标签页").performClick()
            rule.waitUntil(4000) { rule.runOnUiThread { model.panel==Panel.TABS } }
            rule.runOnIdle { assertNull(sensitive.preview); model.panel=null; model.select(gold); model.navigate(server.base+"/login") }
            rule.waitUntil(7000) { rule.runOnUiThread { !gold.loading && gold.title.endsWith("/login") } }
            assertNull(gold.preview)
        } finally {
            rule.runOnUiThread {
                model.panel=null
                model.select(original)
                added.filter { it in model.tabs }.forEach(model::close)
                model.library.tabGrid=previous
                model.library.tabPreviews=enabled
                model.library.history.filter { it.url.startsWith(server.base) }.forEach(model.library::forget)
            }
        }
    }
}
