package org.yine.browser

import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.yine.browser.data.Library
import org.yine.browser.data.Tools
import org.yine.browser.data.SearchEngine
import org.json.JSONArray
import org.json.JSONObject
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel
import org.yine.browser.engine.SearchState
import org.yine.browser.engine.downloadName

@RunWith(AndroidJUnit4::class)
class YineTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val browser get() = ViewModelProvider(rule.activity)[Browser::class.java]

    @Test fun privateTabNeverChangesEngineOrWorkspace() {
        rule.runOnIdle {
            val model = browser
            val original = model.tab
            val privateTab = requireNotNull(model.newTab(true))
            assertTrue(model.tab.privateMode)
            model.switchEngine(true)
            assertFalse(model.tab.system)
            model.persist()
            assertEquals(model.tabs.count { !it.privateMode }, model.library.workspace().pages.size)
            model.close(privateTab)
            model.select(original)
        }
    }

    @Test fun vaultStartsLockedAndPreventsScreenshots() {
        rule.runOnIdle { browser.panel = Panel.VAULT }
        rule.onNodeWithText("仅在这台设备上保存").assertExists()
        rule.runOnIdle {
            assertTrue(rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        }
        rule.onNodeWithContentDescription("退出密码保管器").performClick()
        rule.runOnIdle { assertNull(browser.panel) }
    }

    @Test fun pagesCannotPresentDownloadsOrWindowsOverVault() {
        rule.runOnIdle {
            val model = browser
            val original = model.tab
            val page = requireNotNull(model.newTab(false))
            page.url = "https://example.invalid/"
            page.home = false
            assertTrue(model.pageCanPrompt(page))
            assertFalse(model.pageCanPrompt(original))
            model.panel = Panel.VAULT
            assertFalse(model.pageCanPrompt(page))
            assertNull(model.newWindow(page, page.url))
            model.requestWebDownload(page.url, null, null, "text/plain")
            assertNull(model.download)
            assertEquals(Panel.VAULT, model.panel)
            model.close(page)
        }
    }

    @Test fun genericDownloadsKeepTheirRealExtension() {
        val name = downloadName("https://example.invalid/download",
            "attachment; filename=\"yine-test.txt\"", "application/octet-stream")
        assertEquals("yine-test.txt", name)
    }

    @Test fun webResultsAreDefaultAndExplicitChoicesSurviveRestart() {
        val app=rule.activity.applicationContext
        val name="search_preference_test"
        val context=object : ContextWrapper(app) {
            override fun getSharedPreferences(key: String, mode: Int) =
                app.getSharedPreferences(name,Context.MODE_PRIVATE)
        }
        app.deleteSharedPreferences(name)
        try {
            val fresh=Library(context)
            assertFalse(fresh.nativeSearch)
            val state=SearchState()
            for (engine in SearchEngine.entries) {
                state.begin(engine.search("local-fixture"),fresh.nativeSearch)
                assertFalse(state.showing)
                assertNull(state.page)
            }
            fresh.preferNativeSearch(true)
            val enabled=Library(context)
            assertTrue(enabled.nativeSearch)
            state.begin(SearchEngine.BING.search("local-fixture"),enabled.nativeSearch)
            assertTrue(state.showing)
            enabled.preferNativeSearch(false)
            assertFalse(Library(context).nativeSearch)
        } finally { app.deleteSharedPreferences(name) }
    }

    @Test fun transientBingHistoryEntryDoesNotDiscardTheNewResults() {
        val model = rule.runOnIdle { browser }
        val original = model.tab
        val native = model.library.nativeSearch
        val url = SearchEngine.BING.search("local-fixture")
        val tab = rule.runOnIdle { requireNotNull(model.newTab(false)) }
        try {
            rule.runOnUiThread {
                model.library.preferNativeSearch(true)
                model.pageLocation(tab, url)
                val row = JSONObject().put("title","搜索结果").put("href","https://example.invalid/")
                assertTrue(tab.search.receive(JSONObject().put("url",url).put("items", JSONArray().put(row))))
                model.pageLocation(tab,"https://cn.bing.com/")
                model.pageLocation(tab,url)
                assertEquals(1,tab.search.batch?.cards?.size)
            }
            android.os.SystemClock.sleep(300)
            rule.runOnUiThread {
                assertEquals(1,tab.search.batch?.cards?.size)
                model.pageLocation(tab,SearchEngine.BING.search("changed"))
                assertNull(tab.search.batch)
                model.pageLocation(tab,"https://cn.bing.com/")
            }
            rule.waitUntil(3000) { rule.runOnUiThread { !tab.search.showing } }
        } finally {
            rule.runOnUiThread {
                model.library.preferNativeSearch(native)
                model.select(original)
                model.close(tab)
            }
        }
    }

    @Test fun opensSearchAndReturnsWithoutSubmitting() {
        rule.runOnIdle { browser.search("") }
        rule.onNodeWithContentDescription("地址或搜索词").performTextInput("伊涅 Browser")
        rule.onNodeWithText("取消").performClick()
        rule.runOnIdle { assertNull(browser.panel) }
    }

    @Test fun generatesLocalQr() {
        val code = requireNotNull(Tools.qr("本地测试 / Yine"))
        assertEquals(720, code.width)
        assertEquals(720, code.height)
        code.recycle()
    }

    @Test fun menuAndEngineSelectorAreReachable() {
        rule.onNodeWithContentDescription("主菜单").performClick()
        rule.onNodeWithText("切换内核").performScrollTo().performClick()
        rule.onNodeWithText("GeckoView  ·  默认").assertExists()
        rule.onNodeWithContentDescription("关闭面板").performClick()
    }
}
