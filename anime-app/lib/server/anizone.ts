/**
 * AniZone lane (anizone.to) — permanent port of the dango AniZone provider
 * (registry v76, anizone-1.0.1.mjs), anime-only (soft-subs, Japanese audio).
 *
 * The site is a Laravel Livewire app: search results and watch pages carry
 * their payloads as embedded `JSON.parse('…')` arguments, NOT plain HTML:
 *   1. /anime?search={title}      → `items: JSON.parse('…')` → slugs
 *   2. /anime/{slug}/{episode}    → `vidstackPlayer(JSON.parse('…'))` →
 *      { src (HLS), subtitles: [{ file, title, language }] }
 *
 * (the old /?s= + /watch/{slug}/{ep} routes are gone — they now answer the
 * app shell with zero static links, which is why the lane came back empty.)
 *
 * AniZone only ships Japanese audio with English soft subs (sub mode) —
 * the lane reports those servers; the audio tag stays "sub".
 */

import { cacheGet2, cacheSet2, similarity, UA, type ResolvedServer } from "./util";
import { cfFetch } from "./cfhttp";

const BASE = "https://anizone.to";

function decodeEntities(s: string): string {
  return String(s ?? "")
    .replace(/&#x([0-9a-fA-F]+);/g, (_, hex) => String.fromCharCode(parseInt(hex, 16)))
    .replace(/&#(\d+);/g, (_, num) => String.fromCharCode(Number(num)))
    .replace(/&quot;/g, '"')
    .replace(/&#39;|&apos;/g, "'")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&amp;/g, "&");
}

/** Livewire payloads are single-quoted JS strings with \uXXXX escapes —
 *  decode exactly like the dango provider's decodeJsonArgument. */
function decodeJsonArgument(raw: string | undefined | null): unknown {
  if (!raw) return null;
  const marker = "\x01U\x01";
  let value = String(raw).replace(/\\\\u([0-9a-fA-F]{4})/g, `${marker}$1`);
  value = value.replace(/\\u([0-9a-fA-F]{4})/g, (_, hex) => String.fromCharCode(parseInt(hex, 16)));
  value = value.replace(/\x01U\x01([0-9a-fA-F]{4})/g, "\\u$1");
  try {
    return JSON.parse(value);
  } catch {
    return null;
  }
}

/** `name: JSON.parse('…')` — the generic Livewire embedded-payload pattern. */
function jsonArgument(html: string, name: string): unknown {
  const pattern = new RegExp(`${name}\\s*:\\s*JSON\\.parse\\('((?:[^'\\\\]|\\\\.)*)'\\)`, "i");
  return decodeJsonArgument(String(html).match(pattern)?.[1]);
}

/** `vidstackPlayer(JSON.parse('…'))` — the watch-page player payload. */
function playerData(html: string): { src?: string; subtitles?: Array<{ file?: string; title?: string; language?: string }> } | null {
  const match = String(html).match(/vidstackPlayer\s*\(\s*JSON\.parse\('((?:[^'\\]|\\.)*)'\)\s*\)/i);
  return (decodeJsonArgument(match?.[1]) as { src?: string; subtitles?: Array<{ file?: string; title?: string; language?: string }> }) || null;
}

interface SearchItem {
  slug?: string;
  main_title?: string;
  title_list?: Record<string, string>;
  type?: string;
  start_year?: number | string;
  episode_count?: number | string;
}

function parseSearchItems(html: string): Array<{ slug: string; title: string }> {
  const items = jsonArgument(html, "items");
  if (!Array.isArray(items)) return [];
  return items
    .filter((it): it is SearchItem => !!it && typeof it === "object" && /^[a-z0-9-]+$/i.test(String((it as SearchItem).slug || "")))
    .map((it) => ({
      slug: String(it.slug),
      title: it.title_list?.["1"] || it.title_list?.["5"] || it.title_list?.["8"] || Object.values(it.title_list || {})[0] || it.main_title || "",
    }))
    .filter((it) => !!it.title);
}

async function searchSlugs(titles: string[]): Promise<Array<{ slug: string; title: string }>> {
  const found = new Map<string, { slug: string; title: string; score: number }>();
  for (const t of titles.slice(0, 4)) {
    try {
      const res = await cfFetch(`${BASE}/anime?search=${encodeURIComponent(t)}`, {
        headers: { "User-Agent": UA, Accept: "text/html,*/*", Referer: `${BASE}/anime` },
        timeoutMs: 15000,
      });
      if (!res || res.status >= 400) continue;
      for (const it of parseSearchItems(res.body)) {
        const score = Math.max(...titles.map((x) => similarity(x, it.title)));
        const prev = found.get(it.slug);
        if (!prev || score > prev.score) found.set(it.slug, { ...it, score });
      }
    } catch {
      /* next title */
    }
  }
  return [...found.values()].sort((a, b) => b.score - a.score).map(({ slug, title }) => ({ slug, title }));
}

/** English subs first, then non-CC, then everything else (dango's rank). */
function subtitleRank(s: { title?: string; language?: string }): number {
  const label = String(s.title || "").toLowerCase();
  const lang = String(s.language || "").toLowerCase();
  const isEn = lang === "en" || lang.startsWith("en-") || lang.startsWith("en_") || label.includes("english");
  if (!isEn) return 5;
  if (/signs?\s*&\s*songs|signs|songs/.test(label)) return 4;
  if (/forced/.test(label)) return 3;
  if (/\bcc\b|\bsdh\b|\bcc-|-cc/.test(label)) return 2;
  if (/karaoke|styled|asakura|horriblesubs|subsplease|erai-raws/.test(label)) return 2;
  return label.trim() === "english" ? 0 : 1;
}

async function watchPayload(slug: string, ep: number): Promise<{ src: string; subtitles: Array<{ title: string; url: string }> } | null> {
  const key = `anizone:watch2:${slug}:${ep}`;
  const cached = cacheGet2<{ src: string; subtitles: Array<{ title: string; url: string }> } | null>(key);
  if (cached !== null && cached !== undefined) return cached;
  const res = await cfFetch(`${BASE}/anime/${slug}/${ep}`, {
    headers: { "User-Agent": UA, Accept: "text/html,*/*", Referer: `${BASE}/anime/${slug}` },
    timeoutMs: 15000,
  });
  if (!res || res.status !== 200) return null;
  const player = playerData(res.body);
  if (!player?.src) return null;
  const subs = (Array.isArray(player.subtitles) ? player.subtitles : [])
    .filter((s) => !!s?.file)
    .map((s) => ({ title: s.title || s.language || "Unknown", url: String(s.file) }))
    .sort((a, b) => subtitleRank(a) - subtitleRank(b))
    .slice(0, 6)
    .map((s) => ({ title: s.title, url: s.url }));
  const out = { src: String(player.src).replace(/\\\//g, "/"), subtitles: subs };
  cacheSet2(key, out, 30 * 60e3);
  return out;
}

export async function anizoneServers(titles: string[], episode: number): Promise<ResolvedServer[]> {
  const cacheKey = `anizone2:${titles.join("|").slice(0, 60)}:${episode}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  try {
    const candidates = await searchSlugs(titles);
    if (!candidates.length) return [];
    // the search score already picked the best slug — try it, then one spare
    for (const c of candidates.slice(0, 2)) {
      const payload = await watchPayload(c.slug, episode);
      if (!payload?.src) continue;
      const servers: ResolvedServer[] = [
        {
          id: `anizone:${c.slug}:${episode}`,
          label: "AniZone Sub",
          group: "AniZone",
          quality: "auto",
          url: payload.src.startsWith("http") ? payload.src : `${BASE}${payload.src}`,
          type: payload.src.includes(".m3u8") ? "hls" : "mp4",
          audio: "sub",
          headers: { "User-Agent": UA, Referer: `${BASE}/` },
          subtitles: payload.subtitles.length
            ? payload.subtitles.map((s, i) => ({ label: s.title || `English${i ? ` ${i + 1}` : ""}`, url: s.url }))
            : undefined,
        },
      ];
      cacheSet2(cacheKey, servers, 3 * 60e3);
      return servers;
    }
    return [];
  } catch {
    return [];
  }
}
