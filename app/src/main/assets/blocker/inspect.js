// An explicit native request, bound to the current top document. Never read text, input values,
// link targets or HTML. All returned selectors and geometry are validated by the native client.
function inspectYinePage(request) {
  "use strict";
  if (window !== top || !document.body || !/^https?:$/.test(location.protocol)) return null;
  const url = location.href;
  if (request.action==="preview") {
    if (document.hidden || document.fullscreenElement || document.activeElement?.matches("textarea,input,[contenteditable=true]"))
      return {url,safe:false};
    const secret=document.querySelectorAll("input[type=password],input[autocomplete*='password' i],input[autocomplete*='one-time-code' i],input[autocomplete*='cc-' i],iframe[allow*='payment' i]");
    for (let i=0;i<Math.min(80,secret.length);i++) {
      if (secret[i].getClientRects().length && getComputedStyle(secret[i]).visibility!=="hidden") return {url,safe:false};
    }
    return {url,safe:secret.length<80};
  }
  if (request.action==="report") {
    const hidden = document.querySelectorAll("[data-yine-filter],[data-yine-search-hidden]");
    let manual=0, feed=0;
    for (let i=0;i<Math.min(5000,hidden.length);i++) {
      const reason=hidden[i].getAttribute("data-yine-filter");
      if (reason==="manual") manual++;
      if (reason==="feed") feed++;
    }
    return {url,hidden:Math.min(5000,hidden.length),manual,feed};
  }
  const rootStop = "body,html,head,main,header,footer,nav,form,textarea,input,select,option,dialog[open],[role=main],[role=search],[role=navigation],[role=toolbar],[contenteditable=true],#b_results,#results,#content_left,#rso,#chaptercontent,#chapterContent,#chapter-content,#chapter_content,#js_content,#articleContent";
  const form = "form,[contenteditable=true],[role=search],[role=dialog],dialog";
  const sensitive = "input:not([type=hidden]),select,textarea,[contenteditable=true],nav,[role=toolbar],a[rel=next],a[rel=prev],audio[controls],video[controls]";
  const safe = node => !!node && node.nodeType===1 && !node.matches(rootStop) && !node.closest(form) &&
    !node.querySelector(sensitive) && !/(?:captcha|password|checkout|payment|login|consent|paywall)/i.test(node.id+" "+node.getAttribute("class"));
  if (request.action==="apply") {
    const q=request.selector;
    if (typeof q!=="string" || q.length>240 || request.url!==url) return null;
    const matches=document.querySelectorAll(q);
    if (matches.length!==1 || !safe(matches[0])) return null;
    const n=matches[0];
    n.setAttribute("data-yine-filter","manual");
    n.style.setProperty("display","none","important");
    if (globalThis.__yine_clean_v5 && typeof globalThis.__yine_clean_v5.remember==="function")
      globalThis.__yine_clean_v5.remember(q);
    return {url,applied:true};
  }
  if (request.action!=="pick" || !Number.isFinite(request.x) || !Number.isFinite(request.y)) return null;
  const vp = window.visualViewport;
  const w = vp ? vp.width : innerWidth, h = vp ? vp.height : innerHeight;
  const ox = vp ? vp.offsetLeft : 0, oy = vp ? vp.offsetTop : 0;
  const allowed = /^(?:div|span|a|img|iframe|ins|aside|section|article|figure|picture|ul|ol|li|dl|dt|dd|p|table|tbody|tr|td|video|canvas|object|embed|button|label|i|b|strong|small|h[1-6]|[a-z][a-z0-9]{1,24}-[a-z0-9-]{1,30})$/;
  const valid = s => /^[a-zA-Z_][a-zA-Z0-9_-]{0,63}$/.test(s) &&
    !/^(?:active|focus|hover|disabled|selected|open|hidden|visible|show|loading|fixed|sticky|absolute|on|off|container|row|column|left|right|center|top|bottom|content|main|app|root)$/i.test(s);
  const unique = (q,n) => {
    if (q.length>240) return false;
    const matches=document.querySelectorAll(q);
    return matches.length===1 && matches[0]===n;
  };
  function selector(n) {
    const tail=[];
    for (let parent=n;parent && tail.length<7;parent=parent.parentElement) {
      if (parent===document.body) {
        const q=["body",...tail].join(">");
        return tail.length && unique(q,n) ? q : "";
      }
      const tag=parent.localName;
      if (valid(parent.id)) {
        const q=["#"+parent.id,...tail].join(">");
        if (unique(q,n)) return q;
      }
      const classes=Array.from(parent.classList).slice(0,12).filter(valid).slice(0,3);
      for (let i=1;i<=classes.length;i++) {
        const q=[(allowed.test(tag) ? tag : "")+"."+classes.slice(0,i).join("."),...tail].join(">");
        if (unique(q,n)) return q;
      }
      if (!allowed.test(tag)) return "";
      let count=1,steps=0;
      for (let at=parent.previousElementSibling;at;at=at.previousElementSibling) {
        if (++steps>800) return "";
        if (at.localName===tag) count++;
      }
      tail.unshift(tag+":nth-of-type("+count+")");
    }
    return "";
  }
  const list=[];
  let node=document.elementFromPoint(ox+w*request.x,oy+h*request.y);
  for (let i=0;node && i<9 && list.length<5;i++,node=node.parentElement) {
    if (node.matches(rootStop) || node.closest(form)) break;
    if (!safe(node)) continue;
    const box = node.getBoundingClientRect();
    if (box.width<4 || box.height<4 || box.height>h*1.7 || box.width>w*1.7) continue;
    const rect = [Math.max(0,(box.left-ox)/w),Math.max(0,(box.top-oy)/h),
      Math.min(1,(box.right-ox)/w),Math.min(1,(box.bottom-oy)/h)];
    if ((rect[2]-rect[0])*(rect[3]-rect[1])>.91) continue;
    const q=selector(node);
    if (q && !list.some(item=>item.selector===q)) list.push({selector:q,rect});
  }
  return {url,list};
}
