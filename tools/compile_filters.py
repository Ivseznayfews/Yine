"""Compile a deliberately restricted, non-executable subset of EasyList rules offline.

Usage: python3 tools/compile_filters.py INPUT_DIRECTORY
Files: easylist.txt, easyprivacy.txt and easylistchina.txt.
Source, licence and attribution: app/src/main/assets/licenses/filters.txt
"""
from pathlib import Path
from collections import defaultdict
import json
import re
import sys

SOURCE = Path(sys.argv[1])
OUT = Path(__file__).resolve().parents[1] / "app/src/main/assets/blocker"
host = r"[a-z0-9-]+(?:\.[a-z0-9-]+)+"
domains, third, allow, substrings = set(), set(), set(), set()
prefix = defaultdict(set)
selectors = defaultdict(set)
exceptions = defaultdict(set)

for name in ("easylist", "easyprivacy", "easylistchina"):
    lines = (SOURCE / (name + ".txt")).read_text(encoding="utf8").splitlines()
    assert name in "".join(lines[:6]).lower().replace(" ", "")
    for line in lines:
        if not line or line[0] in "![" or len(line) > 420:
            continue
        # No scriptlets, URL-valued styles, nested selectors or arbitrary CSS declarations.
        if "##" in line or "#@#" in line:
            exception = "#@#" in line
            sites, selector = line.split("#@#" if exception else "##", 1)
            if not re.fullmatch(r"""[a-zA-Z0-9_#.*\[\]=" '^>+~$-]{3,125}""", selector):
                continue
            if not sites and not re.search(r"ad[vs]?[-_\d]|\bad(s|v)?\b|sponsor|advert|adsense|guanggao|banner.?ad|ad(slot|unit|box|block|wrap|vert|service|container)", selector, re.I):
                continue
            if any(not re.fullmatch(host, h) for h in sites.split(",") if h):
                continue
            for h in sites.split(","):
                (exceptions if exception else selectors)[h].add(selector)
            continue
        line = line.lower()
        exception = line.startswith("@@")
        text, _, options = line.removeprefix("@@").partition("$")
        # Do not accidentally make a site- or resource-scoped filter unconditional.
        if options not in ("", "third-party", "3p"):
            continue
        match = re.fullmatch(r"\|\|(" + host + r")\^", text)
        if match:
            (allow if exception else third if options else domains).add(match.group(1))
            continue
        if exception or options:
            continue
        match = re.fullmatch(r"\|\|(" + host + r")(/[-a-z0-9_.?/=%&]{2,160})", text)
        if match:
            prefix[match.group(1)].add(match.group(2))
        elif re.fullmatch(r"/[a-z0-9_./?-]{4,70}", text) and re.search(r"/(ads?[/_.-]|advert|sponsor|adserver|adscript|adbanner|adservice|guanggao)", text):
            substrings.add(text)

# Local high-confidence rules, including common ad slots in Chinese sites.
substrings.update(["/ads/", "/adserver/", "/ad_banner.", "/pagead/", "/adservice/", "/guanggao/"])
selectors[""].update(['ins.adsbygoogle', '[id^="div-gpt-ad-"]', '[data-ad-slot]', '[aria-label="广告"]', '[aria-label="Advertisement"]', '.ad-banner', '.sponsored-ad', '.ad-container'])
domains.difference_update(allow)
third.difference_update(allow | domains)
def groups(table):
    return {k:sorted(v) for k,v in sorted(table.items())}
rules = dict(domains=sorted(domains), third=sorted(third), allow=sorted(allow), paths=groups(prefix),
             substrings=sorted(substrings), hide=groups(selectors), exceptions=groups(exceptions))
rules["count"] = sum(len(table) for table in (domains,third,substrings)) + sum(len(v) for t in (prefix,selectors) for v in t.values())
OUT.mkdir(exist_ok=True,parents=True)
# JSON literal shared by the native client and built-in extension. No downloaded executable code.
(OUT/"rules.js").write_text("const YINE_RULES = "+json.dumps(rules,ensure_ascii=True,separators=(",",":"))+";\n",encoding="utf8")
print("block & cosmetic rules",rules["count"],"hosts",len(domains),"third-party",len(third),"path hosts",len(prefix),"generic",len(substrings),"css",len(selectors[""]))
