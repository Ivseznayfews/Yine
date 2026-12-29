"use strict";
if (top === window) {
  let port;
  function connectPage() {
    if (port) return;
    try {
      const active = browser.runtime.connectNative("yinePage");
      port = active;
      active.onDisconnect.addListener(() => { if (port === active) port = null; });
      active.onMessage.addListener(async request => {
        if (!["read","report","pick","apply","preview"].includes(request.action) ||
            typeof request.id !== "string" || request.id.length > 60) return;
        let data = null;
        try {
          data = request.action === "read" ? yineArticle(request.novel === true) : inspectYinePage(request);
          if (data && request.action==="report")
            data.network = await browser.runtime.sendMessage("guard-report");
        } catch (_) {}
        if (port===active) active.postMessage({id:request.id, data:JSON.stringify(data)});
      });
    } catch (_) {}
  }
  window.addEventListener("pagehide", () => { if (port) port.disconnect(); port=null; });
  window.addEventListener("pageshow",connectPage);
  connectPage();
}
