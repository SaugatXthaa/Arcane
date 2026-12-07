/**
 * JustAnime lane (justanime.to) — permanent port of the dango JustAnime
 * provider (registry v76, justanime-1.0.1.mjs), anime-only.
 *
 *   core.justanime.to/api/watch/{anilistId}/episode/{ep}/{megaplay|zokoanime|animegg}
 *   → { sub: { sources[], subtitles[] }, dub: { … } }
 *
 * The API accepts the AniList id DIRECTLY (no search round-trip) and answers
 * both audio languages' sources in one response — sub (Japanese) and dub
 * (English) resolve in a single parallel round.
 */

import { cacheGet2, cacheSet2, UA, type ResolvedServer } from "./util";
import { cfJson } from "./cfhttp";

const API = "https://core.justanime.to/api";
const SITE = "https://justanime.to";
const SERVERS = ["megaplay", "zokoanime", "animegg"];

interface JaSource {
  url?: string;
  quality?: string;
  isM3U8?: boolean;
  headers?: { Referer?: string };
}
interface JaTrack {
  sources?: JaSource[];
  subtitles?: { label?: string; file?: string }[];
  tracks?: { label?: string; file?: string }[];
  headers?: { Referer?: string };
}

function qualityNum(v?: string): number {
  const m = String(v || "").match(/(360|480|720|1080|2160)/);
  return m ? Number(m[1]) : 0;
}

async function fetchOne(anilistId: number, ep: number, server: string, mode: "sub" | "dub"): Promise<ResolvedServer[]> {
  const data = await cfJson<{ sub?: JaTrack; dub?: JaTrack; error?: unknown }>(
    `${API}/watch/${anilistId}/episode/${ep}/${server}`,
    { headers: { "User-Agent": UA, Accept: "application/json", Origin: SITE, Referer: `${SITE}/` }, timeoutMs: 20000, accept: "application/json" }
  );
  const track = mode === "dub" ? data?.dub : data?.sub;
  const first = (track?.sources || []).find((s) => s.url);
  if (!first?.url) return [];
  const url = first.url;
  const q = qualityNum(first.quality);
  const type: "hls" | "mp4" = first.isM3U8 === true || /\.m3u8(?:[?#]|$)/i.test(url) ? "hls" : "mp4";
  const subtitles = [...(track?.subtitles || []), ...(track?.tracks || [])]
    .filter((s) => s.file)
    .map((s) => ({ label: s.label || "English", url: s.file as string }));
  return [
    {
      id: `justanime:${server}:${anilistId}:${ep}:${mode}`,
      label: `JustAnime ${mode === "dub" ? "Dub" : "Sub"}`,
      group: "JustAnime",
      quality: q ? `${q}p` : "auto",
      url,
      type,
      audio: mode === "dub" ? "dub" : "sub",
      headers: { "User-Agent": UA, Referer: first.headers?.Referer || track?.headers?.Referer || "https://www.animegg.org/" },
      subtitles: subtitles.length ? subtitles : undefined,
    },
  ];
}

export async function justanimeServers(anilistId: number, episode: number): Promise<ResolvedServer[]> {
  const cacheKey = `justanime:${anilistId}:${episode}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  try {
    const jobs: Promise<ResolvedServer[]>[] = [];
    for (const mode of ["sub", "dub"] as const) {
      for (const server of SERVERS) jobs.push(fetchOne(anilistId, episode, server, mode).catch(() => []));
    }
    const settled = await Promise.all(jobs);
    const seen = new Set<string>();
    const servers: ResolvedServer[] = [];
    for (const list of settled) {
      for (const s of list) {
        const k = `${s.audio}|${s.url.slice(-48)}`;
        if (seen.has(k)) continue;
        seen.add(k);
        servers.push(s);
      }
    }
    if (servers.length) cacheSet2(cacheKey, servers, 3 * 60e3);
    return servers;
  } catch {
    return [];
  }
}
