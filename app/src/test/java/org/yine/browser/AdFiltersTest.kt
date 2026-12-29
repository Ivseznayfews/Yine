package org.yine.browser

import java.io.File
import java.net.URI
import org.junit.Assert.*
import org.junit.Test
import org.yine.browser.data.AdFilters
import org.yine.browser.data.AdFilters.Decision.*
import org.yine.browser.engine.LocalRules
import org.yine.browser.engine.PickedElement
import org.yine.browser.engine.SpecialRules
import org.json.JSONArray
import org.json.JSONObject

class AdFiltersTest {
    private val root=File("src/main/assets/blocker")
    @Test fun pathsAllowExceptionsAndSiteScopeAreExact() {
        val user = AdFilters.parse(listOf("ads.example.org","*.ADS.example.org.",
            "||static.example.org/banner/","||media.example.org^\$domain=site.example.org",
            "@@||ads.example.org/static/","0.0.0.0 point.example.org # title",
            AdFilters.siteAllow("site.example.org","ads.example.org")).joinToString("\n"))
        val rules=user.filters
        assertEquals(0,user.skipped)
        assertEquals(1,user.duplicate)
        assertEquals(2,rules.allowedCount)
        assertEquals(4,rules.blockedCount)
        assertEquals(DENY,rules.decision("other.ads.example.org.","/data.js","news.example.org"))
        assertEquals(ALLOW,rules.decision("ads.example.org","/STATIC/m.js","news.example.org"))
        assertEquals(ALLOW,rules.decision("ads.example.org","/data.js","site.example.org"))
        assertEquals(DENY,rules.decision("ads.example.org","/data.js","different.site.example.org"))
        assertEquals(DEFAULT,rules.decision("ads.example.org.mysite.org","/data.js","news.example.org"))
        assertEquals(DENY,rules.decision("static.example.org","/banner/test","site.example.org"))
        assertEquals(DEFAULT,rules.decision("static.example.org","/banner-other/test","site.example.org"))
        assertEquals(DENY,rules.decision("media.example.org","/test","site.example.org"))
        assertEquals(DEFAULT,rules.decision("media.example.org","/test","other.example.org"))
        assertEquals(DENY,rules.decision("point.example.org","/index",""))
        assertEquals(rules.lines,AdFilters.read(rules.text().byteInputStream()).filters.lines)
        val wire=rules.wire().getJSONObject("net").getJSONArray("ads.example.org")
        assertEquals(3,wire.length())
    }

    @Test fun rejectActiveContentAndNeverApplyUnsupportedRestrictionsGlobally() {
        val invalid = listOf("||example.org^\$script","||bad.example.org^\$domain=a.org|b.org","||example.org^*",
            "foo#@#.ad","##.ad","example.org##body","example.org##html","example.org##form",
            "example.org##.box{background:url(x)}","example.org##.x,body","example.org##:has(input)","example.org##+js(x)",
            "example.org##.a > div", "app://host.example","https://example.org/banner","javascript:alert()","@bad")
        val parsed=AdFilters.parse(invalid.joinToString("\n"))
        assertEquals(invalid.size,parsed.skipped)
        assertEquals(0,parsed.filters.size)
        assertThrows(IllegalArgumentException::class.java) { AdFilters.read(ByteArray(AdFilters.MAX_TEXT+1).inputStream()) }
        assertThrows(IllegalArgumentException::class.java) {
            AdFilters.parse((0..AdFilters.MAX_RULES).joinToString("\n") { "data$it.example.org" })
        }
    }

    @Test fun elementRulesAreLimitedAndMustOverlapTheActualTap() {
        val inputs=listOf("site.example.org##.sponsor","site.example.org###topAd","例子.测试##div.red.sale",
            "site.example.org##body>div:nth-of-type(1)>a:nth-of-type(2)")
        val parsed=AdFilters.parse(inputs.joinToString("\n"))
        assertEquals(0,parsed.skipped)
        assertEquals(4,parsed.filters.elementCount)
        assertEquals(listOf("div.red.sale"),parsed.filters.elements["xn--fsqu00a.xn--0zwm56d"])
        fun row(s: String,l: Float)=JSONObject().put("selector",s).put("rect",JSONArray(listOf(l,.1,.7,.8)))
        val data=JSONObject().put("list",JSONArray().put(row("body",0f)).put(row("#close",.6f))
            .put(row("#video",.1f)).put(row("#modal",-2f)).put(row("#x,div",.1f)))
        assertEquals("#video",PickedElement.decode(data,.5f,.5f).single().selector)
        assertThrows(IllegalArgumentException::class.java) {
            AdFilters.parse((0..AdFilters.MAX_SITE_ELEMENTS).joinToString("\n") { "site.example.org##.slot$it" })
        }
    }

    @Test fun scopedAndTypedRulesRespectEveryCondition() {
        val extra=SpecialRules("""{"network":{"cdn.example.org":[[0,"/promo/",1,["script"],["site.example"],["keep.site.example"]],[1,"/promo/good",0,[],[],[]]]},
            "windows":{"promo.example.org":[[0,"",0,["popup"],[],[]]],"jump.example.org":[[0,"",1,["document"],[],[]]]},
            "genericExceptions":["safe.example.org"],"count":4}""")
        assertEquals(DENY,extra.decision("cdn.example.org","/promo/x","site.example","script"))
        assertEquals(ALLOW,extra.decision("cdn.example.org","/promo/good","site.example","script"))
        assertEquals(DEFAULT,extra.decision("cdn.example.org","/promo/x","keep.site.example","script"))
        assertEquals(DEFAULT,extra.decision("cdn.example.org","/promo/x","site.example","image"))
        assertEquals(DEFAULT,extra.decision("cdn.example.org","/promo/x","site.example",""))
        assertEquals(DEFAULT,extra.decision("cdn.example.org","/promo/x","othersite.example","script"))
        assertEquals(DENY,extra.decision("promo.example.org","/","site.example","popup"))
        assertEquals(DEFAULT,extra.decision("promo.example.org","/","site.example","document"))
        assertEquals(DEFAULT,extra.decision("promo.example.org","/","site.example","script"))
        assertEquals(DENY,extra.decision("jump.example.org","/","site.example","document"))
        assertFalse(extra.hideGeneric("sub.safe.example.org"))
        assertTrue(extra.hideGeneric("safesafe.example.org"))
        assertEquals("script",SpecialRules.resourceType(mapOf("sec-fetch-dest" to "script")))
        assertEquals("",SpecialRules.resourceType(emptyMap()))
    }

    @Test fun actualPackPreservesSearchAndDoesNotBlockAPathInsideAQuery() {
        val rules=LocalRules(File(root,"rules.js").readText())
        val extra=SpecialRules(File(root,"special.js").readText())
        assertTrue(extra.count>4000)
        assertFalse(rules.blocks("https://example.org/search?q=/ads/something","example.org"))
        assertTrue(rules.blocks("https://example.org/ads/test.js?ok=1","example.org"))
        assertTrue(rules.blocks("https://pagead2.googlesyndication.com./promo.js","example.org"))
        for (url in listOf("https://cn.bing.com/search?q=hello","https://www.baidu.com/s?wd=hello",
            "https://www.google.com/search?q=hello","https://duckduckgo.com/?q=hello",
            "https://example.org/novel/chapter/12","https://example.org/assets/reading.js"))
            assertFalse(url,rules.blocks(URI(url),URI(url).host,"script",extra))
    }
}
