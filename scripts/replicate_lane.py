#!/usr/bin/env python3
"""Replicate phoeniXLane exactly against the live deployment."""
import json, urllib.request, urllib.parse, sys, time

ORIGIN = "https://anime-app-l6v5.zai-ai.site"
UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36"

def get(url, timeout=45):
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.status, r.read().decode("utf8", "ignore")

# 1. sources.json -> anime whitelist
st, body = get(f"{ORIGIN}/sources.json")
srcs = json.loads(body)
anime = [s for s in srcs if s.get("animeOnly") or "Anime" in (s.get("tags") or [])]
ids = [s["id"] for s in anime]
labels = set()
for s in anime:
    for v in (s.get("label"), s.get("id")):
        if v:
            import re
            labels.add(re.sub(r"[^a-z0-9]", "", v.lower()))
print(f"sources.json: {len(srcs)} total, {len(anime)} anime, whitelist {len(ids)} ids")
print("anime labels sample:", sorted(labels)[:12])

wl = "&".join(f"source_{i}=on" for i in ids)

# 2. fetch stream from the addon (public origin path — same as lane base #2)
for path in ["series/tmdb:1429:1:1", "series/tt2560140:1:1"]:
    url = f"{ORIGIN}/stream/{path}.json?{wl}"
    t0 = time.time()
    try:
        st, body = get(url, timeout=50)
        data = json.loads(body)
        streams = data.get("streams") or []
        print(f"\n{path}: HTTP {st} in {time.time()-t0:.1f}s, {len(streams)} streams")
        # replicate the merge filter
        def short_provider(name):
            import re
            s = re.sub(r"[\U0001F000-\U0001FAFF\u2190-\u2BFF\uFE0F\u200D]", "", name or "")
            s = re.sub(r"\s+", " ", s).strip()
            s = re.sub(r"[·|\-–—]\s*PhoeniX.*$", "", s, flags=re.I)
            s = re.sub(r"\bPhoeniX\b", "", s, flags=re.I)
            s = re.sub(r"[·|\-–—]+\s*$", "", s).strip()
            return s or "PhoeniX"
        kept, dropped = 0, 0
        for st_ in streams[:200]:
            raw = short_provider(st_.get("name"))
            head = re.split(r"[·|\-–—]", raw)[0] or raw
            n = re.sub(r"[^a-z0-9]", "", head.lower())
            ok = False
            if n:
                for l in labels:
                    if l and (n == l or n.startswith(l) or l.startswith(n)):
                        ok = True
                        break
            if ok:
                kept += 1
            else:
                dropped += 1
                if dropped <= 5:
                    print(f"  DROPPED: name={st_.get('name','')[:70]!r} head={head[:40]!r} n={n[:30]!r}")
        print(f"kept={kept} dropped={dropped}")
        # url presence
        nourl = [s for s in streams if not s.get("url")]
        print(f"streams without url: {len(nourl)}")
        if streams:
            s0 = streams[0]
            print("first stream keys:", list(s0.keys()))
            print("first url:", (s0.get("url") or "")[:120])
    except Exception as e:
        print(f"{path}: ERROR {e}")
