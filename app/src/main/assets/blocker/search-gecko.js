"use strict";
(async () => {
  const send = data => browser.runtime.sendNativeMessage("yineSearch", data);
  try {
    const settings = JSON.parse(await send({type:"config"}));
    if (!settings || (!settings.filter && !settings.native)) return;
    const read = installYineSearch(settings, data => send({type:"results", data:JSON.stringify(data)}));
    if (read && read.turn) {
      const paging = browser.runtime.connectNative("yineSearch");
      paging.onMessage.addListener(m => { if (typeof m.forward === "boolean") read.turn(m.forward); });
    }
  } catch (_) {
    // A session without a native listener may still use the per-site blocker.
    const filter = await browser.runtime.sendMessage("searchFilter").catch(() => false);
    if (filter) installYineSearch({filter:true,native:false});
  }
})();
