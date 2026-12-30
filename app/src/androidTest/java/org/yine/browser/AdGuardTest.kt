package org.yine.browser

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.yine.browser.data.AdFilters
import org.yine.browser.engine.*

@RunWith(AndroidJUnit4::class)
class AdGuardTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    private val model get() = rule.runOnUiThread { ViewModelProvider(rule.activity)[Browser::class.java] }

    private fun waitTitle(tab: Tab, expected: String) {
        try { rule.waitUntil(12000) { rule.runOnUiThread { tab.title==expected || tab.error!=null } } }
        finally { assertEquals("system=${tab.system}, error=${tab.error}",expected,tab.title) }
    }
    private fun exercise(blink: Boolean) = LocalPage().use { server ->
        val browser=model
        val selected=browser.tab
        val shield=browser.shield
        val host="127.0.0.1"
        val oldMode=shield.mode(host)
        val oldEnabled=shield.enabled
        val wasActive=host !in shield.exceptions
        val oldRules=shield.personal
        val url=server.base+"/filtered"
        val tab=rule.runOnUiThread {
            shield.setGlobal(true)
            shield.setSite(host,true)
            shield.setMode(host,true)
            shield.replaceRules(AdFilters.parse("||127.0.0.1/static/").filters)
            requireNotNull(browser.newTab(false)).apply { system=blink; browser.navigate(server.base+"/overlay") }
        }
        try {
            waitTitle(tab,"dismissed-scrollable")
            val feed=server.base+"/feed"
            rule.runOnUiThread { browser.navigate(feed) }
            waitTitle(tab,"HVVHVV-recycled")
            val totals=rule.runOnUiThread { rule.activity.lifecycleScope.async { browser.inspector.report(tab,feed) } }
            assertEquals(2,runBlocking { totals.await() }.feed)
            rule.runOnUiThread { browser.navigate(url) }
            waitTitle(tab,"blocked-blocked-HVVVVV-done")
            assertEquals(blink,tab.system)
            assertEquals(0,server.ads.get())
            val result=rule.runOnUiThread { rule.activity.lifecycleScope.async { browser.inspector.report(tab,url) } }
            val report=runBlocking { result.await() }
            assertTrue("Expected two filtered requests, got $report",report.total>=2)
            assertTrue("Missing personal match $report",report.rows.any { it.host==host && it.personal>=1 })
            assertTrue("Expected a hidden overlay, got $report",report.hidden>=1)
            rule.runOnIdle { browser.panel=Panel.PICK_ELEMENT }
            rule.onNodeWithContentDescription("点选要屏蔽的网页元素").performTouchInput {
                click(Offset(width*.4f,height*.27f))
            }
            rule.waitUntil(6500) { rule.onAllNodesWithText("确认屏蔽").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("#test-link").assertExists()
            rule.onNodeWithText("确认屏蔽").performClick()
            waitTitle(tab,"blocked-blocked-HVVVVH-done")
            assertEquals(url,tab.url)
            assertTrue("127.0.0.1###test-link" in shield.personal.lines)
            rule.runOnIdle {
                tab.title=""
                shield.adjustRule("@@||127.0.0.1/static/",true)
                browser.filtersChanged()
            }
            waitTitle(tab,"blocked-ok-HVVVVH-done")
            rule.runOnIdle { shield.setMode(host,false); browser.filtersChanged() }
            waitTitle(tab,"blocked-ok-VVVVVH-done")
            rule.runOnIdle { shield.setSite(host,false); browser.filtersChanged() }
            waitTitle(tab,"ok-ok-VVVVVV-done")
            assertEquals(1,server.ads.get())
        } finally {
            rule.runOnUiThread {
                browser.panel=null
                shield.replaceRules(oldRules)
                shield.setSite(host,wasActive)
                shield.setMode(host,oldMode)
                shield.setGlobal(oldEnabled)
                browser.select(selected)
                browser.close(tab)
                browser.library.history.filter { it.url.startsWith(server.base) }.forEach(browser.library::forget)
            }
        }
    }
    @Test fun webViewNetworkOverlayPickerAndExceptions() = exercise(true)
    @Test fun geckoNetworkOverlayPickerAndExceptions() = exercise(false)

    @Test fun noPersonalRulesInPrivateBrowsingAndNoUnrestrictedNavigationBlock() {
        val browser=model
        val original=browser.tab
        val shield=browser.shield
        val saved=shield.personal
        val before=shield.enabled
        val mode=shield.mode("site.example.org")
        try {
            rule.runOnUiThread {
                val tab=requireNotNull(browser.newTab(true))
                tab.home=false
                tab.url="https://site.example.org/story"
                shield.setGlobal(true)
                shield.setMode("site.example.org",true)
                shield.replaceRules(AdFilters.parse("ads.example.net\n"+AdFilters.siteAllow("site.example.org","images.ads.example.net")).filters)
                assertTrue(shield.unwanted(tab.url,"https://ads.example.net/",true))
                assertFalse(shield.unwanted(tab.url,"https://images.ads.example.net/",true))
                assertFalse(shield.unwanted(tab.url,"https://site.example.org/ads/",false))
                assertFalse(browser.inspector.supported(tab))
                browser.close(tab)
            }
        } finally {
            rule.runOnUiThread {
                shield.replaceRules(saved)
                shield.setMode("site.example.org",mode)
                shield.setGlobal(before)
                browser.select(original)
            }
        }
    }
}
