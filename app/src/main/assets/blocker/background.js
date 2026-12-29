"use strict";
// No network calls, page contents or browsing history are stored by the extension.
const domains = new Set(YINE_RULES.domains);
const thirdParty = new Set(YINE_RULES.third);
const allow = new Set(YINE_RULES.allow);
const local = { enabled: true, exceptions: new Set(), custom: new Set(), noImages:false };
let native = null;
let blocked = 0;
let reportTimer = null;

function connect() {
  const port = browser.runtime.connectNative("yineShield");
  native = port;
  port.onMessage.addListener(settings => {
    local.enabled = settings.enabled === true;
    local.exceptions = new Set(settings.exceptions || []);
    local.custom = new Set(settings.custom || []);
    local.noImages = settings.noImages === true;
    port.postMessage({ ready: true, count: YINE_RULES.count });
  });
  port.onDisconnect.addListener(() => {
    if (native === port) {
      native = null;
      setTimeout(connect, 650);
    }
  });
}
function report() {
  ++blocked;
  if (!reportTimer) reportTimer = setTimeout(() => {
    if (native) native.postMessage({ blocked });
    blocked = 0;
    reportTimer = null;
  }, 300);
}
function hostOf(url) {
  try { return new URL(url).hostname; } catch (_) { return ""; }
}
function suffixes(host) {
  const parts = host.split(".");
  return parts.map((_, i) => parts.slice(i).join("."));
}
function matches(resource, top) {
  const host = resource.hostname;
  if (!host || !local.enabled || local.exceptions.has(top)) return false;
  const names = suffixes(host);
  if (names.some(name => local.custom.has(name))) return true;
  if (names.some(name => allow.has(name))) return false;
  const third = !!top && top !== host && !top.endsWith("." + host) && !host.endsWith("." + top);
  const path = (resource.pathname + resource.search).toLowerCase();
  for (const name of names) {
    if (domains.has(name) || (third && thirdParty.has(name))) return true;
    const paths = YINE_RULES.paths[name];
    if (Array.isArray(paths) && paths.some(start => path.startsWith(start))) return true;
  }
  return YINE_RULES.substrings.some(part => path.includes(part));
}
browser.webRequest.onBeforeRequest.addListener(details => {
  if (details.type === "main_frame" || details.tabId < 0) return {};
  if (details.type === "image" && local.noImages) return { cancel:true };
  const hierarchy = details.frameAncestors || [];
  const top = hostOf(hierarchy.length ? hierarchy[hierarchy.length - 1].url : details.documentUrl || details.originUrl);
  let resource;
  try { resource = new URL(details.url); } catch (_) { return {}; }
  if (matches(resource, top)) {
    report();
    return { cancel: true };
  }
  return {};
}, { urls: ["<all_urls>"] }, ["blocking"]);

function cosmetic(host) {
  const names = ["", ...suffixes(host)];
  const omit = new Set(names.flatMap(name => YINE_RULES.exceptions[name] || []));
  const selectors = names.flatMap(name => YINE_RULES.hide[name] || []).filter(x => !omit.has(x));
  const css = [];
  for (let i = 0; i < selectors.length; i += 64) {
    css.push(":is(" + selectors.slice(i, i + 64).join(",") + "){display:none!important}");
  }
  return css.join("\n");
}
browser.runtime.onMessage.addListener((message, sender) => {
  if (!sender.tab || sender.id !== browser.runtime.id) return;
  if (message === "searchFilter") return Promise.resolve(local.enabled && !local.exceptions.has(hostOf(sender.url)));
  if (message !== "styles") return;
  if (!local.enabled || local.exceptions.has(hostOf(sender.tab.url || sender.url))) return;
  const css = cosmetic(hostOf(sender.url));
  if (!css) return;
  return browser.tabs.insertCSS(sender.tab.id, {
    code: css, frameId: sender.frameId, runAt: "document_start", cssOrigin: "user"
  }).catch(() => undefined);
});
connect();
