package org.yine.browser

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.yine.browser.data.*
import org.yine.browser.engine.*

@RunWith(AndroidJUnit4::class)
class FeatureTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val browser get() = rule.runOnUiThread { ViewModelProvider(rule.activity)[Browser::class.java] }

    private fun readPage(blink: Boolean) = LocalPage().use { page ->
        val model = browser
        val original = model.tab
        val tab = rule.runOnUiThread {
            requireNotNull(model.newTab(false)).apply {
                system = blink
                model.navigate(page.base+"/article")
            }
        }
        try {
            rule.waitUntil(18000) { rule.runOnUiThread { !tab.loading && tab.title.contains("/article") } }
            rule.runOnUiThread { model.reader.open() }
            rule.waitUntil(10000) { rule.runOnUiThread { model.reader.error.isNotEmpty() || model.reader.article != null } }
            val article = requireNotNull(model.reader.article) { model.reader.error }
            assertEquals("湖畔日记",article.link.title)
            assertEquals("zh-CN",article.language)
            assertTrue(article.plainText().contains("一条小船"))
            for (token in listOf("私密","导航","隐藏","编辑器","侧栏")) assertFalse(article.plainText().contains(token))
            rule.onNodeWithText("湖畔日记").assertIsDisplayed()
            rule.onNodeWithContentDescription("保存离线正文").performClick()
            rule.waitUntil(5000) { rule.runOnUiThread { model.reader.shelf.books.any { it.source.url == article.link.url } } }
            val book = model.reader.shelf.books.first { it.source.url == article.link.url }
            rule.runOnIdle { model.home(); model.reader.open(book) }
            rule.waitUntil(5000) { rule.runOnUiThread { model.reader.article != null } }
            assertEquals(article.paragraphs,model.reader.article?.paragraphs)
            rule.onNodeWithText("离线阅读").assertIsDisplayed()
            rule.runOnUiThread { model.back(); model.reader.remove(book); model.panel=null; model.forward() }
            rule.waitUntil(5000) { rule.runOnUiThread { model.reader.shelf.books.none { it.id == book.id } } }
            rule.runOnIdle { model.navigate(page.base+"/second") }
            rule.waitUntil(10000) { rule.runOnUiThread { !tab.loading && tab.title.contains("/second") } }
            rule.waitUntil(6000) { rule.runOnUiThread { tab.journey.size>=2 } }
            rule.runOnUiThread { model.jumpTo(tab.journey.first { it.second.url.endsWith("/article") }.first) }
            rule.waitUntil(8000) { rule.runOnUiThread { tab.url.endsWith("/article") && !tab.loading } }
        } finally {
            rule.runOnUiThread {
                model.panel=null
                model.select(original)
                model.close(tab)
                model.library.history.filter { it.url.startsWith(page.base) }.forEach(model.library::forget)
                model.reader.shelf.books.filter { it.source.url.startsWith(page.base) }.forEach(model.reader::remove)
            }
        }
    }
    @Test fun geckoExtractsAndReopensOfflineText() = readPage(false)
    @Test fun blinkExtractsAndReopensOfflineText() = readPage(true)

    @Test fun novelChaptersOnBothEnginesAndLocalReopen() = LocalPage().use { page ->
        val model = browser
        val original = model.tab
        val reader = model.novel
        fun waitForReader() {
            rule.waitUntil(15000) { rule.runOnUiThread { !reader.busy } }
            assertEquals("",reader.message)
        }
        for (blink in listOf(false,true)) {
            val tab = rule.runOnUiThread {
                requireNotNull(model.newTab(false)).apply { system=blink; model.navigate(page.base+"/novel/1") }
            }
            try {
                rule.waitUntil(16000) { rule.runOnUiThread { !tab.loading && tab.title.contains("/novel/1") } }
                rule.runOnUiThread { reader.open() }
                waitForReader()
                assertEquals(listOf("傍晚的渡口。","一只白鸟停在树梢。"),reader.chapter?.article?.paragraphs)
                assertTrue(reader.available(1))
                rule.runOnUiThread { reader.add("湖畔") }
                waitForReader()
                rule.onNodeWithText("下一章").performClick()
                waitForReader()
                assertEquals("第2章",reader.chapter?.article?.link?.title)
                rule.runOnUiThread { reader.directory() }
                waitForReader()
                assertEquals(2,reader.contents.size)
                assertEquals(1,reader.currentIndex)
                val book = requireNotNull(reader.book)
                rule.runOnUiThread { model.home(); reader.open(book) }
                waitForReader()
                assertEquals("第2章",reader.chapter?.article?.link?.title)
                assertTrue(tab.home)
                rule.runOnUiThread { model.panel=null; reader.remove(book) }
                rule.waitUntil(4000) { rule.runOnUiThread { reader.shelf.books.none { it.id == book.id } } }
            } finally {
                rule.runOnUiThread {
                    model.panel=null
                    model.select(original)
                    model.close(tab)
                    reader.shelf.books.filter { it.page.url.startsWith(page.base) }.forEach(reader::remove)
                    model.library.history.filter { it.url.startsWith(page.base) }.forEach(model.library::forget)
                }
            }
        }
    }

    @Test fun organizeAndRestoreNeverPersistPrivateTabDetails() {
        val model=browser
        val original=model.tab
        val prefix="https://example.org/yine-test/"
        val oldRemember=model.library.remember
        val oldHistory=model.library.saveHistory
        try {
            rule.runOnUiThread {
                model.library.resumeTabs(true)
                model.library.saveHistory=true
                val p=requireNotNull(model.newTab(true))
                p.url=prefix+"private"; p.home=false
                model.organize(p,"private group",true)
                val blank=requireNotNull(model.newTab(false))
                model.organize(blank,"日常",true)
                model.openLater(Link("后台测试",prefix+"normal"),blank)
                val saved = model.library.workspace()
                assertTrue(saved.pages.any { it.url==prefix+"normal" })
                assertFalse(saved.pages.any { it.url==prefix+"private" })
                assertTrue(saved.options.any { it.group=="日常" && it.pinned })
                assertFalse(saved.options.any { it.group=="private group" })
                val later = model.tabs.first { it.url == prefix+"normal" }
                assertFalse(later.hasEngine)
                model.close(later)
                model.close(p)
                assertTrue(model.recent.any { it.link.url == prefix+"normal" })
                assertFalse(model.recent.any { it.link.url == prefix+"private" })
                model.close(blank)
                model.recent.removeAll { it.link.url.startsWith(prefix) }
            }
        } finally {
            rule.runOnUiThread {
                model.select(original)
                model.tabs.filter { it.url.startsWith(prefix) }.forEach(model::close)
                model.library.resumeTabs(oldRemember)
                model.library.saveHistory=oldHistory
                model.persist()
            }
        }
    }

    @Test fun bookmarksCanBeEditedAndMergedWithoutChangingHome() {
        val model=browser
        val lib=model.library
        val original=lib.pins
        val link=Link("新网址","https://example.org/yine-test/collection",folder="本地")
        rule.runOnIdle {
            assertTrue(lib.editBookmark(null,link))
            assertEquals(0,lib.mergeBookmarks(listOf(link)))
            assertTrue(lib.editBookmark(link,link.copy(title="修改后",folder="其他组")))
            assertTrue(lib.bookmarks.any { it.url==link.url && it.title=="修改后" && it.folder=="其他组" })
            assertEquals(original,lib.pins)
            lib.unbookmark(link.url)
        }
    }
}
