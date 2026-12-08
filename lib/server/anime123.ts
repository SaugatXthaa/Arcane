/**
 * 123Anime lane (123animehub.cc) — permanent port of the dango 123Anime
 * provider (registry v76, 123anime-1.0.1.mjs), anime-only.
 *
 *   1. /ajax/film/search?keyword={title} → HTML items (slugs)
 *   2. /ajax/episode/info?epr={slug}/1/10&ts=00{n} → embed target
 *   3. play2.echovideo.ru/hs/{part} → id="sources" JSON → HLS master
 *      (the hs route is the site's HARDSUB variant — Japanese audio with
 *      burned-in English subs; the sbv2 route is the soft-sub variant)
 */

import { cacheGet2, cacheSet2, similarity, UA, type ResolvedServer } from "./util";
import { cfFetch } from "./cfhttp";

const BASE = "https://123animehub.cc";

async function matchSlug(titles: string[]): Promise<string | null> {
  const key = `a123:slug:${titles.join("|").slice(0, 80)}`;
  const cached = cacheGet2<string>(key);
  if (cached) return cached;
  for (const t of titles) {
    try {
      const res = await cfFetch(`${BASE}/ajax/film/search?sort=year%3Adesc&keyword=${encodeURIComponent(t)}`, {
        headers: { "User-Agent": UA, "X-Requested-With": "XMLHttpRequest", Referer: `${BASE}/home` },
        timeoutMs: 15000,
        accept: "application/json",
      });
      if (!res || res.status >= 400) continue;
      let body = res.body;
      try {
        body = (JSON.parse(res.body) as { html?: string }).html || res.body;
      } catch {
        /* body is already HTML */
      }
      let best: { slug: string; score: number } | null = null;
      for (const m of body.matchAll(/href="([^"]*\/anime\/([^"?#/]+)[^"]*)"[^>]*>([^<]+)</gi)) {
        const slug = m[2];
        const name = m[3].trim();
        const score = Math.max(...titles.map((x) => similarity(x, name)));
        if (!best || score > best.score) best = { slug, score };
      }
      // fallback: slug-name match when the anchor text didn't carry the title
      if (!best) {
        for (const m of body.matchAll(/\/anime\/([a-z0-9-]+)/gi)) {
          const name = m[1].replace(/-/g, " ");
          const score = Math.max(...titles.map((x) => similarity(x, name)));
          if (!best || score > best.score) best = { slug: m[1], score };
        }
      }
      if (best && best.score >= 0.72) {
        cacheSet2(key, best.slug, 24 * 60 * 60e3);
        return best.slug;
      }
    } catch {
      /* next title */
    }
  }
  return null;
}

async function extractDirect(target: string): Promise<string | null> {
  const part = target.split("/embed-3/")[1]?.split(/[?#]/)[0];
  if (!part) return null;
  const res = await cfFetch(`https://play2.echovideo.ru/hs/${part}`, {
    headers: { "User-Agent": UA, Referer: target },
    timeoutMs: 15000,
  });
  if (!res || res.status >= 400) return null;
  const m = res.body.match(/id="sources"[^>]*>[\s\S]*?({[\s\S]*?})\s*<\/div>/i);
  if (!m) return null;
  try {
    let src = (JSON.parse(m[1].replace(/&quot;/g, '"')) as { sources?: string }).sources;
    if (!src) return null;
    src = src.replace(/\\\//g, "/");
    return src;
  } catch {
    return null;
  }
}

async function tryFetchStream(slug: string, ep: number): Promise<ResolvedServer[]> {
  const ts = String(ep).padStart(3, "0");
  const info = await cfFetch(`${BASE}/ajax/episode/info?epr=${encodeURIComponent(`${slug}/1/10`)}&ts=${encodeURIComponent(ts)}`, {
    headers: { "User-Agent": UA, "X-Requested-With": "XMLHttpRequest", Referer: `${BASE}/anime/${slug}/episode/${ep}` },
    timeoutMs: 20000,
    accept: "application/json",
  });
  if (!info || info.status >= 400) return [];
  let target: string | null = null;
  try {
    const data = JSON.parse(info.body) as { target?: string; link?: string; url?: string };
    target = data.target || data.link || data.url || null;
  } catch {
    return [];
  }
  if (!target) return [];
  const direct = await extractDirect(target);
  if (!direct) return [];
  return [
    {
      id: `a123:${slug}:${ep}`,
      label: "123Anime Hardsub",
      group: "123Anime",
      quality: "auto",
      url: direct,
      type: "hls",
      audio: "sub",
      headers: { "User-Agent": UA, Referer: "https://play2.echovideo.ru/" },
    },
  ];
}

export async function anime123Servers(titles: string[], episode: number): Promise<ResolvedServer[]> {
  const slug = await matchSlug(titles);
  if (!slug) return [];
  const cacheKey = `a123:${slug}:${episode}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  try {
    const servers = await tryFetchStream(slug, episode);
    if (servers.length) cacheSet2(cacheKey, servers, 3 * 60e3);
    return servers;
  } catch {
    return [];
  }
}
