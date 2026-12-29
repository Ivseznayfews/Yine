package org.yine.browser

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.yine.browser.data.*

class CollectionLogicTest {
    private val link = Link("旅行 & 笔记 <首页>", "https://example.org/?a=1&b=2",folder="阅读 & 旅行")
    @Test fun htmlMigrationRoundTripsAndEscapesText() {
        val links = listOf(link,Link("书签二","https://test.example.org"),Link("第三个","https://example.org/3",folder="园艺"))
        val bytes = BookmarkFiles.export(links)
        assertFalse(bytes.toString(Charsets.UTF_8).contains("<首页>"))
        assertEquals(links,BookmarkFiles.read(bytes.inputStream()))
        assertEquals(links,LibraryFormat.decode(LibraryFormat.encode(links),5))
    }
    @Test fun browserBookmarksAreInertAndDeduplicated() {
        val html = """<!DOCTYPE NETSCAPE-Bookmark-file-1><DL><p>
        <DT><H3>外层</H3><DL><p><DT><H3>内层</H3><DL><p>
        <DT><A HREF="https://example.org/hello?a=1&amp;b=3" ICON="data:image/png,ab">网站</A>
        <DT><A HREF="javascript:void(0)">排除</A>
        <DT><A HREF="https://example.org/hello?a=1&amp;b=3">重复</A>
        <DT><A HREF="file:///sdcard/">本地</A></DL></DL></DL>"""
        val row = BookmarkFiles.read(html.byteInputStream()).single()
        assertEquals("网站",row.title)
        assertEquals("内层",row.folder)
        assertEquals("https://example.org/hello?a=1&b=3",row.url)
    }
    @Test fun articleReaderChecksDocumentOriginAndSize() {
        val body = Article(link,listOf("第一段","第二段"),"zh")
        val encoded = body.encode()
        assertEquals(body.paragraphs,Article.parse(encoded,link)?.paragraphs)
        assertNull(Article.parse(encoded,link.copy(url="https://example.org/?a=1&b=3")))
        assertNull(Article.parse(encoded,link.copy(url="https://example.net/")))
        assertNull(Article.parse("null",link))
        assertNull(Article.parse(JSONObject(encoded).put("paragraphs",JSONArray().put("a".repeat(2401))).toString(),link))
        assertNull(Article.parse(JSONObject(encoded).put("paragraphs",JSONArray()).toString(),link))
        assertTrue(body.plainText().contains(link.url))
    }
    @Test fun olderBookmarksAndWorkspaceSurviveUpgrade() {
        val raw = """[{"title":"旧书签","url":"https://example.org/","time":2345}]"""
        assertEquals(Link("旧书签","https://example.org/",2345),LibraryFormat.decode(raw,500).single())
        assertEquals(0L, Period.HOUR.from(3600000))
        assertEquals(0L, Period.WEEK.from(7L*86400000))
        assertEquals(0L, Period.MONTH.from(30L*86400000))
    }
}
