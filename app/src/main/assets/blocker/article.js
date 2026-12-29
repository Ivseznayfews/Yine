// An on-demand, text-only snapshot of the top document. No storage, requests or form values.
function yineArticle(novel) {
  "use strict";
  if (window !== top || !/^https?:$/.test(location.protocol) || !document.body) return null;
  const clean = text => String(text || "").replace(/[\s\u200b-\u200f\ufeff]+/g," ").trim();
  const hidden = "form,button,input,select,option,textarea,template,script,style,noscript,iframe,canvas,video,audio,svg,[hidden],[inert],[role=dialog],[aria-hidden=true],[contenteditable]:not([contenteditable=false]),[data-ad-slot],.advertisement,.sponsored,.share-buttons,.related-posts,.comments";
  const skip = hidden + ",nav,footer,aside,[role=navigation],[role=banner],[role=complementary],[role=contentinfo]" +
    (novel ? ",a,header,.breadcrumbs,.breadcrumb,.chapter-nav,.chapter-control,.read-tools,.recommend,.book-info,.bottem1,.bottem2" : "");
  const story = "#chaptercontent,#chapterContent,#chapter-content,#chapter_content,#read-content,#readcontent,#BookText,.read-content,.read_content,.chapter-content,.chapter_content,.chapterContent,.book-content,.novel-content,.showtxt,.yd_text2";
  const roots = Array.from(document.querySelectorAll((novel ? story + ",#content," : "") +
    "article,main,[role=main],[itemprop=articleBody],.article-content,.post-content,.entry-content,#articleContent,#js_content")).slice(0,32);
  const visible = node => {
    if (node.closest(skip) || !node.getClientRects().length) return false;
    const css = getComputedStyle(node);
    return css.display !== "none" && css.visibility !== "hidden" && css.opacity !== "0";
  };
  let root = document.body, best = 0;
  for (const candidate of roots) {
    if (!visible(candidate)) continue;
    const count = candidate.querySelectorAll("p,blockquote,li,pre").length;
    let size = Math.min(candidate.textContent.length,500000);
    if (candidate.matches("main,[role=main]") && candidate.querySelector("article")) size *= 0.45;
    const score = count * 60 + size + (novel && size > 0 ? (candidate.matches(story) ? 1500000 : candidate.id === "content" ? 100000 : 0) : 0);
    if (score > best) { best = score; root = candidate; }
  }
  const heading = (novel && document.querySelector(".chapter-title,.chapter_name,.bookname h1,h1.title,h1#title")) ||
    root.querySelector("h1") || document.querySelector("h1");
  let title = clean(heading && heading.getClientRects().length && !heading.closest(hidden) ? heading.innerText : document.title).slice(0,140);
  const chapters = { name:"", list:[] };
  if (novel) {
    const nameNode = document.querySelector('meta[property="og:novel:book_name"],meta[name="book-name"],meta[property="og:book_name"]');
    const fallback = document.querySelector(".book-name,.book-title,.bookname a,[itemprop=bookName]");
    chapters.name = clean((nameNode && nameNode.content) || (fallback && fallback.innerText) ||
      (document.title.match(/《([^》]{1,80})》/) || [])[1]).slice(0,90);
    const seen = new Set();
    const anchors = document.querySelectorAll("a[href],link[rel=prev],link[rel=next]");
    for (let i=0; i<Math.min(anchors.length,6500); i++) {
      const a = anchors[i];
      if (a.closest(hidden) || a.hasAttribute("download")) continue;
      let value;
      try { value = new URL(a.href); } catch (_) { continue; }
      if (value.origin !== location.origin || !/^https?:$/.test(value.protocol) ||
          value.username || value.password || value.href.length > 1024) continue;
      value.hash = "";
      const url = value.href;
      const label = clean(a.innerText || a.title || a.getAttribute("aria-label")).slice(0,100);
      const simple = label.toLowerCase().replace(/[\s<>《》«»‹›→←【】「」\[\]：:]+/g,"");
      const same = url === location.href.split("#")[0];
      if (!same && /^(上一?[章节回頁页]|前一?[章节回頁页]|prev(ious)?(chapter|page)?)$/.test(simple)) chapters.prev = url;
      else if (!same && /^(下一?[章节回頁页]|后一?[章节回頁页]|next(chapter|page)?)$/.test(simple)) chapters.next = url;
      else if (!same && /^(返回|回到|查看|全部|展开|本书|小说)?(章节|章節|小说)?(目录|目錄|列表)|^(contents|tableofcontents|chapters)$/.test(simple)) chapters.index = url;
      else if (!same && a.relList.contains("next") && !chapters.next) chapters.next = url;
      else if (!same && a.relList.contains("prev") && !chapters.prev) chapters.prev = url;
      else if (label && !seen.has(url) && chapters.list.length < 3000 &&
          (/^(第.{1,16}[章節节卷回话話篇部]|[序楔]章|番外|尾声|后记|chapter\s*[0-9ivxl]+)/i.test(label) ||
           a.closest(".chapter-list,.chapterlist,.volume-list,.chapters,.listmain,.book-list,#chapterList,#list dd,[data-chapter]"))) {
        chapters.list.push([label,url]);
        seen.add(url);
      }
    }
    chapters.directory = root === document.body && chapters.list.length >= 2 &&
      !chapters.next && !chapters.prev && !document.querySelector(story);
  }
  const lang = (root.lang || document.documentElement.lang || "").slice(0,24);
  const paragraphs = [];
  let size = 0, scanned = 0, limited = false;
  function add(s) {
    s = clean(s);
    if (s.length < (novel ? 1 : 2) || (s === title && !paragraphs.length) || (!novel && paragraphs[paragraphs.length-1] === s)) return;
    if (size >= 240000 || paragraphs.length >= 1500) { limited = true; return; }
    while (s && !limited) {
      if (size >= 240000 || paragraphs.length >= 1500) { limited = true; break; }
      const part = s.slice(0,Math.min(2400,240000-size));
      paragraphs.push(part);
      size += part.length;
      s = s.slice(part.length);
    }
  }
  // Use text nodes so display:none descendants, hidden accessibility text and
  // controls inside ordinary paragraphs cannot leak into saved articles.
  const walker = document.createTreeWalker(root,NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT);
  let last = null, line = "";
  while (walker.nextNode() && !limited) {
    if (++scanned > 40000) { limited=true; break; }
    const node = walker.currentNode, parent = node.parentElement;
    if (node.nodeType === Node.ELEMENT_NODE) {
      if (node.tagName === "BR" && line && visible(node)) { add(line); line = ""; last = null; }
      continue;
    }
    if (!parent || !node.nodeValue.trim() || !visible(parent)) continue;
    const block = parent.closest("p,h1,h2,h3,h4,h5,h6,li,blockquote,pre,dt,dd,figcaption,tr,div,section,article,main") || parent;
    if (last !== block) { add(line); line = ""; last = block; }
    const raw = node.nodeValue;
    if (raw.length > 240000) limited = true;
    line += raw.slice(0,240000);
    if (line.length >= 240000) break;
  }
  if (line.length >= 240000) limited = true;
  if (line.length && size < 240000) { const cut = limited; limited=false; add(line); limited = limited || cut; }
  return {url:location.href,title,lang,paragraphs,limited,chapters:novel ? chapters : undefined};
}
