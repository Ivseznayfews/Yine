package org.yine.browser

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.Autofill
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Tab
import org.yine.browser.security.Login
import org.yine.browser.security.fillLogin

/** A fresh loopback port and no third-party servers or credentials. Only in the test APK. */
internal class LocalPage : Closeable {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    private val workers = Executors.newFixedThreadPool(4)
    val base = "http://127.0.0.1:${server.localPort}"
    val ads = AtomicInteger()
    private val pages = AtomicInteger()

    private val listener = thread(name = "YineFixture", isDaemon = true) {
        while (!server.isClosed) {
            val client = runCatching { server.accept() }.getOrNull() ?: break
            workers.execute { runCatching { client.use(::respond) } }
        }
    }

    private fun respond(client: Socket) {
        client.soTimeout = 3000
        val input = client.getInputStream().bufferedReader()
        val path = input.readLine()?.split(' ')?.getOrNull(1) ?: return
        while (!input.readLine().isNullOrEmpty()) { /* consume headers */ }
        val body = when (path) {
            "/ads/promo.js" -> { ads.incrementAndGet(); "ok" }
            "/static/content.js" -> "ok"
            "/favicon.ico" -> ""
            "/blue","/gold","/login" -> """<html><meta charset="utf-8"><meta name="viewport" content="width=device-width">
              <title>本地 $path</title><body style="background:${if (path=="/blue") "#2255dd" else "#ffaa22"};height:200vh">
              <h1>演示 $path</h1>${if (path=="/login") "<input type=password>" else ""}</body></html>"""
            "/feed" -> """<!doctype html><html lang="zh"><meta charset="utf-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <main role="feed">
                  <article id="split"><h3><a href="/shop">新客礼包</a></h3><span><b>广</b>&#8203;<b>告</b></span></article>
                  <article id="normal"><h3><a href="/news"><span>广告</span></a></h3><p><span>赞助内容</span>的历史</p></article>
                  <div id="moving" class="feed-item"><a href="/game">游戏</a><small>Sponsored</small></div>
                  <div id="late" class="feed-item"><a href="/promo">活动</a><span id="badge"></span></div>
                  <div id="controls" data-sponsored="true"><input placeholder="搜索"><a href="/login">登录</a></div>
                  <article id="long"><h3><a href="/article">读报</a></h3>
                    <div itemprop="articleBody"><small>推广</small>关注广告行业</div></article>
                </main>
                <script>
                  const el=id=>document.getElementById(id);
                  const state=id=>getComputedStyle(el(id)).display==='none'?'H':'V';
                  let recycled=false;
                  setInterval(()=>{
                    if (!recycled && state('moving')==='H') {
                      el('moving').querySelector('small').textContent='今日新闻';
                      el('badge').setAttribute('data-ad-label','商业推广');
                      recycled=true;
                    }
                    document.title=['split','normal','moving','late','controls','long'].map(state).join('')+
                      (recycled?'-recycled':'-initial');
                  },140);
                </script></html>"""
            "/overlay" -> """<!doctype html><html lang="zh"><meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <style>html,body{height:100%;overflow:hidden} article{min-height:230vh}
                .promo-mask{position:fixed;inset:0;background:#0008}
                .ad-overlay{position:fixed;inset:20% 10%;background:white}</style>
                <article>应当恢复滚动</article><div class="promo-mask" id="veil"></div>
                <div class="ad-overlay" id="popup"><span class="close">×</span>新人红包<button>立即领取</button></div>
                <script>setInterval(()=>{
                  const hidden=['veil','popup'].every(id=>getComputedStyle(document.getElementById(id)).display==='none');
                  const scroll=[document.body,document.documentElement].every(n=>getComputedStyle(n).overflowY!=='hidden');
                  document.title=(hidden?'dismissed':'shown')+'-'+(scroll?'scrollable':'locked');
                },140)</script></html>"""
            "/filtered" -> """<!doctype html><html lang="zh"><meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <style>
                    html,body{margin:0;min-height:180vh} #test-link{position:absolute;top:18vh;left:4%;width:92%;height:17vh;background:#edf}
                    #card {position:fixed;bottom:3px;left:5px;width:96%;height:58px;background:#eda;z-index:6}
                    #keep {position:fixed;left:5px;bottom:85px;z-index:9;background:#dde}
                    #safe{position:fixed;left:1px;top:38vh;background:#eff;z-index:4}
                    #wall{position:fixed;left:3px;top:51vh;z-index:7;background:white}
                    #good{position:fixed;left:5px;top:63vh;background:#def}
                </style>
                <title>loading</title>
                <a id="test-link" href="/unexpected">只有手动选择才应隐藏这个链接</a>
                <div id="keep"><a rel="prev" href="/novel/1">上一章</a> 下载 APP <a rel="next" href="/novel/2">下一章</a></div>
                <div id="safe">登录后继续阅读 <button>立即打开APP</button><input type="text"></div>
                <div id="wall" role="dialog">请阅读隐私政策 <button>同意并继续</button><button>打开 APP</button></div>
                <div id="good">下载中心 <a href="/file">立即下载</a></div>
                <article><h1>广告的历史</h1><p>他说：立即下载 APP，然后再点开下一章。</p></article>
                <script>
                const get=p=>fetch(p).then(r=>r.text()).then(t=>t==="ok"?"ok":"blocked").catch(()=>"blocked");
                function create() {
                  const a=document.createElement('div'); a.id='card'; a.className='random392';
                  a.innerHTML='<span class="close">×</span> 红包领不停 <button>立即领取</button>';
                  document.body.appendChild(a);
                }
                create();
                setTimeout(()=>{document.getElementById('card').remove();create();document.body.dataset.changed='again'},480);
                setTimeout(()=>{document.getElementById('card').style.setProperty('display','flex','important');document.body.dataset.changed='done'},820);
                const state=n=>getComputedStyle(document.getElementById(n)).display==='none'?'H':'V';
                Promise.all([get('/ads/promo.js'),get('/static/content.js')]).then(values=>setInterval(()=>{
                    const rendered=['card','keep','safe','wall','good','test-link'].map(state).join('');
                    const title=values.join('-')+'-'+rendered+'-'+document.body.dataset.changed;
                    if(document.title!==title)document.title=title;
                },120));
                </script></html>"""
            "/novel/1","/novel/2" -> """<html lang="zh"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
                <meta property="og:novel:book_name" content="湖畔"><title>章节 $path</title><h1>第${path.last()}章</h1>
                <div id="chaptercontent">傍晚的渡口。<br><br>一只白鸟停在树梢。<form>忽略字段</form></div>
                <nav><a href="/novel/toc">目录</a><a href="/novel/1">上一章</a><a href="/novel/2">下一章</a></nav></html>"""
            "/novel/toc" -> """<meta charset="utf-8"><h1>目录</h1><a href="/novel/1">第一章</a><a href="/novel/2">第二章</a>"""
            "/article", "/second" -> """<!doctype html><html lang="zh-CN">
              <meta charset="utf-8"><meta name="viewport" content="width=device-width">
              <title>伊涅阅读测试 $path</title><nav>导航不进入正文</nav>
              <article><h1>湖畔日记</h1>
              <p>清晨的薄雾还没有散去。<span style="display:none">隐藏文字</span></p>
              <p>山谷深处，一条小船划过湖面。</p>
              <form><label>私密字段<input value="私密输入"></label></form>
              <div contenteditable="true">编辑器内容</div><aside>侧栏消息</aside>
              <a href="/second">下一篇</a></article></html>"""
            "/upload" -> """<!doctype html><title>upload</title><input type=file multiple accept="image/*">"""
            else -> """<!doctype html>
                <meta name="viewport" content="width=device-width">
                <title>loading</title>
                <div id="banner" class="ad-banner">fixture</div>
                <form method="post"><input type="email" autocomplete="username">
                <input type="password" autocomplete="current-password"></form>
                <script>
                  const n=${pages.incrementAndGet()};
                  const previous=localStorage.getItem("engine")||"fresh";
                  localStorage.setItem("engine","saved");
                  const get=p=>fetch(p).then(r=>r.text()).then(t=>t==="ok"?"ok":"blocked").catch(()=>"blocked");
                  Promise.all([get("/static/content.js"),get("/ads/promo.js")]).then(([content,ad])=>{
                    setInterval(()=>{
                      const style=getComputedStyle(document.getElementById("banner")).display;
                      document.title=[n,previous,content,ad,style].join("-");
                    },200);
                  });
                </script>"""
        }.toByteArray()
        val header = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\nContent-Length: ${body.size}\r\n\r\n"
        client.getOutputStream().apply { write(header.toByteArray()); write(body); flush() }
    }

