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
