package org.yine.browser

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.yine.browser.data.Link
import org.yine.browser.engine.*

@RunWith(AndroidJUnit4::class)
class TabBatchTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    private val app get()=rule.runOnUiThread { ViewModelProvider(rule.activity)[Browser::class.java] }

    @Test fun distinguishPagesAndRespectPrivacyOnUndo() {
        val browser=app
        rule.runOnUiThread {
            val saved=browser.library.saveHistory
            val current=browser.tab
            val previous=browser.tabs.toList()
            val url="https://example.org/chapter?part=1"
            fun card(priv:Boolean=false,suffix:String="")=Tab(priv,Link("阅读",url+suffix))
            val a=card()
            val b=card()
            val c=card(true)
            val d=card(suffix="#part2")
            val e=card().apply {system=true}
            val f=card().apply {group="稍后阅读"}
            val g=card().apply {loading=true}
            val h=card().apply {pinned=true}
            val same=listOf(a,b,c,d,e,f,g,h)
            assertEquals(setOf(b),duplicateTabs(same,a))
            assertEquals(setOf(a,b),duplicateTabs(same,current))
            assertEquals(emptySet<Tab>(),duplicateTabs(listOf(a,c,d,e,f,g),a))
            try {
                browser.library.saveHistory=true
                browser.tabs.addAll(listOf(a,b,c,d,e,f))
                browser.panel=Panel.TABS
                browser.groupCards(setOf(a,b)," 网页 ")
                assertEquals("网页",b.group)
                browser.groupCards(setOf(a,c),"错误")
                assertEquals("",c.group)
                browser.pinCards(setOf(b),true)
                val order=browser.tabs.map { it.url }
                val undo=requireNotNull(browser.closeCards(setOf(a,b,e)))
                assertEquals(2,undo.items.size)
                assertTrue(b in browser.tabs && b.pinned && c in browser.tabs)
                assertFalse(a in browser.tabs || e in browser.tabs)
                browser.undoCloseCards(undo)
                assertEquals(order,browser.tabs.map { it.url })
                assertTrue(browser.tabs.any { it.url==url && it.system && !it.hasEngine })
                assertEquals(2,browser.tabs.count { it.group=="网页" })
                browser.undoCloseCards(undo)
                assertEquals(order,browser.tabs.map { it.url })
                assertNull(browser.closeCards(setOf(c)))
                assertFalse(c in browser.tabs)
                assertTrue(browser.recent.none { it.link.url==url })
                browser.library.saveHistory=false
                assertNull(browser.closeCards(setOf(d)))
                assertTrue(browser.recent.none { it.link.url==d.url })
            } finally {
                browser.panel=null
                browser.select(current)
                browser.tabs.filter { it !in previous }.forEach(browser::close)
                browser.recent.removeAll { it.link.url.startsWith(url) }
                browser.library.saveHistory=saved
            }
        }
    }

    @Test fun selectDuplicatesCloseAndUndoInGrid() {
        val browser=app
        val original=browser.tab
        val existing=browser.tabs.toList()
        val grid=browser.library.tabGrid
        val history=browser.library.saveHistory
        val url="https://example.org/unique-duplicate-case"
        try {
            rule.runOnUiThread {
                browser.library.tabGrid=true
                browser.library.saveHistory=true
                browser.tabs.addAll(List(2) { Tab(initial=Link("重复网页",url)).apply { group="测试分组" } })
                browser.panel=Panel.TABS
            }
            rule.onAllNodesWithText("测试分组").onFirst().performClick()
            rule.onNodeWithText("选择").performClick()
            rule.onNodeWithText("选重复页").performClick()
            rule.onNodeWithText("已选 1 项").assertIsDisplayed()
            rule.onNodeWithText("关闭所选").performClick()
            rule.onNodeWithText("确认关闭").performClick()
            rule.runOnIdle { assertEquals(1,browser.tabs.count { it.url==url }) }
            rule.onNodeWithText("撤销关闭",substring=true).performClick()
            rule.runOnIdle {
                assertEquals(2,browser.tabs.count { it.url==url })
                assertTrue(browser.tabs.filter { it.url==url }.all { !it.hasEngine && it.group=="测试分组" })
                assertSame(original,browser.tab)
            }
        } finally {
            rule.runOnUiThread {
                browser.panel=null
                browser.select(original)
                browser.tabs.filter { it !in existing }.forEach(browser::close)
                browser.recent.removeAll { it.link.url==url }
                browser.library.tabGrid=grid
                browser.library.saveHistory=history
            }
        }
    }
}
