// Shared page cleanup for Gecko's isolated content script and System WebView.
// The native side supplies only the current host's validated, non-executable selectors.
function installYineGuard(options) {
  "use strict";
  if (window !== top || !/^https?:$/.test(location.protocol) || !options ||
      options.host !== location.hostname.toLowerCase().replace(/\.+$/,"")) return;
  const strong = options.enhanced === true;
  const user = Array.isArray(options.selectors) ? options.selectors.slice(0,50) : [];
  const key = "__yine_clean_v5";
  if (globalThis[key]) return;
  Object.defineProperty(globalThis,key,{value:Object.freeze({remember(q) {
    if (typeof q==="string" && q.length<=240 && user.length<50 && !user.includes(q)) {
      user.push(q);
      if (!strong && user.length===1) watch(document);
      schedule(true);
    }
  }})});
  const attr = "data-yine-filter";
  const prohibited = "html,body,head,main,header,footer,nav,form,input,textarea,select,option,dialog[open],[role=main],[role=navigation],[role=search],[role=toolbar],[contenteditable=true],#results,#content_left,#b_results,#b_content,#rso,#chaptercontent,#chapterContent,#chapter-content,#chapter_content,#js_content,#articleContent";
  const controls = "input:not([type=hidden]):not([type=button]):not([type=image]),textarea,select,[contenteditable=true],[role=searchbox],video[controls],audio[controls],a[rel=next],a[rel=prev],[role=toolbar],nav";
  const identityGuard = /(?:captcha|recaptcha|turnstile|consent|cookie[-_]?banner|payment|paywall|subscribe[-_]?wall|login|sign[-_]?in|checkout|video[-_]?player|player[-_]?control|chapter[-_]?(?:nav|control)|read[-_]?(?:menu|tool)|pagination|comment[-_]?form|map[-_]?(?:ctrl|control))\b/i;
  const protectedText = /(?:隐私政策|隐私协议|隐私设置|接受所有|同意并继续|个人信息保护|验证身份|滑块验证|人机验证|输入验证码|扫码登录|登录后(?:继续|阅读|观看)|登录即代表|开通会员|会员专享|付费阅读|订阅本章|购买章节|解锁本章|观看广告.{0,5}解锁|下一章|上一章|章节目录|下一页.{0,6}上一页|cookie(?:settings|preferences|policy)|signinto|verifyyouarehuman|acceptallcookies)/i;
  const strictSlots = "[data-ad-slot],[data-ad-client],ins.adsbygoogle,[id^='div-gpt-ad-'],[data-google-query-id],iframe[id^='google_ads_iframe'],iframe[src*='doubleclick.net/pagead/'],[aria-label='广告'],[aria-label='廣告'],[aria-label='Advertisement' i],.ad-banner,.sponsored-ad,.advertisement,.ad-container,.ad-placeholder,.guanggao,.ad-wrap,.ad-wrapper,.ad-overlay,.float-ad,.ad-float,.floating-ad,.adsbygoogle,.reader-ad,.chapter-ad,.chapter-ads,.book-ad,.content-ad,.bottom-ad,.top-ad,.splash-ad,.interstitial-ad,.ad-popup,.ad-mask,.ad-backdrop,[data-ad-type],[data-ad-unit],[data-advertisement]";
  const candidates = strictSlots + ",[style*='fixed' i],[style*='sticky' i],[style*='z-index' i],[role=dialog],[aria-modal=true],[class*='banner' i],[class*='popup' i],[class*='invoke' i],[class*='float' i],[class*='openapp' i],[class*='open-app' i],[class*='download' i],[class*='promo' i],[class*='tuiguang' i],[id*='banner' i],[id*='float' i],[id*='promo' i],[id*='popup' i],[id*='download' i],[id*='openapp' i],a[href*='.apk' i],a[href^='baiduboxapp:'],a[href^='microsoftbing:'],a[href^='intent:'],[data-invoke-sflink]";
  const slotId = /(?:^|[-_ ])(?:ads?|adverts?|adslot|adsense|advertising|advertisement|adwrap|adbox|adblocker-slot|adbar|adunit|adverts|adzone|adview|adcode|adimg|guanggao|tuiguang|sponsored)(?:$|[-_ 0-9])/i;
  const promoId = /app[-_ ]?(?:install|download|banner|call|invoke|launch|open|promo|upsell)|(?:download|launch|invoke|open|call)[-_ ]?app|smart[-_ ]?banner|popup[-_ ]?(?:ad|red)|(?:bottom|top|float)[-_ ]?(?:advert|banner|promo|ad\b)|red[-_ ]?packet|promo[-_]?(?:bar|banner|float)|open[-_]?(?:client|box)|hongbao/i;
  const promo = /领取.{0,5}(?:红包|现金|福利|礼包)|(?:限时|新人|专属|领|抽|抢|拆|送)(?:大额|免费|现金|新人)?红包|红包.{0,6}(?:领取|提现|领不停)|立即测运|下载.{0,8}(?:赚钱|领现金|送好礼)|玩游戏赢|免费试玩|一刀满级|海量小说免费看|去广告看全集|极速版领|智能精准匹配内容|无痕搜索|adchoices|sponsoredby/i;
  const invoke = /(?:打开|下载|安装|唤起|启动|立即体验|前往|进入|使用|跳转至)(?:手机|官方|免费)?(?:[\u4e00-\u9fff]{0,9})?(?:app|客户端|应用)(?:内|中|看|阅读|查看|继续|打开|浏览|下载|领取)?|(?:app|客户端|应用)(?:内|中|里)(?:打开|查看|阅读|继续|浏览|访问|看全文)|(?:去|到)(?:百度|知乎|今日头条|贴吧|小红书|微博|番茄小说|起点读书|哔哩哔哩)(?:打开|看|阅读|查看|浏览)|(?:打开|下载)(?:百度|必应|知乎|小红书|今日头条|微博|贴吧|哔哩哔哩)|(?:open|continue|view|read)(?:in|on)(?:the)?(?:[a-z]{0,14})app\b|(?:get|download|install|try)(?:the|our)?(?:[a-z]{0,12})app\b/i;
  const cta = /(?:立即|点击|免费|一键|安全|极速|马上|高速|前往|继续|去|抢先)(?:下载|安装|领取|体验|打开|注册|试玩|参与|测运|提现|启动|赚钱)|下载客户端|downloadnow|installnow|playnow|claimnow|openinapp/i;
  const label = /^(?:广告|廣告|广告推广|推广|商业推广|商业广告|赞助|赞助内容|广告位|广告服务|ad|ads|sponsored|advertisement|promoted)$/i;
  const appLinks = "a[href^='intent:'],a[href^='market:'],a[href^='baiduboxapp:'],a[href^='microsoftbing:'],a[href^='zhihu:'],a[href^='sinaweibo:'],a[href*='.apk' i],a[href*='apps.apple.com/'],a[href*='play.google.com/store/apps/'],[data-invoke-sflink]";
  const close = "[aria-label*='关闭'],[aria-label*='close' i],[class*='close' i],[id*='close' i],[class*='dismiss' i],[title='关闭'],[data-dismiss]";
  const roots = new Set([document]);
  const promoted = "[data-sponsored=true i],[data-promoted=true i],[data-ad-type='feed'],[data-type='ad'],[data-type='advertisement'],[data-testid='ad-card'],[data-testid='promoted-post'],.feed-ad,.sponsored-card,.ad-card";
  const rowSelector = "article,[role=article],[role=listitem],.feed-item,.feed-card,.news-item,.recommend-item,.video-card,.post-card,[data-feed-item],.feed>li,[role=feed]>div";
  const feedSelectors = promoted+","+rowSelector;
  const paidLabel = /^(?:广告|廣告|广告推广|商业推广|品牌推广|推广|推廣|赞助内容|贊助內容|赞助商(?:广告|提供)|sponsored(?:content|post|links?)?|advertisement|promoted(?:post)?)[·•]?$/i;
  const feedLabels = "small,span,em,i,label,[aria-label],[data-ad-label],[class*='badge' i],[class*='sponsor' i],[class*='ad-label' i]";
  function sponsoredCard(node) {
    if (!node.matches(feedSelectors) || node.closest("nav,header,footer,form,dialog,[role=dialog],#b_results,#results,#content_left,#rso") ||
        node.querySelector("article,[role=article],[role=feed],main,form,.article-body,[itemprop=articleBody],.chapter-content")) return false;
    const content=node.textContent || "";
    if (content.length>950 || protectedText.test(compact(content)) || isProtected(node)) return false;
    if (node.matches(promoted)) return true;
    // A badge belongs to a short linked card. Body text, titles and standalone topic mentions are not badges.
    if (!node.querySelector("a[href],[role=link]") || node.querySelectorAll("h1,h2,h3,h4").length>1 ||
        node.querySelectorAll("a[href]").length>6) return false;
    if (paidLabel.test(compact(node.getAttribute("data-ad-label")))) return true;
    const marks=node.querySelectorAll(feedLabels);
    for (let i=0;i<Math.min(marks.length,38);i++) {
      const mark=marks[i];
      if (mark.closest("p,h1,h2,h3,h4,h5,h6,blockquote,code,figcaption,button,.title,.summary,.excerpt,.description,.abstract,.snippet") ||
          mark.querySelector("a,img,button")) continue;
      const explicit=mark.getAttribute("data-ad-label") || mark.getAttribute("aria-label");
      if (paidLabel.test(compact(explicit))) return true;
      const raw=mark.textContent || "";
      if (raw.length>60 || !paidLabel.test(compact(raw))) continue;
      if (mark.closest("a") && !mark.matches("small,[class*='badge' i],[class*='ad-label' i]") &&
          !node.querySelector("h2,h3,h4,img,picture")) continue;
      if (mark.matches("small,em,[class*='badge' i],[class*='label' i],[class*='sponsor' i]") ||
          node.querySelector("h2,h3,h4,img,picture")) return true;
    }
    return false;
  }
  const compact = value => String(value || "").replace(/[\s\u200b-\u200f\u202a-\u202e\u2060\ufeff]+/g,"").slice(0,490);
  const identity = node => [node.id,node.getAttribute("class"),node.getAttribute("data-type"),node.getAttribute("data-module")].join(" ").slice(0,350);
  const isProtected = node => !node || !node.isConnected || node.matches(prohibited) ||
    identityGuard.test(identity(node)) || !!node.closest("form,[contenteditable=true],[role=search]") ||
    !!node.querySelector(controls);
  const pageLock = /^(?:hidden|clip)$/;
  let repaired = false;
  let repairScheduled = false;
  const pending = new Set();
  const muted = new WeakMap();
  function restoreScroll() {
    repairScheduled=false;
    if (repaired || !document.body || document.fullscreenElement) return;
    // A genuine consent/checkout/login dialog must keep its own scroll and focus behavior.
    const modal = document.querySelectorAll("dialog[open],[aria-modal=true],[role=dialog],input[type=password],iframe[src*='captcha']");
    for (let i=0;i<Math.min(modal.length,15);i++) {
      if (!modal[i].closest("["+attr+"]") && modal[i].getClientRects().length) return;
    }
    if (Math.max(document.documentElement.scrollHeight,document.body.scrollHeight) <= innerHeight+60) return;
    for (const root of [document.documentElement,document.body]) {
      if (pageLock.test(getComputedStyle(root).overflowY)) {
        root.style.setProperty("overflow-y","auto");
        repaired = true;
      }
    }
  }
  function hide(node,reason) {
    if (!node || !node.isConnected || node.matches(prohibited)) return;
    if (!muted.has(node)) muted.set(node,{reason,display:node.style.getPropertyValue("display"),
      priority:node.style.getPropertyPriority("display")});
    if (node.getAttribute(attr) !== reason) node.setAttribute(attr,reason);
    if (node.style.display !== "none" || node.style.getPropertyPriority("display") !== "important")
      node.style.setProperty("display","none","important");
  }
  function dismissOverlay(node,reason,modal) {
    hide(node,reason);
    if (!modal) return;
    for (const adjacent of [node.previousElementSibling,node.nextElementSibling]) {
      if (!adjacent || !adjacent.matches(".ad-mask,.ad-backdrop,.promo-mask,.ad-shade,.advert-mask,.app-invoke-mask,[data-ad-backdrop]")) continue;
      if (!isProtected(adjacent) && !compact(adjacent.textContent) && !adjacent.querySelector("iframe,a,button"))
        hide(adjacent,"mask");
    }
    if (!repairScheduled) {repairScheduled=true; requestAnimationFrame(restoreScroll);}
  }
  function userRules() {
    for (const selector of user) {
      try {
        const matches = document.querySelectorAll(selector);
        if (matches.length>40) continue;
        for (const item of matches) if (!item.hasAttribute(attr) && !isProtected(item)) hide(item,"manual");
      } catch (_) {}
    }
  }
  function inspect(node) {
    if (!node || node.nodeType !== 1 || node.hasAttribute(attr) || node.matches(prohibited) ||
        node.matches("script,link,style,meta,noscript,br,svg,path,source")) return;
    const id = identity(node);
    if (sponsoredCard(node)) { hide(node,"feed"); return; }
    const slot = node.matches(strictSlots);
    const css = getComputedStyle(node);
    const fixed = css.position==="fixed" || css.position==="sticky";
    const absolute = css.position==="absolute" && (Number(css.zIndex)>2 || !!node.closest("[role=dialog]"));
    if (!slot && !fixed && !absolute && !promoId.test(id) && !slotId.test(id)) return;
    if (isProtected(node)) return;
    if (slot && !node.matches(".ad-mask,.ad-backdrop")) {
      if ((node.textContent || "").length<1800 && !protectedText.test(compact(node.textContent))) {
        const modal=fixed && node.matches(".ad-overlay,.ad-popup,.interstitial-ad,.splash-ad") &&
          !!node.querySelector(close);
        dismissOverlay(node,"slot",modal);
      }
      return;
    }
    if (css.visibility==="hidden" || css.display==="none" || css.opacity==="0") return;
    const box = node.getBoundingClientRect();
    if (box.width<22 || box.height<13 || box.bottom<0 || box.top>innerHeight || box.left>innerWidth || box.right<0) return;
    const floating = fixed || absolute;
    const txt = node.textContent || "";
    if (txt.length>1250) return;
    let copy = compact(txt) + compact(node.getAttribute("aria-label")) + compact(node.getAttribute("title"));
    const extras = node.querySelectorAll("img[alt],a[title],[aria-label]");
    for (let i=0;i<Math.min(6,extras.length);i++) copy+=compact(extras[i].alt || extras[i].title || extras[i].getAttribute("aria-label"));
    if (protectedText.test(copy)) return;
    const action = node.matches(appLinks) || !!node.querySelector(appLinks);
    const dismiss = node.matches(close) || !!node.querySelector(close) || /[×✕✖]/.test(copy);
    const image = !!node.querySelector("img,iframe,picture,[class*='logo' i],[class*='icon' i]");
    const button = node.matches("button,a,[role=button]") || !!node.querySelector("button,a,[role=button]");
    let marked = label.test(copy);
    const labels = node.querySelectorAll("span,small,em,i,label,[aria-label]");
    for (let i=0;!marked && i<Math.min(18,labels.length);i++) {
      const tag = labels[i];
      if (!tag.childElementCount && !tag.closest("p,h1,h2,h3")) marked = label.test(compact(tag.textContent)) ||
        label.test(compact(tag.getAttribute("aria-label")));
    }
    const named = promoId.test(id) || slotId.test(id);
    const install = invoke.test(copy) || action && cta.test(copy);
    const offer = promo.test(copy) && (cta.test(copy) || dismiss || action || button);
    const advert = marked && (image || button || dismiss || named);
    // Require two independent signals for unlabelled, randomly named overlays.
    const plausible = (install && (action || dismiss || button || named || image)) || offer ||
      advert || (named && (install || action || (cta.test(copy) && (dismiss || image)))) ||
      (floating && dismiss && image && cta.test(copy) && (action || /下载|安装|领取|试玩|installnow/i.test(copy)));
    if (!plausible || (!floating && !(named && (install || offer || advert)))) return;
    if (box.height > innerHeight * .72 && !dismiss && !(advert && action)) return;
    dismissOverlay(node,install ? "app" : "promo",floating && box.width>innerWidth*.65 &&
      box.height>innerHeight*.28 && dismiss);
  }
  function examine(node,seen) {
    for (let i=0;node && i<9 && node !== document.body && node !== document.documentElement;i++,node=node.parentElement) {
      if (seen.has(node)) return;
      seen.add(node);
      const shadow = node.shadowRoot;
      if (shadow && roots.size<12 && !roots.has(shadow)) {
        roots.add(shadow);
        watch(shadow);
        queue.add(shadow);
        needScan=true;
      }
      inspect(node);
    }
  }
  let next=0, frame=0, timer=0, needScan=true;
  const queue = new Set();
  function scan(now) {
    frame=0;
    if (document.hidden) return;
    if (now < next) {
      if (!timer) timer=setTimeout(()=>{timer=0;schedule();},Math.ceil(next-now));
      return;
    }
    next=now+155;
    // Do not fight an ad script inside a mutation microtask. Limit re-hiding to each scan.
    for (const item of pending) {
      if (!item.isConnected) continue;
      const old=muted.get(item);
      if (old && old.reason!=="manual" && (isProtected(item) || (old.reason==="feed" && !sponsoredCard(item)))) {
        item.style.setProperty("display",old.display,old.priority);
        item.removeAttribute(attr);
        muted.delete(item);
      } else if (old) hide(item,old.reason);
      else if (item.getAttribute(attr)==="manual") hide(item,"manual");
    }
    pending.clear();
    if (user.length && needScan) userRules();
    const tasks = Array.from(queue);
    queue.clear();
    const full = needScan && !tasks.length;
    needScan=false;
    if (!strong || !document.documentElement) return;
    const seen=new Set();
    if (full) {
      for (const root of roots) {
        if (root.host && !root.host.isConnected) { roots.delete(root); continue; }
        tasks.push(root);
      }
    }
    let budget=210;
    for (const root of tasks) {
      if (--budget<0) break;
      if (root.nodeType===1 && root.isConnected) examine(root,seen);
      if (!root.querySelectorAll || !root.isConnected) continue;
      const found = root.querySelectorAll(candidates+","+feedSelectors);
      for (let i=0;i<found.length && --budget>=0;i++) examine(found[i],seen);
    }
    // Include stylesheet-positioned ads and open shadow DOM without walking the whole page.
    const w=innerWidth,h=innerHeight;
    if (w && h) for (const [x,y] of [[.48,15],[.18,57],[.86,48],[.5,110],[.5,h*.49],[.12,h-20],[.72,h-42],[.92,h*.34]]) {
      const node=document.elementFromPoint(w*x,h-y);
      if (node) {
        examine(node,seen);
        if (node.shadowRoot && node.shadowRoot.elementFromPoint) examine(node.shadowRoot.elementFromPoint(w*x,h-y),seen);
      }
    }
    if (needScan) schedule();
  }
  function schedule(full=false) {
    if (full) { needScan=true; queue.clear(); }
    if (!document.hidden && !frame && !timer) frame=requestAnimationFrame(scan);
  }
  const observer = new MutationObserver(records=>{
    if (document.hidden) return;
    let changed=false;
    for (const r of records) {
      const target = r.target;
      // Virtualized lists often reuse the same node for an ordinary story after an ad.
      const card=(target.nodeType===1 ? target : target.parentElement)?.closest("[data-yine-filter=feed]");
      if (card && muted.has(card) && pending.size<100 && r.attributeName!==attr && r.attributeName!=="style") {
        pending.add(card);
        schedule();
      }
      if (target.nodeType===1 && (muted.has(target) || target.getAttribute(attr)==="manual")) {
        if (r.type==="childList" || !target.hasAttribute(attr) || target.style.display!=="none" ||
            target.style.getPropertyPriority("display")!=="important") {
          if (pending.size<100) pending.add(target);
          schedule();
        }
        continue;
      }
      if (r.attributeName===attr) continue;
      changed=true;
      if (queue.size >= 36) { schedule(true); return; }
      if (r.type==="childList" && r.addedNodes.length) {
        for (let i=0;i<Math.min(35,r.addedNodes.length);i++) {
          const node=r.addedNodes[i];
          queue.add(node.nodeType===1 ? node : target);
        }
        if (r.addedNodes.length>35) { schedule(true); return; }
      } else queue.add(target.nodeType===1 ? target : target.parentElement || document);
    }
    if (changed) { needScan=true; schedule(); }
  });
  function watch(root) {
    observer.observe(root,{subtree:true,childList:true,attributes:true,characterData:true,
      attributeFilter:["style","class","id","href","aria-label","data-ad-slot","data-ad-client","data-ad-type",
        "data-type","data-ad-label","data-sponsored","data-promoted","data-testid","hidden",attr]});
  }
  if (!strong && !user.length) return;
  watch(document);
  for (const event of ["DOMContentLoaded","load","resize","popstate","pageshow","orientationchange","transitionend","animationend"])
    window.addEventListener(event,()=>schedule(true),{passive:true});
  document.addEventListener("visibilitychange",()=>{ if (!document.hidden) schedule(true); });
  document.addEventListener("scroll",()=>schedule(),{passive:true});
  schedule(true);
}
