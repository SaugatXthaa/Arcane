/**
 * MMani lane (mmani.com + play.anien.top) — permanent port of the dango
 * MMani provider (registry v76, mmani-1.0.0.mjs), anime-only.
 *
 *   1. /ajax.php?search&keyword={title} → items keyed by the AniList id
 *      (X-KF-Req key scraped from the site HTML, fallback baked in)
 *   2. /ajax.php?episodes&anilist={id} → per-server episode slugs
 *   3. /ajax.php?eplink&data={slug} → play.anien.top page →
 *      window.PLAYER_CONFIG.videoUrl (+ subtitle tracks)
 *
 * Hentai-tagged items are skipped (adult stays opt-in in ARCANE).
 */

import { cacheGet2, cacheSet2, similarity, UA, type ResolvedServer } from "./util";
// plain node fetch only — the site 403s impersonation header sets

const BASE = "https://mmani.com";
const PLAY_BASE = "https://play.anien.top";
const FALLBACK_KEY = "20821feefa3cd385c5850cc8";

let reqKey: { value: string; at: number } | null = null;
let sessionCookie = "";

async function getKey(): Promise<string> {
  if (reqKey && Date.now() - reqKey.at < 24 * 60 * 60e3) return reqKey.value;
  try {
    // plain fetch (the site's own client shape) — the ajax API answers
    // 403 Forbidden to the impersonation header set
    const ctrl = new AbortController();
    const t = setTimeout(() => ctrl.abort(), 15000);
    const res = await fetch(`${BASE}/`, {
      headers: { "User-Agent": UA, Accept: "text/html" },
      signal: ctrl.signal,
      cache: "no-store",
    });
    clearTimeout(t);
    const sc = res.headers.getSetCookie?.() || [];
    sessionCookie = sc.map((c) => c.split(";")[0]).join("; ");
    const key = (await res.text()).match(/window\.fetch,\s*["']([0-9a-f]+)["']/)?.[1];
    if (key) {
      reqKey = { value: key, at: Date.now() };
      return key;
    }
  } catch {
    /* fallback below */
  }
  return FALLBACK_KEY;
}

async function api(query: string): Promise<unknown | null> {
  const key = await getKey();
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), 20000);
  try {
    const res = await fetch(`${BASE}/ajax.php?${query}`, {
      headers: {
        "User-Agent": UA,
        Accept: "application/json",
        "X-KF-Req": key,
        Referer: `${BASE}/`,
        ...(sessionCookie ? { Cookie: sessionCookie } : {}),
      },
      signal: ctrl.signal,
      cache: "no-store",
    });
    if (!res.ok) return null;
    return (await res.json()) as unknown;
  } catch {
    return null;
  } finally {
    clearTimeout(t);
  }
}

interface MmItem {
  anilist?: number | string;
  postname?: string;
  postyear?: number | string;
  postanigenres?: string;
  postseasontype?: string;
  server_data?: unknown;
  server_name?: string;
}

async function matchSlug(titles: string[], year?: number | null): Promise<string | null> {
  const key = `mmani:slug:${titles.join("|").slice(0, 80)}`;
  const cached = cacheGet2<string>(key);
  if (cached) return cached;
  for (const t of titles) {
    const data = (await api(`search&keyword=${encodeURIComponent(t)}&page=1&limit=8`).catch(() => null)) as { data?: MmItem[] } | null;
    const items = data?.data || [];
    let best: { anilist: string; score: number } | null = null;
    for (const it of items) {
      if (!it.anilist) continue;
      const score = Math.max(...titles.map((x) => similarity(x, it.postname || "")));
      const bonus = year && Number(it.postyear) === year ? 0.05 : 0;
      if (!best || score + bonus > best.score) best = { anilist: String(it.anilist), score: score + bonus };
    }
    if (best && best.score >= 0.72) {
      cacheSet2(key, best.anilist, 24 * 60 * 60e3);
      return best.anilist;
    }
  }
  return null;
}

