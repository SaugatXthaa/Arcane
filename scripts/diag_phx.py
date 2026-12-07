#!/usr/bin/env python3
"""Diagnose the PhoeniX lane: fribb mapping -> addon stream query -> filter check."""
import json, urllib.request, sys

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126 Safari/537.36"
REMOTE = "https://ignatiusphoenix-7u20.onrender.com"

def get(url, timeout=25):
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read()

def get_json(url, timeout=25):
    return json.loads(get(url, timeout))

anilist_ids = [int(x) for x in sys.argv[1:]] or [16498, 21, 101922]

# 1. fribb mini index
print("fetching fribb anime-list-mini ...")
fribb = get_json("https://raw.githubusercontent.com/Fribb/anime-lists/master/anime-list-mini.json")
by_aid = {e.get("anilist_id"): e for e in fribb if e.get("anilist_id") is not None}
print("fribb entries:", len(fribb))

# 2. addon sources.json classification
print("fetching addon sources.json ...")
try:
    sources = get_json(REMOTE + "/sources.json")
    anime = [s for s in sources if s.get("animeOnly") or "Anime" in (s.get("tags") or [])]
    print("sources total:", len(sources), "| anime-classified:", len(anime))
    print("anime ids sample:", [s["id"] for s in anime[:15]])
except Exception as e:
    print("sources.json FAIL:", e)
    anime = []

whitelist = "&".join(f"source_{s['id']}=on" for s in anime)

for aid in anilist_ids:
    print(f"\n=== AniList {aid} ===")
    e = by_aid.get(aid)
    if not e:
        print("no fribb entry"); continue
    imdb = (e.get("imdb_id") or [None])[0]
    tmdb_tv = (e.get("themoviedb_id") or {}).get("tv")
    tmdb_movie = (e.get("themoviedb_id") or {}).get("movie")
    season = (e.get("season") or {}).get("tmdb") or 1
    print("fribb:", json.dumps({k: e.get(k) for k in ("imdb_id", "themoviedb_id", "season")}))
    paths = []
    if tmdb_tv: paths.append(f"series/tmdb:{tmdb_tv}:{season}:1")
    if imdb: paths.append(f"series/{imdb}:{season}:1")
    if tmdb_movie: paths.append(f"movie/tmdb:{tmdb_movie}")
    for p in paths:
        url = f"{REMOTE}/stream/{p}.json?{whitelist}"
        try:
            data = get_json(url, timeout=90)
            streams = data.get("streams", [])
            print(f"path {p}: {len(streams)} streams")
            names = {}
            for s in streams[:80]:
                n = (s.get("name") or "")[:60]
                names[n] = names.get(n, 0) + 1
            for n, c in list(names.items())[:25]:
                print("   ", c, "x", n)
        except Exception as ex:
            print(f"path {p}: FAIL {ex}")
