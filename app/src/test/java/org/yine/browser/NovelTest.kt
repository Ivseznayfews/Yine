package org.yine.browser

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.yine.browser.data.*
import java.nio.charset.Charset

class NovelTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun chineseNovelsRetainTextAndChaptersAcrossEncodings() {
        val content = "第一章 清晨\r\n从前有一座山。\r\n第二章 晚风\n故事讲完了。"
        for (encoding in listOf("UTF-8","GB18030","UTF-16")) {
            val file = temp.newFile()
            val titles = NovelText.archive(content.toByteArray(Charset.forName(encoding)).inputStream(),file)
            assertEquals(listOf("第一章 清晨","第二章 晚风"),titles)
            val page = NovelText.chapter(file,"风",1)
            assertEquals("第二章 晚风",page.article.link.title)
            assertEquals(listOf("故事讲完了。"),page.article.paragraphs)
        }
    }
    @Test fun undividedTextHasBoundedSectionsWithNoMissingContent() {
        val file = temp.newFile()
        val body = "小说正文".repeat(20000)
        val titles = NovelText.archive(body.byteInputStream(),file)
        assertTrue(titles.size>1)
        val text = titles.indices.joinToString("") { NovelText.chapter(file,"短篇",it).article.paragraphs.joinToString("") }
        assertEquals(body,text)
        assertThrows(IllegalArgumentException::class.java) { NovelText.archive("a\u0000b".byteInputStream(),file) }
        assertFalse(file.exists())
    }
    @Test fun chapterLinksStayWithinTheOriginalSite() {
        val source = Link("第一章","https://example.org/book/1")
        val page = Chapter(Article(source,listOf("章节内容")),"新书",
            previous="javascript:void(0)",next="https://example.org:444/book/2",indexUrl="https://example.org/book",
            contents=listOf(source,Link("广告","https://other.example.org/"),Link("不同协议","http://example.org/")))
        val parsed = requireNotNull(Chapter.parse(page.encode(),source))
        assertNull(parsed.previous)
        assertNull(parsed.next)
        assertEquals("https://example.org/book",parsed.indexUrl)
        assertEquals(listOf(source.url),parsed.contents.map { it.url })
        assertNull(Chapter.parse(page.encode(),source.copy(url="https://example.org/book/2")))
        assertTrue(Address.sameOrigin(source.url,"https://example.org:443/"))
        val raw = JSONObject(page.encode()).put("paragraphs",org.json.JSONArray())
        assertTrue(Chapter.parse(raw.toString(),source)?.directory == true)
    }
}
