package org.yine.browser

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.webkit.WebView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.yine.browser.data.SearchEngine
import org.yine.browser.data.SearchPage
import org.yine.browser.data.Link
import org.yine.browser.data.SearchCard
import org.yine.browser.engine.*

/** Deterministic, in-memory pages with no remote resources. Only the test APK contains this HTML. */
@RunWith(AndroidJUnit4::class)
class SearchRenderingTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun page(bing: Boolean): String {
        val rows = if (bing) """
            <ol id="b_results">
              <li class="b_algo" id="keep"><a href="https://example.org/dict"><h2>你好 · 词典</h2></a>
                <div class="b_caption"><p>下载和红包只是本条内容中提到的两个词。<span>赞助内容</span></p></div></li>
              <li class="b_algo" id="paid"><span>Sponsored</span><h2><a href="https://paid.invalid">推荐下载</a></h2></li>
              <li class="b_algo" id="split"><span><em>赞</em>&#8203;<em>助</em><em>内容</em></span>
                <h2><a href="https://paid.invalid/split">付费推荐</a></h2></li>
              <li class="b_algo"><h2><a href="javascript:void(0)">坏链接</a></h2></li>
            </ol>""" else """
            <div id="results">
              <div class="c-result result" id="keep" data-log='{"mu":"https://example.org/dict"}'>
                <a href="https://example.org/redirect"><h3>你好 · 词典</h3></a>
                <p>下载和红包只是本条内容中提到的两个词。</p>
              </div>
              <div class="c-result" id="paid"><h3><a href="https://paid.invalid">推荐下载</a></h3>
                <span class="ec-tuiguang">广告</span></div>
              <div class="c-result" data-ad-label="推广链接" id="split"><h3><a href="https://paid.invalid/split">付费推荐</a></h3></div>
              <div class="c-result"><h3><a href="intent://wrong">坏链接</a></h3></div>
            </div>"""
        val banner = if (bing) "<b>微软必应</b><small>智能精准匹配内容　无痕搜索</small><button>点 击<br>下 载</button>"
            else "<b>测运势领红包</b><small>每日测一测 红包领不停</small><button>立即测运</button>"
        return """<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width">
          <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'">
          <title>测试关键字</title>
          <style>
            body{height:2400px} .ab928 {position:fixed;bottom:5px;left:4%;width:92%;height:76px;background:#fee;z-index:10}
            .toolbar {position:fixed;left:5px;bottom:90px;z-index:3}
          </style>
          $rows
          <div class="toolbar" id="good">上一页　下载　下一页</div>
          <div id="promo" class="ab928">$banner</div>
          <script>
            function recreate() {
              const old = document.getElementById('promo');
              const bar = document.createElement('div');
              bar.className = old.className; bar.innerHTML = old.innerHTML; bar.id='promo';
              old.replaceWith(bar);
            }
          </script>"""
    }

    private fun evaluate(view: WebView, expression: String): String {
        val latch = CountDownLatch(1)
        var result = ""
        rule.runOnUiThread { view.evaluateJavascript(expression) { result = it.orEmpty(); latch.countDown() } }
        assertTrue(latch.await(4,TimeUnit.SECONDS))
        return result
    }

    private fun withResults(bing: Boolean, except: Boolean = false, native: Boolean = true,
        provider: SearchEngine? = null, html: String? = null, run: (Tab,WebView) -> Unit) {
        val browser = rule.runOnUiThread { ViewModelProvider(rule.activity)[Browser::class.java] }
        val selected = browser.tab
        val engine = provider ?: if (bing) SearchEngine.BING else SearchEngine.BAIDU
        val url = engine.search("test-yine-native-only")
        val host = browser.shield.host(url)
        val wasActive = host !in browser.shield.exceptions
        val oldFilter = browser.shield.enabled
        val oldPreference = browser.library.nativeSearch
        val tab = rule.runOnUiThread {
            browser.library.preferNativeSearch(native)
            browser.shield.setGlobal(true)
            browser.shield.setSite(host, !except)
            val tab = requireNotNull(browser.newTab(false))
            tab.system = true
            tab.home = false
            tab.url = url
            tab.search.begin(url,native)
            tab.blink = BlinkPage(browser,tab,rule.activity.lifecycleScope,CompletableDeferred())
            tab
        }
        val web = requireNotNull(tab.blink).view
        try {
            rule.runOnIdle { web.loadDataWithBaseURL(url,html ?: page(bing),"text/html","UTF-8",url) }
            rule.waitUntil(12000) {
                if (native) rule.runOnUiThread { tab.search.batch != null }
                else evaluate(web,"!!document.getElementById('promo')") == "true"
            }
            run(tab,web)
        } finally {
            rule.runOnIdle {
                browser.select(selected)
                browser.close(tab)
                browser.library.history.filter { it.url == url }.forEach(browser.library::forget)
                browser.shield.setSite(host,wasActive)
                browser.shield.setGlobal(oldFilter)
                browser.library.preferNativeSearch(oldPreference)
            }
        }
    }

    private fun testFiltered(bing: Boolean) = withResults(bing) { tab, web ->
        val result = requireNotNull(tab.search.batch).cards.single()
        assertEquals("https://example.org/dict", result.link.url)
        assertEquals("你好 · 词典", result.link.title)
        assertTrue(result.snippet.contains("红包"))
        rule.onNodeWithText("你好 · 词典").assertIsDisplayed()
        rule.onNodeWithText("推荐下载").assertDoesNotExist()
        rule.onNodeWithText("原网页").performClick()
        rule.waitUntil(4000) { evaluate(web, "getComputedStyle(document.getElementById('promo')).display==='none'") == "true" }
        assertEquals("true", evaluate(web, "['paid','split'].every(id=>getComputedStyle(document.getElementById(id)).display==='none')"))
        assertEquals("true", evaluate(web, "['keep','good'].every(id=>getComputedStyle(document.getElementById(id)).display!=='none')"))
        evaluate(web, "recreate(); window.scrollTo(0,520);")
        rule.waitUntil(4000) { evaluate(web,"getComputedStyle(document.getElementById('promo')).display==='none'") == "true" }
        evaluate(web, "document.getElementById('promo').style.setProperty('display','flex','important')")
        rule.waitUntil(4000) { evaluate(web,"getComputedStyle(document.getElementById('promo')).display==='none'") == "true" }
        rule.onNodeWithText("原生").performClick()
        rule.onNodeWithText("你好 · 词典").assertIsDisplayed()
    }

    @Test fun bingFiltersBottomDownloadAndReinsertion() = testFiltered(true)

    @Test fun baiduFiltersBottomRewardAndReinsertion() = testFiltered(false)

    @Test fun googleNativeUnwrapsDirectLinksAndKeepsOpaqueRedirects() = withResults(false,
        provider = SearchEngine.GOOGLE, html = """
            <!doctype html><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src 'none'">
            <div id="search"><div id="rso">
            <div class="MjjYud"><a href="/url?q=https%3A%2F%2Fexample.org%2Fa"><h3>直接结果</h3></a>
              <div class="VwiC3b">这一条应该有完整的描述。</div></div>
            <div class="MjjYud"><a href="/goto?url=opaque"><cite>example.net</cite><h3>跳转结果</h3></a></div>
            <div id="tads"><div class="MjjYud"><a href="https://paid.invalid"><h3>投放广告</h3></a></div></div>
            </div></div>""") { tab, _ ->
        val rows = requireNotNull(tab.search.batch).cards
        assertEquals(2, rows.size)
        assertEquals("https://example.org/a",rows.first().link.url)
        assertTrue(rows.first().snippet.contains("完整"))
        assertEquals("example.net",rows.last().publisher)
        assertTrue(rows.last().link.url.endsWith("/goto?url=opaque"))
        rule.onNodeWithText("直接结果").assertIsDisplayed()
        rule.onNodeWithText("投放广告").assertDoesNotExist()
    }

    @Test fun duckNativeKeepsOrganicResultsOnly() = withResults(false, provider = SearchEngine.DUCK,
        html = """<!doctype html><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src 'none'">
            <article data-testid="result"><a data-testid="result-title-a" href="/l/?uddg=https%3A%2F%2Fexample.org%2Fb">正常结果</a>
              <div data-testid="result-snippet">这是详细的搜索内容。</div></article>
            <article data-testid="result" id="ra-0"><a data-testid="result-title-a" href="https://paid.invalid">投放广告</a></article>""") { tab, _ ->
        val row = requireNotNull(tab.search.batch).cards.single()
        assertEquals("https://example.org/b",row.link.url)
        assertTrue(row.snippet.contains("详细"))
        rule.onNodeWithText("正常结果").assertIsDisplayed()
        rule.onNodeWithText("投放广告").assertDoesNotExist()
    }

    @Test fun duckPagesUseLoadedRowsAndReturnWithoutRefetching() = withResults(false, provider = SearchEngine.DUCK,
        html = """<!doctype html><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'">
          <div id="items"></div><button id="more-results" onclick="appendRows(15)">More Results</button>
          <script>
            let count = 0;
            function appendRows(n) {
              while (n-- > 0) {
                count++;
                document.getElementById("items").insertAdjacentHTML("beforeend",
                  '<article data-testid="result"><a data-testid="result-title-a" href="https://example.org/' + count + '">条目' + count + '</a></article>');
              }
            }
            appendRows(10);
          </script>""") { tab, web ->
        rule.waitUntil(5500) { rule.runOnUiThread { tab.search.batch?.cards?.size == 25 } }
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("下一页"))
        rule.onNodeWithText("下一页").performClick()
        rule.waitUntil(5500) { rule.runOnUiThread { tab.search.batch?.cards?.size == 30 } }
        assertEquals("条目26", tab.search.batch?.cards?.first()?.link?.title)
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("上一页"))
        rule.onNodeWithText("上一页").performClick()
        rule.waitUntil(5500) { rule.runOnUiThread { tab.search.batch?.localStart == 0 } }
        assertEquals("条目1",tab.search.batch?.cards?.first()?.link?.title)
        assertEquals("55",evaluate(web,"count"))
    }

    @Test fun bingRendersDelayedAnswerWithCitationsAndExpansion() = withResults(true) { tab, web ->
        evaluate(web, """document.body.insertAdjacentHTML('afterbegin',
            '<div class="cht_ans_root"><div class="cht_templ" aria-hidden="true">' +
            '<p>这里是必应返回的测试摘要。</p>'.repeat(8) +
            '<a class="md_citlink" href="https://example.org/dict"><span class="md_citlink__site">词典来源</span></a>' +
            '<button>无关控件</button></div></div>')""")
        rule.waitUntil(6000) { rule.runOnUiThread { tab.search.batch?.answer != null } }
        val answer = requireNotNull(tab.search.batch?.answer)
        assertFalse(answer.text.contains("无关控件"))
        assertEquals(Link("词典来源","https://example.org/dict"), answer.sources.single())
        rule.onNodeWithText("必应 AI 总结").assertIsDisplayed()
        rule.onNodeWithText("展开总结").performClick()
        rule.onNodeWithText("收起总结").performClick()
        rule.onNodeWithText("展开总结").assertIsDisplayed()
    }

    @Test fun rotatingBaiduCardIsFilteredWithoutMatchingItsHeadline() = withResults(false) { _, web ->
        rule.onNodeWithText("原网页").performClick()
        val hidden = "getComputedStyle(document.getElementById('promo')).display==='none'"
        rule.waitUntil(4000) { evaluate(web, hidden) == "true" }
        // The app-promotion root is present even before the headline is assigned.
        evaluate(web, """
            (() => {
              const panel = document.createElement('div');
              panel.id = 'promo';
              panel.className = 'r23448122 box-navigator-new-root ab928';
              panel.style.setProperty('display','flex','important');
              document.getElementById('promo').replaceWith(panel);
            })()
        """)
        rule.waitUntil(4000) { evaluate(web, hidden) == "true" }
        // Fallback for a renamed wrapper, plus a legitimate paging control.
        evaluate(web, """
            (() => {
              const panel = document.createElement('div');
              panel.id = 'promo';
              panel.className = 'ab928';
              panel.innerHTML = '<span class="brand-icon"></span><b>本周生活资讯</b><button>去看看</button><i aria-label="关闭"></i>';
              document.getElementById('promo').replaceWith(panel);
              const good = document.getElementById('good');
              good.style.width = '90%';
              good.innerHTML = '<nav><i class="logo"></i><a rel="next">下一页</a><button>去看看</button><i class="close"></i></nav>';
            })()
        """)
        rule.waitUntil(4000) { evaluate(web, hidden) == "true" }
        assertEquals("true", evaluate(web, "getComputedStyle(document.getElementById('good')).display!=='none'"))
    }

    @Test fun originalOnlyModeStillBlocksAnInsertedPromotion() = withResults(false, native = false) { tab, web ->
        assertFalse(tab.search.showing)
        assertNull(tab.search.batch)
        rule.waitUntil(4000) { evaluate(web, "getComputedStyle(document.getElementById('promo')).display==='none'") == "true" }
        evaluate(web, "setTimeout(()=>{recreate();window.replaced=true},100)")
        rule.waitUntil(4000) { evaluate(web, "window.replaced && getComputedStyle(document.getElementById('promo')).display==='none'") == "true" }
        rule.waitUntil(4000) { evaluate(web, "getComputedStyle(document.getElementById('paid')).display==='none'") == "true" }
        assertEquals("true", evaluate(web, "['keep','good'].every(id=>getComputedStyle(document.getElementById(id)).display!=='none')"))
    }

    @Test fun nativePdfCanBeOpenedWithoutLoadingAnyWebContent() {
        val page = requireNotNull(SearchPage.parse(SearchEngine.BAIDU.search("你好")))
        val rows = List(30) { SearchCard(Link("伊涅测试 · $it", "https://example.org/$it"), "例句".repeat(150)) }
        val file = File.createTempFile("search-results", ".pdf", rule.activity.cacheDir)
        try {
            file.writeBytes(SearchPdf.render(page, rows))
            PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { reader ->
                assertTrue(reader.pageCount in 2..30)
                reader.openPage(reader.pageCount - 1).use {
                    assertEquals(595, it.width)
                    assertEquals(842, it.height)
                }
            }
        } finally {
            file.delete()
        }
    }

    @Test fun localFindNeverOpensTheSearchProvidersPage() = withResults(true) { tab, _ ->
        rule.onNodeWithContentDescription("主菜单").performClick()
        rule.onNodeWithText("筛选结果").performScrollTo().performClick()
        val field = rule.onNodeWithContentDescription("筛选本页结果")
        field.performTextInput("missing")
        rule.onNodeWithText("本页没有匹配的结果").assertIsDisplayed()
        field.performTextReplacement("example.org")
        rule.onNodeWithText("你好 · 词典").assertIsDisplayed()
        rule.onNodeWithText("1/1").assertIsDisplayed()
        rule.onNodeWithContentDescription("关闭筛选").performClick()
        rule.onNodeWithText("原网页").assertIsDisplayed()
        assertTrue(tab.search.showing)
    }

    @Test fun explicitSiteExceptionLeavesOriginalIntact() = withResults(true, except = true) { tab, web ->
        assertEquals(1, requireNotNull(tab.search.batch).cards.size)
        rule.onNodeWithText("原网页").performClick()
        assertEquals("true",evaluate(web,"['promo','paid','keep'].every(id=>getComputedStyle(document.getElementById(id)).display!=='none')"))
    }
}
