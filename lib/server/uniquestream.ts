/**
 * AnimeStream lane (anime.uniquestream.net) — public API v1. The media id is
 * cached under `usq:media:<content_id>` for the proxy's key unwrapping.
 */
import { cacheGet2, cacheSet2, similarity, UA, type ResolvedServer } from "./util";
import { cfJson } from "./cfhttp";

const BASE = "https://anime.uniquestream.net";

const LOCALE_LABELS: Record<string, string> = {
  "en-US": "English",
  "es-419": "Spanish (Latin America)",
  "es-ES": "Spanish (Spain)",
  "pt-BR": "Portuguese (Brazil)",
  fr: "French",
  "fr-FR": "French",
  "de-DE": "German",
  "it-IT": "Italian",
  "ar-SA": "Arabic",
  "ru-RU": "Russian",
  "zh-CN": "Chinese (Simplified)",
  "zh-HK": "Chinese (Traditional)",
  "th-TH": "Thai",
  "id-ID": "Indonesian",
  "ms-MY": "Malay",
  "vi-VN": "Vietnamese",
  "pl-PL": "Polish",
  "hi-IN": "Hindi",
  "ta-TA": "Tamil",
  "ta-IN": "Tamil",
  "te-IN": "Telugu",
};

interface UsqSeries {
  content_id: string;
  title: string;
  seasons?: { content_id: string; season_number?: number; mal_id?: number; episode_count?: number }[];
}

interface UsqSeason {
  content_id: string;
  season_number?: number;
  mal_id?: number | null;
  episode_count?: number;
  title?: string;
}

interface UsqEpisode {
  content_id: string;
  episode_number: number;
  is_clip?: boolean;
}

async function api<T>(path: string, timeoutMs = 12000): Promise<T> {
  const res = await cfJson<T>(`${BASE}/api/v1/${path}`, { headers: { Referer: `${BASE}/` }, timeoutMs });
  if (!res) throw new Error("uniquestream unavailable");
  return res;
}

async function matchSeries(titles: string[], malId: number | null): Promise<{ seriesId: string; seasonId: string; seasons: UsqSeason[] } | null> {
  for (const title of titles) {
    if (!title) continue;
    try {
      const result = await api<{ series?: UsqSeries[] }>(`search?query=${encodeURIComponent(title)}`);
      let best: { s: UsqSeries; score: number } | null = null;
      for (const s of result.series || []) {
        const score = Math.max(...titles.map((x) => similarity(x, s.title)));
        if (!best || score > best.score) best = { s, score };
      }
      if (!best || best.score < 0.8) continue;
      // the search payload lists series WITHOUT seasons — the season list
      // lives on the series-detail endpoint (that omission silently emptied
      // this lane: season?.content_id was always undefined)
      let seasons: UsqSeason[] = best.s.seasons || [];
      try {
        const detail = await api<UsqSeries & { seasons?: UsqSeason[] }>(`series/${best.s.content_id}`);
        if (Array.isArray(detail.seasons) && detail.seasons.length) seasons = detail.seasons;
      } catch {
        /* keep whatever the search carried */
      }
      const ordered = [...seasons].sort((a, b) => (a.season_number || 0) - (b.season_number || 0));
      const season = (malId ? ordered.find((x) => x.mal_id === malId) : null) || ordered[0];
      if (season?.content_id) return { seriesId: best.s.content_id, seasonId: season.content_id, seasons: ordered };
    } catch {
      /* next title */
    }
  }
  return null;
}

export async function uniquestreamServers(titles: string[], episode: number, dub: boolean, malId: number | null): Promise<ResolvedServer[]> {
  const cacheKey = `usq:${titles.join("|").slice(0, 80)}:${episode}:${dub ? "d" : "s"}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  const servers: ResolvedServer[] = [];
  try {
    const ids = await matchSeries(titles, malId);
    if (!ids) return servers;
    const episodes: UsqEpisode[] = [];
    // episode numbering is GLOBAL across seasons (season titles read
    // "East Blue (1-61)", "Alabasta (62-135)") — start at the season whose
    // cumulative range contains the requested episode, then walk forward
    const seasons = ids.seasons;
    let startIdx = 0;
    let acc = 0;
    for (let i = 0; i < seasons.length; i++) {
      const count = seasons[i].episode_count || 0;
      if (episode <= acc + count) {
        startIdx = i;
        break;
      }
      acc += count;
      startIdx = i;
    }
    let found: UsqEpisode | null = null;
    outer: for (let si = startIdx; si < seasons.length && si < startIdx + 3; si++) {
      const seasonId = seasons[si]?.content_id || ids.seasonId;
      for (let page = 1; page <= 30; page++) {
        const batch = await api<UsqEpisode[]>(`season/${seasonId}/episodes?page=${page}&limit=20&order_by=asc`);
        episodes.push(...batch.filter((e) => !e.is_clip));
        const hit = batch.find((e) => Number(e.episode_number) === episode);
        if (hit) {
          found = hit;
          break outer;
        }
        if (batch.length < 20) break;
      }
    }
    const ep = found || episodes.find((e) => Number(e.episode_number) === episode) || null;
    if (!ep) return servers;
    const lang = dub ? "en-US" : "ja-JP";
    const media = await api<{ hls?: { locale?: string; playlist?: string; subtitles?: { url?: string; language?: string }[] }; media_id?: string }>(`episode/${ep.content_id}/media/dash/${lang}`);
    if (media.hls?.locale !== lang || !media.hls.playlist || !media.media_id) return servers;
    const subtitles = (media.hls.subtitles || [])
      .filter((s) => s.url)
      .map((s) => ({ label: LOCALE_LABELS[s.language || ""] || s.language || "Subtitle", url: s.url as string }));
    servers.push({
      id: `usq:${ep.content_id}:${lang}`,
      label: `AnimeStream ${dub ? "Dub" : "Sub"}`,
      group: "AnimeStream",
      quality: "auto",
      url: media.hls.playlist,
      type: "hls",
      headers: { "User-Agent": UA, Referer: `${BASE}/` },
      subtitles: subtitles.length ? subtitles : undefined,
      meta: { usq: ep.content_id },
    });
    cacheSet2(`usq:media:${ep.content_id}`, media.media_id, 600e3);
    if (servers.length) cacheSet2(cacheKey, servers, 300e3);
    return servers;
  } catch {
    return servers;
  }
}
