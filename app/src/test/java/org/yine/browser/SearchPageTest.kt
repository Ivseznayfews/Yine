package org.yine.browser

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.yine.browser.data.SearchBatch
import org.yine.browser.data.SearchEngine
import org.yine.browser.data.SearchPage
import org.yine.browser.engine.SearchState

class SearchPageTest {
    private val bing = SearchEngine.BING.search("你好")
    private val baidu = SearchEngine.BAIDU.search("你好")
    private val page = requireNotNull(SearchPage.parse(bing))

    @Test fun recognisesOnlyWebSearchAndDecodesOnce() {
        assertEquals("你好", page.query)
        assertEquals(SearchEngine.BING, page.engine)
        assertEquals(SearchEngine.BAIDU, SearchPage.parse(baidu)?.engine)
        assertEquals("C++ 手机", SearchPage.parse("https://m.baidu.com/from=844b/ssid=0/s?pn=10&word=C%2B%2B+%E6%89%8B%E6%9C%BA")?.query)
        assertEquals("x%23y", SearchPage.parse("https://www.bing.com:443/search?q=x%2523y")?.query)
        assertEquals(10, SearchPage.parse("https://www.bing.com/search?q=ok&first=11")?.offset)
        assertEquals(20, SearchPage.parse("https://m.baidu.com/s?word=next&pn=20")?.offset)
    }

    @Test fun rejectsLookalikesAndOtherSearchCategories() {
        listOf(null, "", "http://cn.bing.com/search?q=hi", "https://www.baidu.com@host.invalid/s?wd=hi",
            "https://evil.baidu.com/s?wd=x", "https://www.bing.com.evil.invalid/search?q=x",
            "https://cn.bing.com:8888/search?q=x", "https://www.bing.com/images/search?q=hello",
            "https://www.baidu.com/s?tn=baiduimage&wd=x", "https://www.baidu.com/",
            "https://baike.baidu.com/s?wd=test", "https://cn.bing.com/search?q=+",
            "https://m.baidu.com/s?word=%G0", "https://www.baidu.com/link?wd=foo",
            "https://www.google.com/search?q=x&udm=2", "https://duckduckgo.com/?q=x&ia=images",
            "https://google.com.fake.com/search?q=x").forEach { assertNull(it, SearchPage.parse(it)) }
    }

    private fun item(url: String, title: String = "标题") = JSONObject()
        .put("href",url).put("title",title).put("description","示例\n摘要\u202e")
    private fun batch(vararg rows: JSONObject) = JSONObject().put("url",bing).put("items", JSONArray(rows.toList()))

    @Test fun filtersPaidUrlsDangerousSchemesAndDuplicates() {
        val clean = requireNotNull(SearchBatch.read(page, batch(
            item("https://example.org/hello","你好\u202e"),
            item("https://example.org/hello#hash"), item("https://www.bing.com/aclick?x=1"),
            item("https://www.baidu.com/baidu.php?x=1"), item("https://click.baidu.com/a"),
            item("https://user:pass@www.example.org"), item("javascript:alert(1)"),
            item("intent://evil"), item("file:///data"), item(bing))))
        assertEquals(1, clean.cards.size)
        assertEquals("你好", clean.cards.single().link.title)
        assertEquals("示例 摘要", clean.cards.single().snippet)
        assertEquals("https://example.org/hello", clean.cards.single().link.url)
    }

    @Test fun validatesSnapshotShapeAndCapsEveryField() {
        assertNull(SearchBatch.read(page,JSONObject().put("url",bing)))
        assertNull(SearchBatch.read(page,batch(*Array(31) { item("https://example.org/$it") })))
        val card = item("https://example.org","x".repeat(512)).put("description","y".repeat(1000))
        val data = batch(card,item("https://example.org/"+"x".repeat(4097)))
        val result = requireNotNull(SearchBatch.read(page,data)).cards.single()
        assertEquals(140,result.link.title.length)
        assertEquals(320,result.snippet.length)
    }

    @Test fun nextPageNeverFollowsAnArbitraryNavigationLink() {
        val data = batch(item("https://example.org")).put("next",bing+"&first=8&private=discard")
        val next = requireNotNull(SearchBatch.read(page,data)?.next)
        assertEquals(7,next)
        assertEquals(bing + "&first=8",page.pageUrl(next))
        data.put("next","https://evil.invalid/login")
        assertEquals(10,SearchBatch.read(page,data)?.next)
        data.put("next",SearchEngine.BING.search("其他词")+"&first=8")
        assertEquals(10,SearchBatch.read(page,data)?.next)
        assertEquals(baidu+"&pn=10",SearchPage.parse(baidu)?.pageUrl(10))
    }

    @Test fun bingMobilePagerPreservesFiveResultChunksAndLocale() {
        val data = batch(item("https://example.org")).put("chunk", 5)
        val first = requireNotNull(SearchBatch.read(page, data))
        assertEquals(5, first.next)
        assertEquals(bing + "&first=6", page.pageUrl(requireNotNull(first.next)))
        val second = page.copy(offset = 5)
        val following = requireNotNull(SearchBatch.read(second, data.put("url",page.pageUrl(5))))
        assertEquals(0, following.previous)
        assertEquals(10, following.next)
        assertEquals("https://www.bing.com/search?q=hello&first=6",
            SearchPage.parse("https://www.bing.com/search?q=hello&campaign=discard")?.pageUrl(5))
        assertEquals("https://m.baidu.com/s?word=C%2B%2B&pn=10",
            SearchPage.parse("https://m.baidu.com/s?word=C%2B%2B")?.pageUrl(10))
    }

