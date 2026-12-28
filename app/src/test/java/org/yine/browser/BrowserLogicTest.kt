package org.yine.browser

import org.junit.Assert.*
import org.junit.Test
import org.yine.browser.data.*
import org.yine.browser.engine.fileName

class BrowserLogicTest {
    private val example = Link("示例", "https://example.org/", 100L)

    @Test fun normalizesHostsAndPreservesEscapes() {
        assertEquals("https://example.org/path?a=1%20b#part", Address.web(" Example.ORG/path?a=1%20b#part "))
        assertEquals("http://localhost:8787", Address.web("http://localhost:8787"))
        assertEquals("https://127.0.0.1:8080/a", Address.web("127.0.0.1:8080/a"))
        assertEquals("https://[::1]:8080", Address.web("[::1]:8080"))
    }

    @Test fun internationalHostsAndPaths() {
        assertEquals("https://xn--fsqu00a.xn--0zwm56d/%E4%BC%8A", Address.web("例子.测试/伊"))
        assertEquals("xn--fsqu00a.xn--0zwm56d", Address.originLabel(Address.web("例子.测试")!!))
    }

    @Test fun shortcutsEmptyOnFirstLaunchAndAfterLastRemoval() {
        assertTrue(LibraryFormat.decode(null, LibraryFormat.MAX_PINS).isEmpty())
        assertTrue(LibraryFormat.decode(LibraryFormat.encode(emptyList()), LibraryFormat.MAX_PINS).isEmpty())
        assertTrue(LibraryFormat.decode("bad data", LibraryFormat.MAX_PINS).isEmpty())
    }

    @Test fun preventsExternalSchemeExecution() {
        listOf("javascript:alert(1)", "file:///data", "intent://a", "data:text/html,hello", "about:config",
            "content://downloads", "https://a@b.com", "https://a.com\\@evil.net", "https://a.com:65536").forEach {
            assertNull(it, Address.resolve(it, SearchEngine.BING))
            assertNull(it, Address.external(it))
        }
        assertNull(Address.external("example.org"))
        assertNull(Address.external("https://host.example/\u202Eabc"))
        assertNull(Address.web("127.0.0.066"))
    }

    @Test fun keywordsAreEncodedForChosenEngine() {
        assertEquals("https://www.google.com/search?q=a%2Bb+%26+c", Address.resolve("a+b & c", SearchEngine.GOOGLE))
        assertEquals("https://cn.bing.com/search?q=%E4%BC%8A%E6%B6%85", Address.resolve("伊涅", SearchEngine.BING))
        assertNull(Address.resolve(" ", SearchEngine.BING))
    }

    @Test fun stripsTrackingParametersOnly() {
        val input = "https://example.com/a?q=a%2Fb&utm_source=x&si=keep&fbclid=12&p=2#top"
        assertEquals("https://example.com/a?q=a%2Fb&si=keep&p=2#top", Tools.clean(input))
        assertEquals("https://example.org/a#b", Tools.clean("example.org/a?UTM_campaign=x#b"))
        assertNull(Tools.clean("javascript:alert(0)"))
    }

    @Test fun historyIsOrderedAndBounded() {
        val next = Link("下一页", "https://example.org/next")
        val newest = Link("新标题", example.url)
        val items = LibraryFormat.prepend(listOf(next, example), newest, 2)
        assertEquals(listOf(newest, next), items)
        assertEquals(listOf(next), LibraryFormat.prepend(items, next, 1))
    }

    @Test fun sessionsNeverPersistPrivateLinks() {
        val secret = Link("隐私", "https://example.org/private")
        val two = Link("", "")
        val state = LibraryFormat.restore(listOf(secret to true, example to false, secret to true, two to false), 3)
        assertEquals(listOf(example, two), state.pages)
        assertEquals(1, state.selected)
        val json = LibraryFormat.encode(state.pages)
        assertFalse(json.contains("private"))
        assertEquals(state.pages, LibraryFormat.decode(json, 16, true))
        assertTrue(LibraryFormat.restore(listOf(secret to true), 0).pages.isEmpty())
    }

    @Test fun validatesSavedLinksAndCapsStorage() {
        val list = listOf(Link("拒绝", "file:///secret"), example, example)
        assertEquals(listOf(example), LibraryFormat.decode(LibraryFormat.encode(list), 2))
    }

    @Test fun filenamesAreBoundedAndNoPathIsAccepted() {
        assertEquals("伊涅下载", fileName("..."))
        assertFalse(fileName("../assets/abc\u202E").contains('/'))
        assertEquals(110, fileName("a".repeat(200)).length)
    }
}
