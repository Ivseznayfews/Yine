// Shared by Gecko and Android WebView. Top-level searches only. No form values,
// persistent storage or page-callable native interface. Pagination stays on the provider.
function installYineSearch(options, publish) {
  "use strict";
  if (window !== window.top || location.protocol !== "https:" || location.port) return;
  const bing = /^(?:(?:www|cn|m|global)\.)?bing\.com$/.test(location.hostname);
  const baidu = /^(?:(?:www|m|wap)\.)?baidu\.com$/.test(location.hostname);
  const google = /^(?:www\.)?google\.com(?:\.hk)?$/.test(location.hostname);
  const duck = /^(?:(?:www|html)\.)?duckduckgo\.com$/.test(location.hostname);
  if (!bing && !baidu && !google && !duck) return;

  function scope() {
    const path = location.pathname.toLowerCase();
    if (google || duck) {
      const p = new URLSearchParams(location.search);
      if (!p.get("q")) return "";
      if (google && /^\/search\/?$/.test(path) && !p.has("tbm") && (!p.has("udm") || p.get("udm")==="14")) return "results";
      if (duck && (path==="/" || /^\/html\/?$/.test(path)) &&
          ["ia","iax"].every(key=>!p.has(key) || ["web","all"].includes(p.get(key)))) return "results";
      return "";
    }
    if (path === "/") return "home";
    if (bing && /^\/search\/?$/.test(path)) return "results";
    if (baidu && (/^\/(s|baidu)\/?$/.test(path) ||
        (location.hostname === "m.baidu.com" && /^\/(?:[a-z0-9_-]+=[^/]+\/)+s\/?$/.test(path)))) return "results";
    return "";
  }

  const organic = google ? "#rso .MjjYud,#search .g,#rso .tF2Cxc,#rso .Gx5Zad,#rso .xpd,.ezO2md,.Gx5Zad,.yuRUbf,#main .ZINbbc" :
    duck ? "article[data-testid='result'],[data-testid='organic-result'],#links .result,.results .result,.web-result" :
    bing ? "#b_results .b_algo, #b_results > li.b_ans" :
    "#results .c-result, #results > .result, #content_left > .result, #content_left > .result-op, #content_left > .c-container";
  const containers = google || duck ? organic : bing ? "#b_results > li, #b_results > div" :
    "#results > div, #results > article, #content_left > div, #content_left > article";
  const paid = google ? "#tads,#tadsb,.uEierd,.commercial-unit-desktop-top,[data-text-ad],[data-ta-slot],[data-ad-client],[data-ad-slot],a[href*='/aclk?']" :
    duck ? ".result--ad,.result--ad-domain,[data-layout='ad'],[data-testid='ad'],[data-testid='ad-result'],article[id^='ra-'],a[href*='duckduckgo.com/y.js?']" :
    bing ?
    ".b_ad,.b_adTop,.b_adBottom,.b_adLast,.b_adlabel,.b_adSlug,.b_adsLabel,.b_sponsored,[data-adid],[data-ad-slot]" :
    ".ec-tuiguang,.ecfc-tuiguang,.ec_wise_ad,.ec_ad,.ec-container,.ec-ads-container,.ec-fc-ad-results,.ec-oad,.ec_adv,.ec_pc_ad,[data-tuiguang],[data-adid],[data-ad-slot],[tpl^='ec_'],[data-tpl^='ec_'],[tpl^='adv_'],[data-tpl^='adv_']";
  const knownBars = google || duck ? paid : bing ?
    "#b_appBanner,#b_bingAppBanner,#b_mobileAppBanner,#b_appUpsell,.b_appBanner,.b_appUpsell,.b_bingAppBanner,.b_smartBanner,.bing-app-banner,[id*='BingAppPromo' i],[id*='BingAppDownload' i],[class*='bing-app-download' i],[id*='opalUpsell' i],[class*='opal-upsell' i]" :
    ".box-navigator-new-root,.box-navigator-new-panel,.box-navigator-root,#search_bottomad,#wise-bottom-app,#bottom-app-banner,.wa-openapp-bottom,.open-app-banner,.se-bottom-promotion,.ec-wise-bottom,.app-invoke-bar,[class*='bottom-invoke' i],[class*='bottom-app-banner' i],[class*='app-download-banner' i]";
  const structural = google || duck ? paid : bing ? "#b_results > .b_ad,.b_adTop,.b_adBottom" :
    "#results > [class^='ec_r_'],#results > .ec_wise_ad,#content_left > .ec-container,#content_left > [data-tuiguang]";
  const compact = s => (s || "").replace(/[\s\u200b-\u200f\u202a-\u202e\u2060\ufeff]+/g,"");
  const text = node => (node && node.textContent || "").replace(/\s+/g," ").trim();
  const adLabel = /^(?:广告|廣告|广告推广|推广|推廣|推广链接|商业推广|品牌推广|赞助|贊助|赞助内容|贊助內容|赞助商(?:提供|广告|链接)|sponsored(?:results?|links?|content)?|ads?|promoted)[·•]?$/i;
  const promo = bing ?
    /微软必应(?:APP)?|必应(?:搜索)?(?:APP|客户端)|智能精准匹配内容|无痕搜索|下载(?:微软)?必应|打开(?:微软)?必应|安装必应|(?:open|get|download|try)(?:the)?(?:microsoft)?bingapp/i :
    /测运势领红包|立即测运|每日测一测|红包领不停|领红包|领现金|领福利|百度(?:极速版|APP|客户端)|打开百度|下载百度|百度一下立享|去百度APP|百度畅享/i;
  const cta = /(?:点击|立即|免费|一键|去|继续|前往)(?:下载|领取|体验|打开|使用|安装|测运|查看|看看|参与)|下载APP|打开APP|APP内打开|红包|领现金|立即测|下载必应|打开必应|打开百度|下载百度|openinapp|gettheapp|installnow|downloadnow/i;
  const direct = bing ?
    /智能精准匹配内容|(?:微软)?必应(?:搜索)?(?:APP)?(?:.{0,40})(?:点击下载|立即下载|打开APP|立即体验|无痕搜索)|(?:点击下载|立即下载|打开APP)微软必应/i :
    /测运势领红包|立即测运|红包领不停|每日测一测.*领红包|打开百度APP|下载百度APP|去百度APP/i;
  const markers = /(?:app[-_ ]?(?:banner|promo|download|upsell|invok|open)|(?:download|call|invoke|open)[-_ ]?app|smart[-_ ]?banner|promo[-_ ]?(?:bar|banner)|bottom[-_ ]?(?:ad|promo|banner)|float[-_ ]?ad|红包|推广|广告)/i;

  function sponsored(node) {
    if (node.closest(paid) || node.querySelector(paid)) return true;
    const explicit = "[data-sponsored='true'],[data-promoted='true'],.b_adslug";
    if (node.matches(explicit) || node.querySelector(explicit) || adLabel.test(compact(node.getAttribute("data-ad-label")))) return true;
    if (node.querySelector("a[href*='bing.com/aclick'],a[href^='/aclick?'],a[href*='baidu.com/baidu.php'],a[href*='click.baidu.com/']")) return true;
    const labels = node.querySelectorAll("span,em,label,small,[aria-label],[data-tag],[data-ad-label]");
    for (let i=0;i<Math.min(labels.length,100);i++) {
      const s = labels[i];
      if (s.closest("h2,h3,.c-title,.b_algoheader")) continue;
      if (adLabel.test(compact(s.getAttribute("data-ad-label")))) return true;
      // Providers may split a short paid label over several inline elements. Ignore ordinary snippets.
      if (s.closest("p,.c-abstract,.b_caption,.VwiC3b,[data-testid='result-snippet']")) continue;
      if (adLabel.test(compact(s.getAttribute("aria-label"))) || adLabel.test(compact(s.getAttribute("data-tag"))) ||
          (s.childElementCount<=24 && s.textContent.length<=80 && adLabel.test(compact(s.textContent)))) return true;
    }
    return false;
  }

  const hidden = new Map();
  let style = null;
  function hide(node) {
    if (!node || node === document.body || node === document.documentElement || node.matches("#page,#page-bd,#b_content,#b_results,#content_left,#results,main,body,header,nav,form")) return;
    if (!hidden.has(node)) hidden.set(node, [node.style.getPropertyValue("display"),node.style.getPropertyPriority("display")]);
    if (!node.hasAttribute("data-yine-search-hidden")) node.setAttribute("data-yine-search-hidden","");
    if (node.style.getPropertyValue("display") !== "none" || node.style.getPropertyPriority("display") !== "important") {
      node.style.setProperty("display","none","important");
    }
  }
  function restore() {
    if (style) { style.remove(); style = null; }
    for (const [node,old] of hidden) {
      node.removeAttribute("data-yine-search-hidden");
      if (node.style.display === "none") node.style.setProperty("display",old[0],old[1]);
    }
    hidden.clear();
  }

  // Only floating promotional UI near the lower edge. Never discard a normal
  // result merely because the user's search words include "下载" or "红包".
  function inspect(start, visited) {
    let node = start;
    for (let i=0;node && i<12 && node !== document.body && node !== document.documentElement;i++,node=node.parentElement) {
      if (visited.has(node) || node.matches("#results,#content_left,#b_results,#page,#b_content,main,nav,header,form")) break;
      visited.add(node);
      const prop = getComputedStyle(node);
      if (!["fixed","sticky","absolute"].includes(prop.position) || prop.display === "none") continue;
      const rect = node.getBoundingClientRect();
      const vh = window.innerHeight || document.documentElement.clientHeight;
      if (rect.height < 15 || rect.height > Math.max(185,vh*0.38) ||
          rect.top < vh * 0.42 || rect.top > vh + 10 || rect.bottom < vh - Math.min(190,vh*.3)) continue;
      if (node.querySelector("input[type=search],input[type=text],textarea,[contenteditable=true]")) continue;
      const copy = compact((node.textContent || "").slice(0,550) + " " + (node.getAttribute("aria-label") || "") +
        Array.from(node.querySelectorAll("img[alt],[title],[aria-label]")).slice(0,12)
          .map(n => n.alt || n.title || n.getAttribute("aria-label")).join(" "));
      const identity = [node.id, node.className, node.getAttribute("data-module"),node.getAttribute("data-type")].join(" ");
      const appLink = node.querySelector("a[href^='baiduboxapp:'],a[href^='microsoftbing:'],a[href*='apps.apple.com/'],a[href*='play.google.com/store/apps/'],a[href*='.apk']");
      // First-party bottom cards rotate unrelated headlines. A wide, short,
      // dismissible app card with an icon and action survives such copy changes.
      const card = prop.position !== "absolute" && rect.width >= window.innerWidth * .56 &&
        copy.length <= 190 && !!node.querySelector("[class*='close' i],[id*='close' i],[aria-label*='关闭'],[aria-label*='close' i],[class*='dismiss' i]") &&
        !!node.querySelector("img,[class*='icon' i],[class*='logo' i]") &&
        !node.querySelector("nav,[role=navigation],[role=toolbar],a[rel=next],a[rel=prev]") &&
        (cta.test(copy) || appLink || node.querySelector("[class*='invoke' i],[class*='slogan' i],[data-invoke-sflink]"));
      const offer = card || direct.test(copy) || (promo.test(copy) && cta.test(copy)) ||
        (markers.test(identity) && (cta.test(copy) || promo.test(copy) || appLink)) ||
        (appLink && (promo.test(copy) || cta.test(copy)));
      // A fixed call-to-action can itself be inside a larger sticky promotion.
      if (offer) hide(node);
    }
  }

  function clean(full) {
    if (!options.filter) return;
    if (!scope()) { if (style || hidden.size) restore(); return; }
    if (!document.documentElement) return;
    if (!style || !style.isConnected) {
      style = document.createElement("style");
      style.textContent = knownBars + "," + structural + "{display:none!important}";
      (document.head || document.documentElement).appendChild(style);
    }
    for (const node of hidden.keys()) {
      if (!node.isConnected) hidden.delete(node);
      else if (node.style.display !== "none" || node.style.getPropertyPriority("display") !== "important") hide(node);
    }
    if (full) for (const node of document.querySelectorAll(knownBars + "," + structural)) hide(node);
    if (full && scope() === "results") {
      const rows = document.querySelectorAll(containers);
      for (let i=0; i<Math.min(rows.length,60); i++) {
        const row = rows[i];
        if (!hidden.has(row) && !row.querySelector(organic) && sponsored(row)) hide(row);
      }
    }
    if (google || duck) return;
    // Hit-testing catches hashed or frequently changed class names, including
    // elements whose fixed position comes from external stylesheets.
    const w = window.innerWidth, h = window.innerHeight;
    const seen = new Set();
    for (const y of [7,30,56,92,136]) for (const x of [.48,.88,.16]) {
      const node = document.elementFromPoint(w*x,h-y);
      if (node) inspect(node,seen);
    }
    if (!full) return;
    const extra = document.querySelectorAll("[style*='fixed' i],[style*='sticky' i],[class*='float' i],[class*='bottom' i],[id*='bottom' i],[class*='banner' i],[class*='promo' i]");
    for (let i=0;i<Math.min(extra.length,80);i++) if (!hidden.has(extra[i])) inspect(extra[i],seen);
  }

  function http(raw) {
    if (!raw || raw.startsWith("#") || raw.length > 4096) return "";
    try {
      const url = new URL(raw,location.href);
      if (!/^https?:$/.test(url.protocol) || url.username || url.password || url.href === location.href) return "";
      return url.href;
    } catch (_) { return ""; }
  }
  function destination(row,anchor) {
    const href = http(anchor && anchor.getAttribute("href"));
    if ((google || duck) && href) {
      const url = new URL(href);
      if (url.hostname === location.hostname || (google && url.hostname === "www.google.com")) {
        const raw = google && ["/url","/goto"].includes(url.pathname) ? (url.searchParams.get("url") || url.searchParams.get("q") || url.searchParams.get("u")) :
          duck && /^\/l\/?$/.test(url.pathname) ? url.searchParams.get("uddg") : null;
        if (raw && /^https?:\/\//i.test(raw)) return http(raw);
        return google && url.pathname === "/goto" && url.search ? href : "";
      }
    }
    if (baidu) {
      const data = row.getAttribute("data-log");
      let mu;
      if (data && data.length <= 16000) {
        try { mu = JSON.parse(data).mu; } catch (_) {}
      }
      for (const raw of [row.getAttribute("mu"),mu,row.getAttribute("data-landurl"),row.getAttribute("data-url"),
          anchor && anchor.getAttribute("data-landurl")]) {
        if (typeof raw === "string" && /^https?:\/\//i.test(raw)) {
          const target = http(raw);
          if (target && (target.startsWith("https:") || !href)) return target;
        }
      }
    }
    return href;
  }
  function readRow(row) {
    if (row.closest("[hidden],[aria-hidden=true]") || hidden.has(row) || sponsored(row)) return null;
    if (row.isConnected && getComputedStyle(row).display === "none") return null;
    if (bing && row.matches(".b_ans") && row.querySelector(".cht_ans_root,.acf-map__display,#b_wpt_container,.b_genAnswer")) return null;
    if (baidu && /^(recommend_list|note_lead|related_search|new_baikan|sug_|ec_|adv_)/.test(row.getAttribute("tpl")||"")) return null;
    const heading = (google && row.querySelector("a[href] h3, a[href] [role=heading]")) || row.querySelector(google ? "h3,.vvjwJb,.CVA68e,[role=heading]" :
      duck ? "[data-testid='result-title-a'],.result__a,h2" : bing ? "h2,.b_algoheader h3" : "h3,h2,.c-title,.cosc-title,.t,.c-title-text,[data-module=top_title]");
    if (!heading) return null;
    const link = heading.closest("a[href]") || heading.querySelector("a[href]") ||
      row.querySelector(bing ? ".b_algoheader a[href], a.tilk" : "a.c-blocka[href],a.cosc-title-a[href]");
    const href = destination(row,link);
    if (!href) return null;
    let title = text(heading);
    if (!title && heading.nextElementSibling) {
      const sibling = heading.nextElementSibling;
      title = text(sibling);
      if (sibling.nextElementSibling && sibling.nextElementSibling.tagName === "SPAN")
        title += " " + text(sibling.nextElementSibling);
    }
    if (!title) title = text(link);
    if (!title || direct.test(compact(title)) && !!row.querySelector("[data-ad],[class*='promo' i]")) return null;
    if (baidu) title = title.replace(/\s*-\s*(百度百科|百度知道|百度文库)$/, " - $1");
    const selectors = google ? ".VwiC3b,.IsZvec,.aCOpRe,.BNeawe.s3v9rd,.yDYNvb,.ITZIwc,[data-sncf],.s3v9rd" :
      duck ? "[data-result='snippet'],[data-testid='result-snippet'],.result__snippet,.result__body .snippet" :
      bing ? ".b_caption p, .b_lineclamp3,.b_lineclamp2,.b_snippet,.b_paractl,p" :
      ".c-abstract,.c-line-clamp3,.c-line-clamp4,.cos-line-clamp-3,.cos-line-clamp-4,.c-span-last > span,[class*='abstract'],[class*='summary'],[class*='desc_'],p";
    let description = "";
    const video = baidu && row.getAttribute("tpl") === "vid_recommend";
    for (const part of Array.from(row.querySelectorAll(video ? ".c-abstract,.video-description" : selectors)).slice(0,20)) {
      if (heading.contains(part) || part.closest("button,script,style,footer,[hidden]")) continue;
      const value = text(part);
      if (value.length < 8 || value === title || direct.test(compact(value)) || /^\d+(\.\d+)?[万亿]?次播放/.test(value)) continue;
      if (value.length > description.length) description = value;
    }
    if (baidu && title.endsWith("百度百科")) description = description.replace(/^百度百科\s*/,"");
    const item = {title:title.slice(0,140),href,description:description.slice(0,320)};
    if (google && new URL(href).pathname === "/goto") {
      const site = text(row.querySelector(".VuuXrf,.UPmit,.qLRx3b,.yKd8Hd,.HkPQA,.CA5RN,cite"));
      const domain = (site || text(link)).match(/(?:[a-z0-9-]+\.)+[a-z]{2,18}\b/i);
      item.publisher = domain ? domain[0].replace(/^www\./,"") : site.slice(0,60);
    }
    return item;
  }
  // Bing's generated answer is separate from the ten blue links. Copy plain
  // text only, keeping lists and source labels but no interactive controls.
  function readAnswer() {
    const candidates = document.querySelectorAll(".cht_ans_root,#b_pole .b_genAnswer,#b_results .b_genAnswer,.b_genserp_answer,.b_sydAnswer,[data-testid='copilot-answer'],.b_aiAnswer,.b_generative_answer");
    for (const root of Array.from(candidates).slice(0,5)) {
      if (root.closest(paid + ",[hidden],[aria-hidden=true]") || sponsored(root)) continue;
      const refs = [], labels = new Set();
      const sourceNodes = root.querySelectorAll(".md_citlink,.b_citation,a[data-citation],.b_genserp_citation,.cite-source,.citation,[data-testid='citation']");
      for (const ref of Array.from(sourceNodes).slice(0,60)) {
        const name = text(ref.querySelector(".md_citlink__site") || ref).replace(/\+\d+$/,"").trim().slice(0,42);
        const anchor = ref.closest("a[href]") || ref.querySelector("a[href]");
        const url = http(anchor?.getAttribute("href") || ref.getAttribute("data-url"));
        if ((!name && !url) || labels.has(name || url)) continue;
        refs.push({title:name,url});
        labels.add(name || url);
        if (refs.length >= 8) break;
      }
      let words = "", budget = 1700;
      function plain(node,depth) {
        if (--budget < 0 || depth > 35 || words.length > 4800) return;
        if (node.nodeType === 3) { words += node.nodeValue.replace(/\s+/g," "); return; }
        if (node.nodeType !== 1 || node.matches("script,style,noscript,button,svg,video,nav,form,figure,iframe,template,sup,[role=button],[aria-hidden=true]:not(.cht_templ),[hidden],.b_hide,.cht_actions,.cht_header,.cht_disclaimer,.md_citlink,.b_citation,.b_genserp_citation,.citation,.cite-source,[data-testid='citation'],a[data-citation],.fdbk__tud_container")) return;
        const block = /^(P|H[1-6]|BR|LI|UL|OL|TR|DIV|SECTION|ARTICLE)$/.test(node.tagName);
        if (block) words += "\n";
        if (node.tagName === "LI") words += "• ";
        for (let child=node.firstChild; child && budget > 0 && words.length <= 4800; child=child.nextSibling) plain(child,depth+1);
        if (block) words += "\n";
      }
      plain(root,0);
      const body = words.split("\n").map(line=>line.trim()).filter(line => line &&
        !/^(?:sources?|references?|参考来源|来源|AI 摘要|展开|收起|查看更多|Like|Dislike|Show more|Read more|Copilot)[:：\s]*$/i.test(line)).join("\n");
      if (body.length >= 8 && !direct.test(compact(body.slice(0,50)))) return {text:body.slice(0,4200),sources:refs};
    }
    return null;
  }
  function readMap() {
    const candidates = document.querySelectorAll(".acf-map__display img,#b_wpt_container img,.b_loccardans img,#b_results img[src*='/maps/geoplat/'],#b_pole img[src*='/maps/'],img[class*='mapimg' i]");
    for (const img of Array.from(candidates).slice(0,70)) {
      if (img.closest(paid + ",[hidden],.b_ad,.b_adTop,.b_adBottom")) continue;
      const row = img.closest(".b_ans,#b_wpt_container,#b_context,#b_pole");
      if (!row || row.closest(paid)) continue;
      for (const raw of [img.currentSrc,img.getAttribute("src"),img.getAttribute("data-src"),img.getAttribute("data-deferred-src")]) {
        const image = http(raw);
        if (!/^https:\/\/(?:(?:www|cn|m|global)\.)?bing\.com\/maps\/(?:geoplat\/rest\/v1\/imagery\/map\/|api\/staticmap|v1\/staticmap)/i.test(image)) continue;
        const title = text(row.querySelector(".mt_magTitleSection h2,.lmh_title,.b_locTitle,.l_title,.b_magTitle,h2,h3"));
        return {image,title:title.slice(0,80)};
      }
    }
    return null;
  }
  const moreSelector = bing ? "a.sb_pagN,a.sb_fullnpl,a.sb_halfnext,a[rel=next],.b_pag a[title*='下一页']" :
    baidu ? "a.new-nextpage-only,a.new-nextpage,a[rel=next],#page a.n:last-child,#page-controller a[href*='pn=']:last-of-type" :
    google ? "a#pnnext,a[aria-label='Next page'],a[aria-label='下一页'],a[rel=next],#botstuff a[href*='start=']" :
    "a[rel=next],a.result--more__btn[href],a[data-testid='more-results'][href]";
  function pageRows(doc) {
    const candidates = Array.from(doc.querySelectorAll(organic)).slice(0,duck ? 800 : 70);
    if (google) {
      for (const h of Array.from(doc.querySelectorAll("#rso a[href] h3,#search a[href] h3,#main a[href] h3")).slice(0,40)) {
        const root = h.closest("a[href]")?.parentElement?.parentElement;
        if (root && !candidates.includes(root)) candidates.push(root);
      }
    }
    const items = [], seen = new Set();
    for (const row of candidates) {
      const item = readRow(row);
      if (!item || seen.has(item.href) || item.href.length>4096) continue;
      items.push(item);
      seen.add(item.href);
      if (items.length===(duck ? 600 : 30)) break;
    }
    return items;
  }
  const offsetKey = bing ? "first" : baidu ? "pn" : google ? "start" : "s";
  function offsetOf(url) {
    return Math.max(0,Number(url.searchParams.get(offsetKey) || 0) - (bing ? 1 : 0));
  }
  function termOf(url) {
    return baidu ? url.searchParams.get("wd") || url.searchParams.get("word") : url.searchParams.get("q");
  }
  function pageUrl(url,offset) {
    const next = new URL(url.origin + (bing || google ? "/search" : baidu ? "/s" : url.pathname));
    next.searchParams.set(baidu ? url.searchParams.has("word") ? "word" : "wd" : "q", termOf(url));
    next.searchParams.set(offsetKey,String(offset + (bing ? 1 : 0)));
    if (bing) next.searchParams.set("count","20");
    if (baidu) next.searchParams.set("rn","20");
    if (google) next.searchParams.set("num","20");
    return next;
  }
  function nextOffset(doc,url,rows) {
    const current = offsetOf(url);
    const link = http(doc.querySelector(moreSelector)?.getAttribute("href"));
    if (link) {
      const parsed = new URL(link);
      const start = offsetOf(parsed);
      if (termOf(parsed)===termOf(url) && start>current && start<=current+40) return start;
    }
    if (!rows.length || duck) return null;
    if (bing) {
      const count = doc.querySelectorAll("#b_results > .b_algo").length;
      if (count && (count>=5 || doc.querySelector("#progContPlaceHolder,.b_fpage"))) return current + count;
    }
    return current + Math.max(10,rows.length);
  }
  // DuckDuckGo appends ordinary results to the document. Keep its page boundaries
  // in this document, so “上一页” can use the existing rows without a new request.
  let duckTerm = "", starts = [0], index = 0, lastEnd = 0, autoAt = -1, pending = null;
  function moreButton() {
    const button = document.querySelector("button#more-results,button[data-testid='more-results']");
    if (button && !button.form && !button.disabled && !button.closest("a,form,[hidden],.result--ad") &&
        /more results|更多结果|更多結果|顯示更多|加载更多/i.test(text(button))) return button;
    return null;
  }
  function turn(forward) {
    if (!duck || !options.native || scope() !== "results" || document.hidden ||
        termOf(new URL(location.href)) !== duckTerm) return;
    if (!forward && index > 0) { index--; pending = null; }
    else if (forward && starts[index+1]) { index++; pending = null; }
    else if (forward && lastEnd > starts[index]) {
      const wasLoaded = pageRows(document).length > lastEnd;
      const more = !wasLoaded && moreButton();
      if (!wasLoaded && !more) return;
      pending = lastEnd;
      if (more) more.click();
    }
    last = "";
    schedule();
  }
  function read() {
    if (!options.native || scope() !== "results" || location.href.length > 8192) return null;
    const url = location.href;
    const current = new URL(url);
    const verification = /安全验证|安全檢查|captcha|verify (you|that)|are you a robot/i.test(document.title) ||
        !!document.querySelector("#captcha,#b_captcha,#vcode,.verify-wrap,iframe[src*='captcha']");
    let first = pageRows(document), localStart = 0, moreRows = false;
    if (duck && !verification) {
      if (duckTerm !== termOf(current)) {
        duckTerm = termOf(current); starts = [0]; index = 0; pending = null; autoAt = -1;
      }
      if (pending !== null && first.length > pending) {
        starts.push(pending); index++; pending = null;
      }
      const more = moreButton();
      localStart = starts[index];
      lastEnd = starts[index+1] || Math.min(first.length,localStart+30);
      moreRows = lastEnd < first.length || (lastEnd < 600 && !!more);
      first = first.slice(localStart,lastEnd);
      if (more && first.length > 0 && first.length < 20 && autoAt < localStart &&
          !starts[index+1] && pending === null && !document.hidden) {
        autoAt = localStart;
        more.click();
      }
    }
    const empty = !first.length && !!document.querySelector("#b_results .b_no,.b_noResults,.op_noright,.c-result-none,.no-result,.no-results,.no-results__message");
    const items = [], seen = new Set();
    let remaining = 94000;
    for (const item of first) {
      const key = item.href.split("#")[0];
      if (seen.has(key)) continue;
      remaining -= item.title.length + item.href.length + item.description.length + 60;
      if (remaining<0) break;
      items.push(item);
      seen.add(key);
      if (items.length>=30) break;
    }
    const position = nextOffset(document,current,first);
    const next = position ? pageUrl(current,position).href : "";
    const chunk = position ? position-offsetOf(current) : items.length;
    const rich = bing && offsetOf(current)===0 && !verification;
    return {url,items,next,chunk,verification,empty,last:!position,localStart,moreRows,
      answer:rich ? readAnswer() : null, map:rich ? readMap() : null};
  }
  let updateTimer = 0;
  let frame = 0;
  let last = "";
  let delivered = false;
  async function send() {
    updateTimer = 0;
    if (document.hidden && !options.supplement || !publish || !options.native) return;
    const batch = read();
    if (!batch) return;
    const key = JSON.stringify(batch);
    if (last === key) return;
    last = key;
    const accepted = await publish(batch).catch(() => false);
    if (last !== key) return;
    delivered = accepted && batch.items.length > 0;
    if (!accepted) last = "";
  }
  // A moving carousel can mutate style many times per frame. Check the lower
  // edge before painting, but coalesce document-wide scans and result parsing.
  let nextScan = 0, trailingScan = 0, needScan = false;
  function cleanFrame(now) {
    frame = 0;
    if (document.hidden) return;
    const full = needScan && now >= nextScan;
    if (full) {
      needScan = false;
      nextScan = now + 200;
      clearTimeout(trailingScan);
      trailingScan = 0;
    } else if (needScan && !trailingScan) {
      trailingScan = setTimeout(() => {
        trailingScan = 0;
        if (!frame && !document.hidden) frame = requestAnimationFrame(cleanFrame);
      },Math.ceil(nextScan - now));
    }
    clean(full);
  }
  function schedule(changed = true) {
    if (document.hidden && !options.supplement || !scope() && !style) return;
    if (options.filter && !document.hidden) {
      if (changed) needScan = true;
      if (!frame) frame = requestAnimationFrame(cleanFrame);
    }
    if (options.native && publish && !updateTimer && (changed || !delivered)) updateTimer = setTimeout(send,180);
  }
  if (options.filter || (options.native && publish)) {
    const observer = new MutationObserver(records => schedule(records.some(r => r.attributeName !== "style")));
    observer.observe(document, {childList:true,subtree:true,characterData:true,attributes:true,
      attributeFilter:["class","style","hidden","aria-hidden","href","data-log"]});
    for (const event of ["DOMContentLoaded","load","popstate","hashchange","resize","orientationchange","animationend","transitionend"]) {
      window.addEventListener(event,schedule,{passive:true});
    }
    function resume() {
      if (document.hidden) return;
      last=""; delivered=false;
      schedule();
    }
    document.addEventListener("visibilitychange",resume);
    window.addEventListener("pageshow",resume,{passive:true});
    let timer = 0;
    window.addEventListener("scroll",() => {
      if (!timer) timer = setTimeout(() => { timer=0; schedule(false); },120);
    },{passive:true});
    clean(true);
    schedule();
    // A restored document can be complete before the native listener or the
    // stylesheet is ready. Rescan locally without issuing a second web request.
    if (options.native && publish) for (const ms of [500,1350,2850,5500]) {
      setTimeout(() => { if (!delivered || bing) schedule(); },ms);
    }
  }
  if (duck && options.native) read.turn = turn;
  return read;
}