    override fun close() {
        server.close()
        listener.join(1500)
        workers.shutdownNow()
    }
}

@RunWith(AndroidJUnit4::class)
class EngineTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun waitFor(tab: Tab, title: String) {
        rule.waitUntil(25000) { rule.runOnUiThread { tab.title == title || tab.error != null } }
        rule.runOnUiThread {
            assertNull(tab.error)
            assertEquals(title, tab.title)
        }
    }

    @Test fun localEnginesRespectFiltersIsolationAndPrivateBrowsing() = LocalPage().use { page ->
        val model = rule.runOnUiThread { ViewModelProvider(rule.activity)[Browser::class.java] }
        val original = model.tab
        val enabledBefore = model.shield.enabled
        val host = "127.0.0.1"
        val excepted = host in model.shield.exceptions
        val testTabs = mutableListOf<Tab>()
        try {
            val normal = rule.runOnUiThread {
                model.shield.setGlobal(true)
                model.shield.setSite(host, true)
                val tab = requireNotNull(model.newTab(false))
                testTabs.add(tab)
                model.navigate(page.base + "/normal")
                tab
            }
            waitFor(normal, "1-fresh-ok-blocked-none")
            rule.runOnUiThread {
                assertFalse(normal.system)
                assertEquals(0, page.ads.get())
                val login = Login("https://127.0.0.1", "example", charArrayOf('x'))
                assertFalse(fillLogin(normal, login))
                login.clear()
                val forms = requireNotNull(normal.session).autofillSession.root.children
                assertTrue("A native Gecko password field should exist before testing rejection",
                    forms.any { form -> form.children.any { it.hint == Autofill.Hint.PASSWORD && it.domain == page.base } })
                model.switchEngine(true)
            }
            waitFor(normal, "2-fresh-ok-blocked-none")
            rule.runOnUiThread {
                assertTrue(normal.system)
                assertEquals(0, page.ads.get())
                model.shield.setSite(host, false)
                model.reload()
            }
            waitFor(normal, "3-saved-ok-ok-block")
            rule.runOnUiThread {
                assertEquals(1, page.ads.get())
                model.shield.setSite(host, true)
                model.switchEngine(false)
            }
            waitFor(normal, "4-saved-ok-blocked-none")
            val privateTab = rule.runOnUiThread {
                assertFalse(normal.system)
                val tab = requireNotNull(model.newTab(true))
                testTabs.add(tab)
                model.navigate(page.base + "/private")
                tab
            }
            waitFor(privateTab, "5-fresh-ok-blocked-none")
            rule.runOnUiThread {
                assertEquals(1, page.ads.get())
                model.persist()
                assertFalse(model.library.workspace().pages.any { it.url == privateTab.url })
                assertFalse(model.library.history.any { it.url == privateTab.url })
                assertTrue(model.library.history.any { it.url == normal.url })
            }
        } finally {
            rule.runOnUiThread {
                model.select(original)
                testTabs.asReversed().forEach(model::close)
                model.shield.setSite(host, !excepted)
                model.shield.setGlobal(enabledBefore)
                model.library.history.filter { it.url.startsWith(page.base + "/") }.forEach(model.library::forget)
            }
        }
    }
}
