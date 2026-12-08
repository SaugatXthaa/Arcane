/**
 * Background cache warmer — the "instant playback" engine.
 *
 * A single low-pace loop keeps the hottest anime (trending, current season,
 * all-time popular, top-rated) pre-resolved on disk. When a user opens one of
 * those titles the /api/streams answer is already cached → playback starts
 * instantly, with no visible resolution phase.
 *
 * Behavior:
 *  - refreshes the hot list hourly from the public AniList catalog
 *  - one title every ~30s (single in-flight job; never hammers upstreams)
 *  - airing titles get their first three episodes warmed, everything else EP1
 *  - skipped entirely when ANIME_DISABLE_WARM=1 (e.g. build sandboxes)
 */

import { resolveAll, memoryTight, userWaveActive } from "./resolve";
import { addonInternalOrigin } from "./phoenix";

// Warm through the addon's internal listener (no edge hop, no WAF, no
// shared rate-limit bucket). Self-hosted URLs are relativized downstream so
// cached results stay user-safe.
const SITE_ORIGIN = process.env.ADDON_INTERNAL_ORIGIN || addonInternalOrigin();

interface HotItem {
  id: number;
  ep: number;
}

let running = false;
let cursor = 0;
let hot: HotItem[] = [];
let hotAt = 0;

const HOT_QUERY = `
  query Hot($season: MediaSeason, $year: Int) {
    trending: Page(page: 1, perPage: 30) { media(sort: TRENDING_DESC, type: ANIME) { id } }
    trending2: Page(page: 2, perPage: 30) { media(sort: TRENDING_DESC, type: ANIME) { id } }
    season: Page(page: 1, perPage: 30) { media(season: $season, seasonYear: $year, sort: POPULARITY_DESC, type: ANIME) { id episodes nextAiringEpisode { episode } } }
    popular: Page(page: 1, perPage: 30) { media(sort: POPULARITY_DESC, type: ANIME) { id } }
    popular2: Page(page: 2, perPage: 30) { media(sort: POPULARITY_DESC, type: ANIME) { id } }
    popular3: Page(page: 3, perPage: 30) { media(sort: POPULARITY_DESC, type: ANIME) { id } }
    top: Page(page: 1, perPage: 30) { media(sort: SCORE_DESC, type: ANIME) { id } }
  }
`;

interface HotMedia {
  id: number;
  episodes?: number | null;
  nextAiringEpisode?: { episode: number } | null;
}

async function refreshHotList(): Promise<void> {
  const { season, year } = currentSeason();
  const data = await anilistPost<{
    trending: { media: HotMedia[] };
    trending2: { media: HotMedia[] };
    season: { media: HotMedia[] };
    popular: { media: HotMedia[] };
    popular2: { media: HotMedia[] };
    popular3: { media: HotMedia[] };
    top: { media: HotMedia[] };
  }>(HOT_QUERY, { season, year });
  const order: HotMedia[] = [
    ...data.trending.media,
    ...data.trending2.media,
    ...data.season.media,
    ...data.popular.media,
    ...data.popular2.media,
    ...data.popular3.media,
    ...data.top.media,
  ];
  const seen = new Set<number>();
  const out: HotItem[] = [];
  for (const m of order) {
    if (seen.has(m.id)) continue;
    seen.add(m.id);
    // huge series (One Piece: 1000+ episodes) pin the addon's scrapers and
    // the container CPU for minutes — they resolve on demand only
    if ((m.episodes || 0) > 120) continue;
    // airing shows warm their first three episodes; everything else EP1
    const released = m.nextAiringEpisode ? Math.max(1, m.nextAiringEpisode.episode - 1) : m.episodes || 1;
    const eps = m.nextAiringEpisode ? Math.min(3, released) : 1;
    for (let ep = 1; ep <= eps; ep++) out.push({ id: m.id, ep });
  }
  hot = out;
  hotAt = Date.now();
}

function currentSeason(date = new Date()): { season: string; year: number } {
  const m = date.getUTCMonth();
  const season = m < 3 ? "WINTER" : m < 6 ? "SPRING" : m < 9 ? "SUMMER" : "FALL";
  return { season, year: date.getUTCFullYear() };
}

async function anilistPost<T>(query: string, variables: Record<string, unknown>): Promise<T> {
  const res = await fetch("https://graphql.anilist.co", {
    method: "POST",
    headers: { "Content-Type": "application/json", Accept: "application/json" },
    body: JSON.stringify({ query, variables }),
    signal: AbortSignal.timeout(15000),
    cache: "no-store",
  });
  if (!res.ok) throw new Error(`AniList ${res.status}`);
  const json = (await res.json()) as { data: T };
  return json.data;
}

/** Public entry — starts the sweeper once per process. */
export function startWarmSweeper(): void {
  if (running) return;
  if (process.env.ANIME_DISABLE_WARM === "1") return;
  running = true;
  // small initial delay so the server finishes booting first
  setTimeout(loop, 8000).unref?.();
}

/** Heap-pressure gate: user waves must always win over warmer waves. */

async function loop(): Promise<void> {
  // keep the loop alive but relaxed: one title per tick — and back off when
  // memory is tight or a user-triggered wave is still resolving
  const tick = async () => {
    try {
      if (!hot.length || Date.now() - hotAt > 60 * 60e3) await refreshHotList();
    } catch {
      /* keep the previous list */
    }
    if (hot.length && !memoryTight() && !userWaveActive()) {
      const item = hot[cursor % hot.length];
      cursor = (cursor + 1) % Math.max(1, hot.length);
      try {
        // resolveAll is cache-aware: fresh → no-op, stale → background refresh,
        // cold → full resolve that lands in the disk cache
        await resolveAll(item.id, item.ep, SITE_ORIGIN, false, true);
      } catch {
        /* never let the warmer crash */
      }
    }
    setTimeout(tick, 45000).unref?.();
  };
  tick();
}