    @Test fun tabSwitchesAndReloadsCannotDisplayStaleResults() {
        val state = SearchState()
        val snapshot = batch(item("https://example.org"))
        state.begin(bing,true)
        state.receive(snapshot)
        assertTrue(state.showing)
        assertEquals(1,state.batch?.cards?.size)
        state.displayWeb(true)
        assertFalse(state.showing)
        state.begin(baidu,true)
        state.receive(snapshot)
        assertNull(state.batch)
        assertTrue(state.showing)
        state.begin(bing,true)
        state.receive(snapshot)
        state.begin(bing,true,refresh=true)
        assertNull(state.batch)
        state.begin(bing,false)
        assertFalse(state.showing)
        state.receive(snapshot)
        assertNull(state.batch)
    }

    @Test fun unrecognisedOrChallengePagesStayCoveredUntilExplicitChoice() {
        val state = SearchState()
        state.begin(bing,true)
        state.receive(batch().put("verification",true))
        assertTrue(state.showing)
        assertTrue(state.batch?.verification == true)
        state.displayWeb(true)
        assertFalse(state.showing)
        state.displayWeb(false)
        assertTrue(state.showing)
        state.begin("https://example.org/",true)
        assertNull(state.batch)
        assertFalse(state.showing)
    }

    @Test fun eachProviderHasANativeWebPageAndItsOwnPagingFormat() {
        for (provider in SearchEngine.entries) {
            val p = requireNotNull(SearchPage.parse(provider.search("伊涅 C++")))
            assertEquals(provider,p.engine)
            assertEquals(p.copy(offset = 20), SearchPage.parse(p.pageUrl(20)))
        }
        assertNull(SearchPage.parse("https://www.google.com/maps?q=上海"))
        assertNull(SearchPage.parse("https://www.google.com/search?tbm=isch&q=test"))
        assertNull(SearchPage.parse("https://duckduckgo.com/?q=abc&iax=videos"))
    }

    @Test fun mapAndAnswerRequireBingAndValidatedFirstPartyMapImages() {
        val base = "https://www.bing.com/maps/geoplat/REST/v1/Imagery/Map/RoadVibrant/31.23,121.49/14"
        val payload = batch().put("map",JSONObject().put("image",base))
            .put("answer",JSONObject().put("text","原生总结\n第二段是摘要内容")
                .put("sources",JSONArray().put(JSONObject().put("url","javascript:bad()").put("title","来源"))))
        val result = requireNotNull(SearchBatch.read(page,payload))
        assertTrue(result.hasContent)
        assertTrue(result.map!!.url.contains("cp=31.23~121.49"))
        assertEquals("",result.answer!!.sources.single().url)
        assertTrue(result.answer.text.contains("\n"))
        for (src in listOf(base.replace("https","http"),base.replace("bing.com","bing.com.evil.invalid"),
            "https://www.bing.com/aclick?ad=123",base.replace("bing.com","bing.com:8080"),
            "$base/../other", "$base/%2e%2e/other", "https://www.bing.com/maps/api/staticmap-fake")) {
            payload.put("map",JSONObject().put("image",src))
            assertNull(SearchBatch.read(page,payload)?.map)
        }
        payload.put("url",baidu).put("map",JSONObject().put("image",base))
        assertFalse(requireNotNull(SearchBatch.read(requireNotNull(SearchPage.parse(baidu)),payload)).hasContent)
    }

    @Test fun mergePagesWithoutOverwritingFirstOrRepeatingResults() {
        val state = SearchState()
        state.begin(bing,true)
        val first = batch(*Array(9) { item("https://example.org/$it") }).put("next",page.pageUrl(10))
            .put("answer", JSONObject().put("text","测试第一屏的必应原生摘要"))
            .put("map", JSONObject().put("image","https://www.bing.com/maps/api/staticmap?q=test"))
        assertTrue(state.receive(first))
        val next = page.copy(offset=10)
        val extra = batch(*Array(12) { item("https://example.org/${it + 8}") })
            .put("url",page.pageUrl(10)).put("next",page.pageUrl(20))
        val response = requireNotNull(SearchBatch.read(next,extra))
        assertFalse(state.append(next.copy(query="wrong"),response))
        assertTrue(state.append(next,response))
        assertFalse(state.append(next,response))
        assertTrue(state.receive(first))
        assertEquals(20,state.batch?.cards?.size)
        assertEquals("测试第一屏的必应原生摘要",state.batch?.answer?.text)
        assertNotNull(state.batch?.map)
        assertEquals(20,state.batch?.next)
        state.begin(page.pageUrl(20),true)
        state.receive(first.put("url",page.pageUrl(20)))
        assertEquals(0,state.batch?.previous)
        state.begin(baidu,true)
        assertNull(state.batch)
    }

    @Test fun lateChallengeRemovesExtraRowsAndPreventsMoreRequests() {
        val state = SearchState()
        state.begin(bing,true)
        val initial = batch(item("https://example.org/1"))
        state.receive(initial)
        val request = page.copy(offset=10)
        val next = batch(item("https://example.org/2")).put("url", request.pageUrl(10))
        val more = requireNotNull(SearchBatch.read(request, next))
        assertTrue(state.append(request,more))
        state.receive(initial.put("verification",true))
        assertFalse(requireNotNull(state.batch).hasContent)
        assertNull(state.batch?.next)
        assertFalse(state.append(request,more))
    }
}
