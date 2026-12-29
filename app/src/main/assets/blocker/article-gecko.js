"use strict";
if (top === window) {
  let port;
  function connectPage() {
    if (port) return;
    try {
      const active = browser.runtime.connectNative("yinePage");
      port = active;
      active.onDisconnect.addListener(() => { if (port === active) port = null; });
      active.onMessage.addListener(request => {
        if (request.action !== "read" || typeof request.id !== "string" || request.id.length > 60) return;
        let data = null;
        try { data = yineArticle(request.novel === true); } catch (_) {}
        active.postMessage({id:request.id, data:JSON.stringify(data)});
      });
    } catch (_) {}
  }
  window.addEventListener("pagehide", () => { if (port) port.disconnect(); port=null; });
  window.addEventListener("pageshow",connectPage);
  connectPage();
}