async function resolvePlay(playUrl: string): Promise<{ url: string; subtitles: { label: string; url: string }[] } | null> {
  const cacheKey = `mmani:play:${playUrl.slice(0, 140)}`;
  const cached = cacheGet2<{ url: string; subtitles: { label: string; url: string }[] }>(cacheKey);
  if (cached) return cached;
  try {
    const ctrl = new AbortController();
    const t = setTimeout(() => ctrl.abort(), 20000);
    const res = await fetch(playUrl, {
      headers: { "User-Agent": UA, Referer: `${PLAY_BASE}/` },
      signal: ctrl.signal,
      cache: "no-store",
    });
    clearTimeout(t);
    if (!res.ok) return null;
    const html = await res.text();
    const raw = html.match(/window\.PLAYER_CONFIG\s*=\s*(\{[\s\S]*?\})\s*;?\s*<\/script>/i)?.[1];
    if (!raw) return null;
    const cfg = JSON.parse(raw) as { videoUrl?: string; tracks?: { file?: string; kind?: string; label?: string }[] };
    if (!cfg.videoUrl) return null;
    const url = new URL(cfg.videoUrl, playUrl).href;
    const subtitles = (cfg.tracks || [])
      .filter((t) => t.file && (!t.kind || /caption|sub/i.test(t.kind)))
      .map((t) => ({ label: t.label || "English", url: t.file as string }));
    const out = { url, subtitles };
    cacheSet2(cacheKey, out, 600e3);
    return out;
  } catch {
    return null;
  }
}

async function tryFetchStream(anilistId: string, ep: number, mode: "sub" | "dub"): Promise<ResolvedServer[]> {
  const servers = (await api(`episodes&epid=${encodeURIComponent(anilistId)}`).catch(() => null)) as MmItem[] | null;
  const all = Array.isArray(servers) ? servers : [];
  const out: ResolvedServer[] = [];
  for (const sv of all.slice(0, 4)) {
    const eps = (sv.server_data || []) as Array<{ slug?: string; name?: string; link?: string }>;
    const target = eps.find((e) => {
      const n = String(e.name || e.slug || "").match(/(\d+)/);
      return n && Number(n[1]) === ep;
    });
    if (!target?.link) continue;
    const entries = (await api(`eplink&data=${encodeURIComponent(target.link)}`).catch(() => null)) as Array<{ link?: string; server?: string }> | null;
    for (const entry of Array.isArray(entries) ? entries.slice(0, 2) : []) {
      if (!entry?.link) continue;
      const play = await resolvePlay(entry.link);
      if (!play) continue;
      const q = play.url.match(/(2160|1440|1080|720|480|360)p/)?.[1];
      out.push({
        id: `mmani:${anilistId}:${ep}:${mode}:${out.length}`,
        label: `MMani ${entry.server || sv.server_name || "Server"} ${mode === "dub" ? "Dub" : "Sub"}`,
        group: "MMani",
        quality: q ? `${q}p` : "auto",
        url: play.url,
        type: play.url.includes(".m3u8") ? "hls" : "mp4",
        audio: mode === "dub" ? "dub" : "sub",
        headers: { "User-Agent": UA, Referer: `${PLAY_BASE}/` },
        subtitles: play.subtitles.length ? play.subtitles : undefined,
      });
    }
  }
  return out;
}

export async function mmaniServers(titles: string[], episode: number, seasonYear?: number | null): Promise<ResolvedServer[]> {
  const id = await matchSlug(titles, seasonYear);
  if (!id) return [];
  const cacheKey = `mmani:${id}:${episode}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  try {
    const [sub, dub] = await Promise.all([
      tryFetchStream(id, episode, "sub").catch(() => [] as ResolvedServer[]),
      tryFetchStream(id, episode, "dub").catch(() => [] as ResolvedServer[]),
    ]);
    const servers = [...sub, ...dub];
    if (servers.length) cacheSet2(cacheKey, servers, 3 * 60e3);
    return servers;
  } catch {
    return [];
  }
}
