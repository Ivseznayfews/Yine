"""Local, deterministic test page. Use adb reverse tcp:18889 tcp:18889."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PAGE = """<!doctype html><html lang="zh"><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1"><title>伊涅本地测试</title>
<style>body{padding:1em;font:18px sans-serif;background:#f7faff;color:#123}a{display:block;margin:1rem 0}li{margin:.45rem 0}button,input{font-size:1rem}</style>
<h2>伊涅 · 本地测试</h2>
<ul><li id="normal">内容请求待测</li><li id="ad">广告请求待测</li><li id="cosmetic">元素隐藏待测</li></ul>
<div class="ad-banner" id="slot">模拟广告位</div>
<a href="/second">下一页</a>
<a href="/new" target="_blank">新窗口</a>
<a href="/download">下载测试文件</a>
<button onclick="alert('你好，伊涅')">测试弹窗</button>
<select><option>红色</option><option>蓝色</option></select>
<p>测试页内查找，第二个测试。</p>
<script>
const check = (file, id, label) => fetch(file,{cache:'no-store'}).then(r => r.text()).then(t => {
  document.getElementById(id).textContent=label+(t==='ok'?'通过':'拦截')
}).catch(()=>document.getElementById(id).textContent=label+'拦截');
check('/static/content.js','normal','内容请求：');check('/ads/promo.js','ad','广告请求：');
function visibility(){
 const hidden=getComputedStyle(document.getElementById('slot')).display==='none';
 document.querySelector('#cosmetic').textContent='广告位：'+(hidden?'已隐藏':'仍可见');
 document.title='伊涅本地测试 '+(hidden?'隐藏':'显示');
}
setTimeout(visibility,800);setTimeout(visibility,2200);
</script></html>"""

class Fixture(BaseHTTPRequestHandler):
    def do_GET(self):
        body = PAGE
        mime = 'text/html; charset=utf-8'
        if self.path in ('/ads/promo.js', '/static/content.js'):
            body = 'ok'
            mime = 'text/plain'
        if self.path == '/download':
            body = 'Yine download smoke test'
            mime = 'application/octet-stream'
        if self.path == '/second' or self.path == '/new':
            body = '<meta charset="utf-8"><title>第二页</title><h1>第二页</h1>'
        data = body.encode()
        self.send_response(200)
        self.send_header('Cache-Control', 'no-store')
        self.send_header('Content-Type', mime)
        self.send_header('Content-Length', str(len(data)))
        if self.path == '/download':
            self.send_header('Content-Disposition', 'attachment; filename="yine-test.txt"')
        self.end_headers()
        self.wfile.write(data)

if __name__ == '__main__':
    ThreadingHTTPServer(('127.0.0.1',18889),Fixture).serve_forever()
