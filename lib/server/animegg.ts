/**
 * AnimeGG lane (animegg.org) — permanent port of the dango AnimeGG provider
 * (registry v76, animegg-1.0.1.mjs), anime-only.
 *
 *   1. /search?q={title} → series slug (site-native search, HTML)
 *   2. /{slug}-episode-{n} → the episode page's mirror tabs
 *      (data-toggle="tab" · data-id · data-version=subbed|dubbed)
 *   3. /embed/{embedId} → var videoSources = [{label,file}, …] (HLS master)
 *
 * AnimeGG carries English soft subs AND Arabic hard-sub mirrors; the sub
 * tabs play Japanese audio, the dubbed tabs play the English dub.
 */

import { cacheGet2, cacheSet2, similarity, UA, type ResolvedServer } from "./util";
import { cfFetch } from "./cfhttp";

const BASE = "https://www.animegg.org";

function attr(tag: string, name: string): string {
  const esc = name.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  return tag.match(new RegExp(`\\b${esc}=["']([^"']*)["']`, "i"))?.[1] ?? "";
}

async function matchSlug(titles: string[]): Promise<string | null> {
  const key = `animegg:slug:${titles.join("|").slice(0, 80)}`;
  const cached = cacheGet2<string>(key);
  if (cached) return cached;
  for (const t of titles) {
    try {
      const res = await cfFetch(`${BASE}/search?q=${encodeURIComponent(t)}`, {
        headers: { "User-Agent": UA, Accept: "text/html,*/*" },
        referer: `${BASE}/`,
        timeoutMs: 15000,
      });
      if (!res || res.status >= 400) continue;
      let best: { slug: string; score: number } | null = null;
      for (const m of res.body.matchAll(/href="\/series\/([a-z0-9-]+)"/gi)) {
        const slug = m[1];
        const name = slug
          .replace(/-\d+$/, "")
          .replace(/-season-\d+.*$/i, "")
          .replace(/-/g, " ");
        const score = Math.max(...titles.map((x) => similarity(x, name)));
        if (!best || score > best.score) best = { slug, score };
      }
      if (best && best.score >= 0.75) {
        cacheSet2(key, best.slug, 24 * 60 * 60e3);
        return best.slug;
      }
    } catch {
      /* next title */
    }
  }
  return null;
}

async function seriesPage(slug: string): Promise<string | null> {
  const key = `animegg:series:${slug}`;
  const cached = cacheGet2<string>(key);
  if (cached !== null) return cached;
  const res = await cfFetch(`${BASE}/series/${slug}`, { headers: { "User-Agent": UA, Accept: "text/html,*/*" }, referer: `${BASE}/`, timeoutMs: 15000 });
  const html = res?.status === 200 ? res.body : "";
  cacheSet2(key, html, 30 * 60e3);
  return html || null;
}

/** The episode page lives under the show's SITE name (often different from
 *  the series slug) — parse the real href out of the series page. */
async function episodeHref(slug: string, ep: number): Promise<string | null> {
  const html = await seriesPage(slug);
  if (!html) return null;
  const link =
    html.match(new RegExp(`href="(/[^"]*episode-${ep}(?:\\.\\d+)?[^"]*)"(?:\\s|#|>)`)) ||
    html.match(new RegExp(`href="(/[^"]*episode-${ep}[^"]*)"`));
  if (link) return link[1].split("#")[0];
  return null;
}

async function episodePage(href: string): Promise<string | null> {
  const key = `animegg:ep:${href}`;
  const cached = cacheGet2<string>(key);
  if (cached !== null) return cached;
  const res = await cfFetch(`${BASE}${href}`, { headers: { "User-Agent": UA, Accept: "text/html,*/*" }, referer: `${BASE}/`, timeoutMs: 15000 });
  const html = res?.status === 200 && res.body.includes("data-toggle") ? res.body : "";
  cacheSet2(key, html, 10 * 60e3);
  return html || null;
}

async function embedSources(embedId: string): Promise<Array<{ label?: string; file: string }>> {
  const res = await cfFetch(`${BASE}/embed/${embedId}`, { headers: { "User-Agent": UA }, referer: `${BASE}/`, timeoutMs: 15000 });
  if (!res || res.status >= 400) return [];
  const m = res.body.match(/var\s+videoSources\s*=\s*(\[[\s\S]*?\]);/);
  if (!m) return [];
  try {
    const json = m[1]
      .replace(/([{,]\s*)([a-zA-Z_][a-zA-Z0-9_]*)\s*:/g, '$1"$2":')
      .replace(/:\s*'([^']*)'/g, ': "$1"');
    const parsed = JSON.parse(json) as Array<{ file?: string; label?: string }>;
    return parsed
      .filter((s) => s.file)
      .map((s) => ({ label: s.label, file: (s.file as string).startsWith("http") ? (s.file as string) : `${BASE}${s.file}` }));
  } catch {
    return [];
  }
}

async function tryFetchStream(slug: string, ep: number, mode: "sub" | "dub"): Promise<ResolvedServer[]> {
  const href = await episodeHref(slug, ep);
  if (!href) return [];
  const html = await episodePage(href);
  if (!html) return [];
  const tabs: Array<{ embedId: string; mirror: string }> = [];
  for (const m of html.matchAll(/<a\b[^>]*data-toggle=["']tab["'][^>]*>/gi)) {
    const tag = m[0];
    const embedId = attr(tag, "data-id");
    const version = attr(tag, "data-version") || "subbed";
    const normalized = version.startsWith("dub") ? "dub" : "sub";
    if (normalized === mode && embedId) tabs.push({ embedId, mirror: attr(tag, "data-mirror") || "AnimeGG" });
  }
  if (!tabs.length) return [];
  const servers: ResolvedServer[] = [];
  let i = 0;
  for (const tab of tabs.slice(0, 3)) {
    const sources = await embedSources(tab.embedId);
    const first = sources[0];
    if (!first) continue;
    servers.push({
      id: `animegg:${tab.embedId}:${mode}`,
      label: `${tab.mirror} ${mode === "dub" ? "Dub" : "Sub"}`,
      group: "AnimeGG",
      quality: first.label || "auto",
      url: first.file,
      type: first.file.includes(".m3u8") ? "hls" : "mp4",
      audio: mode === "dub" ? "dub" : "sub",
      headers: { "User-Agent": UA, Referer: `${BASE}/` },
      meta: { idx: String(i++) },
    });
  }
  return servers;
}

export async function animeggServers(titles: string[], episode: number): Promise<ResolvedServer[]> {
  const slug = await matchSlug(titles);
  if (!slug) return [];
  const cacheKey = `animegg:${slug}:${episode}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  try {
    const [sub, dub] = await Promise.all([
      tryFetchStream(slug, episode, "sub").catch(() => [] as ResolvedServer[]),
      tryFetchStream(slug, episode, "dub").catch(() => [] as ResolvedServer[]),
    ]);
    const servers = [...sub, ...dub];
    if (servers.length) cacheSet2(cacheKey, servers, 3 * 60e3);
    return servers;
  } catch {
    return [];
  }
}
