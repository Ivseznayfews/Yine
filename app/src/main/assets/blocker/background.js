"use strict";
// Only per-tab domain counts in volatile memory. No request URLs or page contents are retained.
const domains = new Set(YINE_RULES.domains);
const thirdParty = new Set(YINE_RULES.third);
const allow = new Set(YINE_RULES.allow);
const genericExceptions = new Set(YINE_SPECIAL.genericExceptions);
const local = { enabled:true, enhanced:true, exceptions:new Set(), standard:new Set(), strong:new Set(),
  net:{}, hide:{}, noImages:false };
const pages = new Map();
let native = null;
let blocked = 0;
let reportTimer = null;

function connect() {
  const port = browser.runtime.connectNative("yineShield");
  native = port;
  port.onMessage.addListener(settings => {
    local.enabled = settings.enabled === true;
    local.enhanced = settings.enhanced !== false;
    local.exceptions = new Set(settings.exceptions || []);
    local.standard = new Set(settings.standard || []);
    local.strong = new Set(settings.strong || []);
    const rules = JSON.parse(settings.personal || "{}");
    local.net = rules.net || {};
    local.hide = rules.hide || {};
    local.noImages = settings.noImages === true;
    port.postMessage({ready:true,count:YINE_RULES.count+YINE_SPECIAL.count,revision:settings.revision});
  });
  port.onDisconnect.addListener(() => {
    if (native === port) { native = null; setTimeout(connect,650); }
  });
}
function newPage(tabId,site) {
  pages.delete(tabId);
  if (pages.size>=64) pages.delete(pages.keys().next().value);
  const data={site,total:0,rows:new Map()};
  pages.set(tabId,data);
  return data;
}
function report(tabId,site,host,personal) {
  const data = pages.get(tabId) || newPage(tabId,site);
  if (!data.site && site) data.site=site;
  if (data.site===site) {
    data.total++;
    if (data.rows.has(host) || data.rows.size<40) {
      const row=data.rows.get(host) || {host,count:0,personal:0};
      row.count++;
      if (personal) row.personal++;
      data.rows.set(host,row);
    }
  }
  ++blocked;
  if (!reportTimer) reportTimer = setTimeout(() => {
    if (native) native.postMessage({blocked});
    blocked=0;
    reportTimer=null;
  },300);
}
if (browser.tabs && browser.tabs.onRemoved) browser.tabs.onRemoved.addListener(id=>pages.delete(id));
function hostOf(url) {
  try { return new URL(url).hostname.toLowerCase().replace(/\.+$/,""); } catch (_) { return ""; }
}
function suffixes(host) {
  const parts=host.split(".");
  return parts.map((_,i)=>parts.slice(i).join("."));
}
function match(host,resource,top,kind) {
  if (!host || !local.enabled || local.exceptions.has(top)) return 0;
  const names = suffixes(host);
  const pathname=resource.pathname.toLowerCase();
  const path=pathname+resource.search.toLowerCase();
  let denied=false;
  for (const name of names) {
    const rules=local.net[name];
    if (!Array.isArray(rules)) continue;
    for (const [pass,prefix,site] of rules) {
      if (site && site!==top || !path.startsWith(prefix)) continue;
      if (pass) return 0;
      denied=true;
    }
  }
  if (denied) return 2;
  if (names.some(name=>allow.has(name))) return 0;
  const third=!!top && top!==host && !top.endsWith("."+host) && !host.endsWith("."+top);
  const onSite=name=>top===name || top.endsWith("."+name);
  for (const name of names) {
    const rows=YINE_SPECIAL.network[name];
    if (!Array.isArray(rows)) continue;
    for (const [pass,prefix,party,kinds,include,exclude] of rows) {
      if (!path.startsWith(prefix) || party && (!top || (party>0)!==third) ||
          kinds.length && !kinds.includes(kind) || include.length && !include.some(onSite) ||
          exclude.length && (!top || exclude.some(onSite))) continue;
      if (pass) return 0;
      denied=true;
    }
  }
  if (denied) return 1;
  for (const name of names) {
    if (domains.has(name) || (third && thirdParty.has(name))) return 1;
    const paths=YINE_RULES.paths[name];
    if (Array.isArray(paths) && paths.some(start=>path.startsWith(start))) return 1;
  }
  // A search query mentioning an advertising path is not itself an ad request.
  return YINE_RULES.substrings.some(part=>(part.includes("?") ? path : pathname).includes(part)) ? 1 : 0;
}
browser.webRequest.onBeforeRequest.addListener(details=>{
  if (details.tabId<0) return {};
  if (details.type==="main_frame") {
    newPage(details.tabId,hostOf(details.url));
    return {};
  }
  if (details.type==="image" && local.noImages) return {cancel:true};
  const chain=details.frameAncestors || [];
  const site=hostOf(chain.length ? chain[chain.length-1].url : details.documentUrl || details.originUrl) ||
    pages.get(details.tabId)?.site || "";
  let resource;
  try { resource=new URL(details.url); } catch (_) { return {}; }
  if (!/^(?:https?|wss?):$/.test(resource.protocol)) return {};
  const host=resource.hostname.toLowerCase().replace(/\.+$/,"");
  const result=match(host,resource,site,details.type==="sub_frame" ? "subdocument" : details.type);
  if (!result) return {};
  report(details.tabId,site,host,result===2);
  return {cancel:true};
},{urls:["<all_urls>"]},["blocking"]);

const cache=new Map();
function cosmetic(host) {
  if (cache.has(host)) return cache.get(host);
  const names=suffixes(host);
  if (!names.some(name=>genericExceptions.has(name))) names.unshift("");
  const omit=new Set(names.flatMap(name=>YINE_RULES.exceptions[name] || []));
  const selectors=names.flatMap(name=>YINE_RULES.hide[name] || []).filter(x=>!omit.has(x));
  const css=[];
  for (let i=0;i<selectors.length;i+=64)
    css.push(":is("+selectors.slice(i,i+64).join(",")+"){display:none!important}");
  const value=css.join("\n");
  if (cache.size>=8) cache.delete(cache.keys().next().value);
  cache.set(host,value);
  return value;
}
browser.runtime.onMessage.addListener((message,sender)=>{
  if (!sender.tab || sender.id!==browser.runtime.id) return;
  const host=hostOf(sender.url);
  const top=sender.frameId===0 ? host : hostOf(sender.tab.url) || pages.get(sender.tab.id)?.site || host;
  if (message==="searchFilter") return Promise.resolve(local.enabled && !local.exceptions.has(host));
  if (message==="guard-report" && sender.frameId===0) {
    const snapshot=pages.get(sender.tab.id);
    if (!snapshot || snapshot.site!==host) return Promise.resolve({total:0,rows:[]});
    return Promise.resolve({total:snapshot.total,rows:Array.from(snapshot.rows.values())});
  }
  if (message!=="styles" || !local.enabled || local.exceptions.has(top) || !host) return;
  const css=cosmetic(host);
  if (css) browser.tabs.insertCSS(sender.tab.id,{
    code:css,frameId:sender.frameId,runAt:"document_start",cssOrigin:"user"
  }).catch(()=>{});
  if (sender.frameId!==0) return;
  return Promise.resolve({host,enhanced:local.strong.has(host) || local.enhanced && !local.standard.has(host),
    selectors:local.hide[host] || []});
});
connect();
