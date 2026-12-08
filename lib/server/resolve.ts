/**
 * Orchestrator: resolves EVERY provider lane in parallel for one episode and
 * merges a unified, ordered server list.
 *
 * Lane order in the result (most-reliable first):
 *   PhoeniX (integrated addon, anime-sources whitelist) → AniPm → Miruro →
 *   Anikoto → KickAssAnime → AnimeStream
 *
 * INSTANT-FIRST-RESPONSE: the route answers the MOMENT the first lane
 * produces a playable server (no fixed 12s window), while the slower lanes
 * finish in the background and refresh the cache for follow-up pickups.
 * Playback starts as soon as the first server lands — no "finding servers"
 * phase for the user.
 *
 * Every foreign URL is pre-wrapped through /api/proxy so all lanes play in
 * ARCANE's own player (no CORS / hotlink failures, no embeds). Results are
 * cached on disk (fresh 2.5 min — upstream tokens live ~3 min; stale answers
 * serve INSTANTLY for 12h while a background refresh re-resolves).
 */

import {
  cacheGet2,
  cacheSet2,
  UA,
  type ResolvedServer,
} from "./util";
import { anipmServers } from "./anipm";
import { anikotoServers } from "./anikoto";
import { kaaServers } from "./kaa";
import { uniquestreamServers } from "./uniquestream";
import { miruroServers } from "./miruro";
import { megaplayServers } from "./megaplay";
import { justanimeServers } from "./justanime";
import { gotakuServers } from "./gotaku";
import { vidlyServers } from "./vidly";
import { animeggServers } from "./animegg";
import { anizoneServers } from "./anizone";
import { anime123Servers } from "./anime123";
import { mmaniServers } from "./mmani";
import { animepaheServers } from "./animepahe";
import { mkissaServers } from "./mkissa";
import { animeyaServers } from "./animeya";
import { phoenixFetch, phoenixPaths, toResolved, REMOTE_PHOENIX, animeWhitelistQuery, animeSourceMeta, isAnimeProviderStream, addonInternalOrigin, type StremioStream } from "./phoenix";
import { setLaneActivity } from "./forensics";

const FRESH_TTL = 2.5 * 60e3;
const STALE_TTL = 12 * 60 * 60e3;
// the direct-id lanes answer within 1-3s; the collect window lets the fast
// group gather so the first response already carries the full sub+dub list
const COLLECT_MS = 3800;
const MIN_FIRST_SERVERS = 4;
const MAX_WAIT_MS = 18000;
// extra all-empty window: a title the core wave missed gets one bounded wait
// for the deep lanes (cold PhoeniX scrapes measured ~25s) INSIDE the same
// request — the client's empty-state retries join the same in-flight job, so
// extending this wave feeds every retry at once
const EMPTY_EXTRA_MS = 14000;

export interface MediaLite {
  id: number;
  idMal: number | null;
  format: string | null;
  title: { romaji: string; english: string | null; native?: string | null; userPreferred?: string | null };
  seasonYear: number | null;
  episodes?: number | null;
  genres?: string[];
  isAdult?: boolean;
}

export interface StreamsResult {
  anilistId: number;
  episode: number;
  servers: ResolvedServer[];
  lanes: Record<string, number>;
  cached: "fresh" | "stale" | "none";
}

export function proxyWrap(
  url: string,
  headers?: Record<string, string>,
  meta?: Record<string, string>,
  type: "hls" | "mp4" = "hls"
): string {
  const b64 = (s: string) => Buffer.from(s, "utf8").toString("base64url");
  const p = new URLSearchParams({ u: b64(url), t: type });
  if (headers && Object.keys(headers).length) p.set("h", b64(JSON.stringify(headers)));
  if (meta?.usq) p.set("usq", meta.usq);
  return `/api/proxy?${p.toString()}`;
}

const ANILIST_QUERY = `
  query ($id: Int) {
    Media(id: $id, type: ANIME) {
      id idMal format seasonYear episodes
      title { romaji english native userPreferred }
      genres
      isAdult
    }
  }
`;

/** AniList is POST-only; dedicated helper (cached on disk). */
async function mediaLite(anilistId: number): Promise<MediaLite | null> {
  const key = `mlite:${anilistId}`;
  const cached = cacheGet2<MediaLite>(key);
  if (cached) return cached;
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), 12000);
  try {
    const res = await fetch("https://graphql.anilist.co", {
      method: "POST",
      headers: { "Content-Type": "application/json", Accept: "application/json", "User-Agent": UA },
      body: JSON.stringify({ query: ANILIST_QUERY, variables: { id: anilistId } }),
      signal: ctrl.signal,
      cache: "no-store",
    });
    if (!res.ok) return null;
    const json = (await res.json()) as { data?: { Media?: MediaLite } };
    const media = json.data?.Media;
    if (!media) return null;
    cacheSet2(key, media, 24 * 60 * 60e3);
    return media;
  } catch {
    return null;
  } finally {
    clearTimeout(t);
  }
}

function dedupe(servers: ResolvedServer[]): ResolvedServer[] {
  const seen = new Set<string>();
  const out: ResolvedServer[] = [];
  for (const s of servers) {
    const k = `${s.group}|${s.url}`;
    if (seen.has(k)) continue;
    seen.add(k);
    out.push(s);
  }
  return out;
}

async function phoeniXLane(origin: string, media: MediaLite, ep: number): Promise<ResolvedServer[]> {
  const [paths, whitelist, { labels }] = await Promise.all([
    phoenixPaths(media, ep),
    animeWhitelistQuery(origin),
    animeSourceMeta(origin),
  ]);
  if (!paths.length) return [];

  const merge = (
    settled: PromiseSettledResult<{ streams: { name?: string; title?: string; description?: string; url?: string }[]; base: string }>[]
  ): ResolvedServer[] => {
    // merge EVERY non-empty result — anime sources only
    const servers: ResolvedServer[] = [];
    const seen = new Set<string>();
    for (const s of settled) {
      if (s.status !== "fulfilled") continue;
      const { streams, base } = s.value;
      if (!streams.length) continue;
      for (const st of streams) {
        // anime sources only — drop every movie/TV provider stream
        if (!isAnimeProviderStream(st.name || "", labels)) continue;
        const r = toResolved(st, servers.length, base);
        if (!r) continue;
        const k = `${r.label}|${r.url.slice(-40)}`;
        if (seen.has(k)) continue;
        seen.add(k);
        servers.push(r);
        if (servers.length >= 24) return servers;
      }
    }
    return servers;
  };

  // ALL bases race TOGETHER — the addon's internal listener, the public
  // origin and the healthy remote Render lane. The old flow dialed the
  // remote lane only after both own-deployment bases had failed (~26s),
  // which pushed the PhoeniX wave outside the route's response window and
  // the user never saw more than the fast lanes' servers.
  //
  // Timeouts are deliberately GENEROUS (the addon needs ~26s to scrape a
  // cold title — measured 24.8s end-to-end for tmdb paths — and Render needs
  // ~30s to wake from hibernation): the route answers at the first lane
  // anyway (FAST-FULL RESPONSE), while this lane keeps resolving in the
  // background and the incremental cache refresh ships its results to the
  // follow-up pickups. 40s covers the measured cold scrape with headroom.
  //
  // WALL-CLOCK DEADLINE: the addon's scrape load scales with the series
  // size — a 1000+-episode show (One Piece) can pin CPU for minutes and
  // take the container with it. After the deadline the lane gives up for
  // this round (the addon's own cache stays warm, so the NEXT request
  // lands fast); the other 15 lanes already carry the episode.
  // PHOENIX: REMOTE-ONLY. The addon's 54-provider scrape is CPU+memory heavy
  // enough to destabilize the whole container when several titles resolve at
  // once (the addon child shares the cgroup budget). The remote Render lane
  // runs the SAME addon on its own container with its own warm cache, so the
  // servers still flow — and the local addon stays healthy for the playback
  // proxies (/range-proxy, /proxy, /subtitle-file) the resolved streams use.
  const huge = (media.episodes || 0) > 120;
  {
    const base = REMOTE_PHOENIX;
    try {
      const jobsP = paths.map((p) => phoenixFetch(base, p, 40000, whitelist).catch(() => [] as StremioStream[]));
      const streamsAll = (await Promise.all(jobsP)).flat();
      const only = streamsAll.slice(0, 60);
      const out: ResolvedServer[] = [];
      const seen = new Set<string>();
      for (const st of only) {
        if (!isAnimeProviderStream(st.name || "", labels)) continue;
        const r = toResolved(st, out.length, base);
        if (!r) continue;
        const k = `${r.label}|${r.url.slice(-40)}`;
        if (seen.has(k)) continue;
        seen.add(k);
        out.push(r);
        if (out.length >= 24) break;
      }
      if (out.length) return out;
    } catch {
      /* fall through to the legacy path below */
    }
    if (huge) return [];
  }

  // legacy retry path — REMOTE only (never the local addon: no scrape
  // bursts on this container, period). Render may still have been waking.
  const deadline = Date.now() + 30000;
  const retryBase = REMOTE_PHOENIX;
  const jobs = paths.map((p) =>
    phoenixFetch(retryBase, p, 40000, whitelist).then((streams) => ({ streams, base: retryBase })).catch(() => ({ streams: [] as StremioStream[], base: retryBase }))
  );
  const settled = (await Promise.allSettled(jobs)) as PromiseSettledResult<{ streams: StremioStream[]; base: string }>[];
  let res = merge(settled);
  if (!res.length && Date.now() < deadline) {
    // WARM RETRY: the first round may have raced Render's cold scrape.
    await new Promise((r) => setTimeout(r, 2500));
    if (Date.now() >= deadline) return res;
    const retryJobs = paths.map((p) =>
      phoenixFetch(retryBase, p, 40000, whitelist).then((streams) => ({ streams, base: retryBase })).catch(() => ({ streams: [] as StremioStream[], base: retryBase }))
    );
    const retrySettled = (await Promise.allSettled(retryJobs)) as PromiseSettledResult<{ streams: StremioStream[]; base: string }>[];
    res = merge(retrySettled);
  }
  return res;
}

/* ---- user-wave tracking: the cache warmer backs off while users wait ---- */
const userWaves = { n: 0 };
function beginUserWave(): void {
  userWaves.n++;
}
function endUserWave(): void {
  userWaves.n = Math.max(0, userWaves.n - 1);
}
/** Heap-pressure gate the warmer reads before spending memory.
 *
 *  Two policies live here:
 *  - memoryTight(): resolve-side. Scrape-heavy lanes (PhoeniX fan-out, gotaku
 *    session chain, Livewire pages) are skipped when the heap is really
 *    pressured — the previous thresholds (220MB heap / 360MB RSS) sat BELOW
 *    the production idle RSS, so on the 1GB container those lanes were
 *    skipped on nearly every request — the "zero providers / only 1-2
 *    servers" reports.
 *  - downloadGateOpen(): the download-job POST guard. A job adds ~3-4 lane
 *    buffers + one remux pipe (~40MB) — refuse only when there is genuinely
 *    no room for that (the old gate 503'd EVERY download on production).
 */
export function memoryTight(): boolean {
  try {
    const m = process.memoryUsage();
    // heap cap is now 256MB (reserved pages count in RSS) — skip scrape-heavy
    // lanes only when the used heap is genuinely near that cap
    return m.heapUsed > 180 * 1024 * 1024 || m.external > 220 * 1024 * 1024 || m.rss > 600 * 1024 * 1024;
  } catch {
    return false;
  }
}

/** True when a download job would push the container into the OOM zone. */
/** Container memory ceiling — cgroup v2/v1 when the process is capped
 *  (the production container runs with a hard limit), 0 when uncapped. */
function cgroupMemoryLimit(): number {
  try {
    // eslint-disable-next-line @typescript-eslint/no-require-imports
    const fs = require("node:fs") as typeof import("node:fs");
    for (const p of ["/sys/fs/cgroup/memory.max", "/sys/fs/cgroup/memory/memory.limit_in_bytes"]) {
      try {
        const v = fs.readFileSync(p, "utf8").trim();
        if (v && v !== "max") {
          const n = parseInt(v, 10);
          if (Number.isFinite(n) && n > 0 && n < Number.MAX_SAFE_INTEGER) return n;
        }
      } catch {
        /* next path */
      }
    }
  } catch {
    /* no cgroup */
  }
  return 0;
}

/** True when a download job would push the container into the OOM zone.
 *
 *  HEADROOM-BASED (not absolute-RSS): the absolute thresholds still 503'd
 *  EVERY download on the production container — idle RSS there sits above
 *  the 880MB line (shared addon child + Next server; verified live), so
 *  users only ever saw "queued → error". A job really adds ~40MB (lane
 *  buffers + remux pipe); refuse only when the ACTUAL free memory cannot
 *  fit it. */
let cachedLimit = -1;
export function downloadGateOpen(): boolean {
  try {
    const m = process.memoryUsage();
    if (cachedLimit < 0) cachedLimit = cgroupMemoryLimit();
    const limit = cachedLimit;
    // hard abort zones regardless of headroom: heap blown or uncapped host at 2GB+
    if (m.heapUsed > 220 * 1024 * 1024 || m.external > 330 * 1024 * 1024) return false;
    if (limit > 0) {
      // capped container: a job needs ~130MB to stay comfortable (40MB job +
      // GC headroom + page-cache slack the remux spawn touches)
      return limit - m.rss > 130 * 1024 * 1024;
    }
    // uncapped host: only refuse when genuinely enormous
    return m.rss <= 2 * 1024 * 1024 * 1024;
  } catch {
    return true;
  }
}
export function userWaveActive(): boolean {
  return userWaves.n > 0;
}

/** Full resolution. Never throws; an empty list means every lane failed. */
export async function resolveAll(anilistId: number, episode: number, origin: string, force = false, fromWarmer = false): Promise<StreamsResult> {
  const cacheKey = `streams:${anilistId}:${episode}`;
  if (!force) {
    const fresh = cacheGet2<{ servers: ResolvedServer[]; lanes: Record<string, number> }>(`fresh:${cacheKey}`);
    if (fresh) return { anilistId, episode, servers: fresh.servers, lanes: fresh.lanes, cached: "fresh" };
    const stale = cacheGet2<{ servers: ResolvedServer[]; lanes: Record<string, number> }>(`stale:${cacheKey}`);
    if (stale) {
      // INSTANT stale answer + background refresh so the NEXT visit is fresh.
      // Dead tokenized URLs are covered by the player's auto-fallback chain.
      void resolveAllUncached(anilistId, episode, origin).catch(() => {});
      return { anilistId, episode, servers: stale.servers, lanes: stale.lanes, cached: "stale" };
    }
  }
  // in-flight dedup: concurrent requests for the same episode share one wave
  const inflightKey = `${anilistId}:${episode}:${force ? "f" : "c"}`;
  const existing = inflight.get(inflightKey);
  if (existing) return existing;
  if (!fromWarmer) beginUserWave();
  const job = (async () => {
    const result = await resolveAllUncached(anilistId, episode, origin, force);
    // when the primary PhoeniX lane hasn't landed yet keep the cache window
    // short so follow-up pickups (14s/34s) replace it with the full list
    const ttl = result.lanes.phoenix === 0 && result.servers.length ? 45e3 : FRESH_TTL;
    if (result.servers.length) cacheSet2(`fresh:${cacheKey}`, { servers: result.servers, lanes: result.lanes }, ttl);
    return result;
  })().finally(() => {
    inflight.delete(inflightKey);
    if (!fromWarmer) endUserWave();
  });
  inflight.set(inflightKey, job);
  return job;
}

const inflight = new Map<string, Promise<StreamsResult>>();

async function resolveAllUncached(anilistId: number, episode: number, origin: string, _force = false): Promise<StreamsResult> {
  const cacheKey = `streams:${anilistId}:${episode}`;
  const media = (await mediaLite(anilistId)) || {
    id: anilistId,
    idMal: null,
    format: null,
    title: { romaji: "", english: null, native: null },
    seasonYear: null,
  };
  const titles = Array.from(new Set([media.title.english, media.title.romaji, media.title.userPreferred as string | undefined].filter(Boolean) as string[]));
  if (typeof process !== "undefined" && process.env.ARCANE_DEBUG_LANES) {
    console.error(`[lane-debug] mediaLite(${anilistId}) ->`, media.title.english || media.title.romaji || "(NO TITLE)", "| titles:", JSON.stringify(titles));
  }

  // MEMORY GATE: the container shares the addon child's budget — when RSS is
  // already high, skip the scrape-heavy lanes (addon fan-out, Livewire/trpc
  // scrapes) and keep the cheap direct-id lanes that carry sub+dub anyway.
  const memTight = memoryTight();

  // LANE POOL + TIERED LANES. Measured across repeated production runs on the
  // 1GB platform container: justanime/megaplay/anipm/vidly/anikoto/kaa/
  // uniquestream/mmani carry the full sub+dub+hardsub list in every wave;
  // animegg/anime123/animepahe/mkissa/animeya/anizone/miruro/phoenix returned
  // 0-2 and their scrapes dominated the memory curve (ext 96→415MB, then the
  // heap cap killed the process). The core wave runs the productive lanes
  // only; the deep lanes join on explicit refetch (user pull-to-refresh) or
  // when the core wave comes up empty — each guarded by memoryTight().
  const core: Array<[string, (() => Promise<unknown>) | null]> = [
    ["justanime", () => justanimeServers(anilistId, episode)],
    ["megaplay", () => megaplayServers(anilistId, episode, media.idMal)],
    ["anipm", () => anipmServers(anilistId, titles, episode)],
    ["vidly", () => vidlyServers(anilistId, episode)],
    ["anikotoS", () => anikotoServers(titles, episode, false, media.seasonYear)],
    ["anikotoD", () => anikotoServers(titles, episode, true, media.seasonYear)],
    ["kaaS", () => kaaServers(titles, episode, false, media.seasonYear)],
    ["kaaD", () => kaaServers(titles, episode, true, media.seasonYear)],
    ["usqS", () => uniquestreamServers(titles, episode, false, media.idMal)],
    ["usqD", () => uniquestreamServers(titles, episode, true, media.idMal)],
    ["mmani", () => mmaniServers(titles, episode, media.seasonYear)],
    ["gotaku", memTight ? null : () => gotakuServers(titles, episode)],
  ];
  const deep: Array<[string, (() => Promise<unknown>) | null]> = [
    ["mirS", () => miruroServers(anilistId, titles, episode, false)],
    ["mirD", () => miruroServers(anilistId, titles, episode, true)],
    ["phoenix", () => phoeniXLane(origin, media, episode)],
    ["anizone", () => anizoneServers(titles, episode)],
    ["animepahe", () => animepaheServers(titles, episode)],
    ["mkissa", () => mkissaServers(anilistId, titles, episode)],
    ["animeya", () => animeyaServers(titles, episode, anilistId)],
    ["animegg", () => animeggServers(titles, episode)],
    ["anime123", () => anime123Servers(titles, episode)],
  ];
  // deep lanes join ONLY on explicit refetch (user pull-to-refresh) or when
  // the core wave comes up thin — kicked from the background refresh below
  const laneDefs: Array<[string, (() => Promise<unknown>) | null]> = _force ? [...core, ...deep] : core;
  const POOL = 5;
  const jobs: Record<string, Promise<unknown>> = {};
  let laneIdx = 0;
  let deepKicked = false;
  const startNextLanes = (): void => {
    while (laneIdx < laneDefs.length && Object.keys(jobs).length < POOL) {
      const [k, factory] = laneDefs[laneIdx++];
      if (!factory) continue; // gated off this round
      const p = factory().catch(() => undefined);
      jobs[k] = p;
      // slot frees when the lane settles (its guard timer still runs below)
      void p.then(() => {
        delete jobs[k];
        startNextLanes();
      });
    }
  };
  startNextLanes();
  /** Append the deep lanes to the live pool (thin-core recovery). */
  const kickDeepLanes = (): void => {
    if (deepKicked) return;
    deepKicked = true;
    laneDefs.push(...deep.filter((d) => !jobs[d[0]] && !settled[d[0]]));
    startNextLanes();
  };

  const settled: Record<string, unknown> = {};
  const anyCount = (): number =>
    Object.entries(settled).reduce((n, [, v]) => {
      if (!v) return n;
      if (Array.isArray(v)) return n + v.length;
      if (typeof v === "object" && v !== null && Array.isArray((v as { servers?: unknown[] }).servers)) return n + (v as { servers: unknown[] }).servers.length;
      return n;
    }, 0);
  // per-lane wall-clock guard: a stuck lane (captcha loops, huge payloads)
  // must never pin the wave or the background refresh. The scrape-heavy deep
  // lanes get a LONGER guard — the remote PhoeniX scrape measured ~25s cold
  // and the old flat 15s cap killed it right at the finish line (that wait is
  // what made every cold title resolve to "no servers").
  const SLOW_LANES = new Set(["phoenix", "mirS", "mirD", "animepahe", "mkissa", "gotaku"]);
  const laneGuardMs = (k: string): number => (SLOW_LANES.has(k) ? 47000 : 15000);
  const tracked = Object.entries(jobs).map(async ([k, p]) => {
    try {
      setLaneActivity(`${k}@${anilistId}:${episode}`);
      settled[k] = await Promise.race([
        p,
        new Promise((res) => setTimeout(() => res(undefined), laneGuardMs(k))),
      ]);
    } catch (err) {
      if (typeof process !== "undefined" && process.env.ARCANE_DEBUG_LANES) {
        console.error(`[lane-debug] ${k} REJECTED:`, (err as Error)?.message || err);
      }
      settled[k] = undefined;
    }
  });
  const allDone = Promise.allSettled(tracked).then(() => "all" as const);

  // FAST-FULL RESPONSE: the direct-id lanes (MegaPlay, AniPm, JustAnime,
  // Vidly, MKissa …) land in 1-3s and together carry the full sub+dub
  // server list — answering at the FIRST server (the old rule) is what left
  // users staring at 1-2 servers. The route now waits a short collect
  // window until at least MIN_FIRST_SERVERS have landed, or COLLECT_MS
  // passes, whichever comes first; slow lanes (PhoeniX cold scrapes, CF-
  // challenged sites) keep resolving in the background and refresh the
  // cache, and the player's follow-up pickups merge them in.
  const firstBatch = (async () => {
    const t0 = Date.now();
    while (Date.now() - t0 < MAX_WAIT_MS) {
      const elapsed = Date.now() - t0;
      if (anyCount() >= 4) return "first" as const;
      if (elapsed >= COLLECT_MS && anyCount() > 0) return "first" as const;
      // THIN CORE, EARLY DEEP KICK: the productive lanes are landing nothing
      // (obscure title / regional block) — pull the deep lanes into the pool
      // NOW so their 25-40s scrapes run inside this request instead of only
      // after the user pull-refreshes. The memory gate re-checks at kick time.
      if (elapsed >= COLLECT_MS && anyCount() < 3 && !memTight) kickDeepLanes();
      await new Promise((r) => setTimeout(r, 120));
    }
    return "timeout" as const;
  })();
  const outcome = await Promise.race([firstBatch, allDone]);

  const val = <T,>(k: string, fb: T): T => (settled[k] === undefined ? fb : (settled[k] as T));

  const wrap = (s: ResolvedServer): ResolvedServer => {
    if (s.url.startsWith("/")) return s;
    try {
      const u = new URL(s.url);
      if (u.origin === origin) return s;
    } catch {
      /* keep as-is */
    }
    return { ...s, url: proxyWrap(s.url, s.headers, s.meta, s.type) };
  };

  const build = () => {
    const phxServers = val<ResolvedServer[]>("phoenix", []);
    const anipmList = val<ResolvedServer[]>("anipm", []);
    const gotakuList = val<ResolvedServer[]>("gotaku", []);
    const megaplayList = val<ResolvedServer[]>("megaplay", []);
    const justanimeList = val<ResolvedServer[]>("justanime", []);
    const vidlyList = val<ResolvedServer[]>("vidly", []);
    const animeggList = val<ResolvedServer[]>("animegg", []);
    const anizoneList = val<ResolvedServer[]>("anizone", []);
    const anime123List = val<ResolvedServer[]>("anime123", []);
    const mmaniList = val<ResolvedServer[]>("mmani", []);
    const animepaheList = val<ResolvedServer[]>("animepahe", []);
    const mkissaList = val<ResolvedServer[]>("mkissa", []);
    const animeyaList = val<ResolvedServer[]>("animeya", []);
    const anikotoSubs = val<ResolvedServer[]>("anikotoS", []);
    const anikotoDubs = val<ResolvedServer[]>("anikotoD", []);
    const kaaServersSub = val<ResolvedServer[]>("kaaS", []);
    const kaaServersDub = val<ResolvedServer[]>("kaaD", []);
    const usqSubs = val<ResolvedServer[]>("usqS", []);
    const usqDubs = val<ResolvedServer[]>("usqD", []);
    const mirSubs = val<ResolvedServer[]>("mirS", []);
    const mirDubs = val<ResolvedServer[]>("mirD", []);
    // tag every lane with its audio lane type ("sub" = Japanese + soft subs,
    // "hardsub" = Japanese with burned-in subs, "dub" = English dub) so the
    // player can honor the Audio setting with exact matching — PhoeniX
    // providers self-describe via title/name ("(Dub)" suffix etc.) and the
    // soft-sub-capable lanes are tagged sub, the burn-in-only lanes hardsub.
    const SOFTSUB_LANES = new Set(["anipm", "miruro", "anikoto", "kaa", "uniquestream", "phoenix"]);
    const tag = (list: ResolvedServer[], audio: "sub" | "hardsub" | "dub", lane?: string): ResolvedServer[] =>
      list.map((s) => {
        const detected = audioDetect(s);
        if (detected) return { ...s, audio: detected };
        // lanes that carry soft-sub tracks stay "sub"; burn-in-only lanes
        // (their subs are rendered into the pixels) are "hardsub"
        if (lane && SOFTSUB_LANES.has(lane)) return { ...s, audio: audio === "hardsub" ? "sub" : audio };
        return { ...s, audio: audio === "sub" && lane ? "hardsub" : audio };
      });
    // EVERY foreign URL must be pre-wrapped through /api/proxy (same-origin
    // playback): provider CDNs send no CORS headers, so hls.js inside the
    // WebView can never fetch a raw cross-origin URL — the raw lanes listed
    // fine but then silently fell through the fallback chain. The proxy
    // replays the stream's OWN headers server-side (with the TLS-fingerprint
    // cascade for WAF-guarded CDNs).
    const ordered = dedupe([
      ...tag(phxServers, "sub", "phoenix").map(wrap),
      ...tag(anipmList, "sub", "anipm").map(wrap),
      ...tag(gotakuList, "sub", "gotaku").map(wrap),
      ...tag(megaplayList, "sub", "megaplay").map(wrap),
      ...tag(justanimeList, "sub", "justanime").map(wrap),
      ...tag(vidlyList, "sub", "vidly").map(wrap),
      ...tag(mkissaList, "sub", "mkissa").map(wrap),
      ...tag(animeyaList, "sub", "animeya").map(wrap),
      ...tag(animeggList, "sub", "animegg").map(wrap),
      ...tag(animepaheList, "sub", "animepahe").map(wrap),
      ...tag(mmaniList, "sub", "mmani").map(wrap),
      ...tag(anizoneList, "sub", "anizone").map(wrap),
      ...tag(anime123List, "sub", "anime123").map(wrap),
      ...tag(mirSubs, "sub", "miruro").map(wrap),
      ...tag(mirDubs, "dub", "miruro").map(wrap),
      ...tag(anikotoSubs, "sub", "anikoto").map(wrap),
      ...tag(anikotoDubs, "dub", "anikoto").map(wrap),
      ...tag(kaaServersSub, "sub", "kaa").map(wrap),
      ...tag(kaaServersDub, "dub", "kaa").map(wrap),
      ...tag(usqSubs, "sub", "uniquestream").map(wrap),
      ...tag(usqDubs, "dub", "uniquestream").map(wrap),
    ]);
    // play-first order: HLS (universally decodable h264) before direct-file
    // lanes (often HEVC — many devices/browser builds can't decode them and
    // would burn through the fallback chain first). Stable sort keeps the
    // lane priority inside each type.
    ordered.sort((a, b) => (a.type === "hls" ? 0 : 1) - (b.type === "hls" ? 0 : 1));
    const lanes: Record<string, number> = {
      phoenix: phxServers.length,
      anipm: anipmList.length,
      gotaku: gotakuList.length,
      megaplay: megaplayList.length,
      justanime: justanimeList.length,
      vidly: vidlyList.length,
      animegg: animeggList.length,
      anizone: anizoneList.length,
      anime123: anime123List.length,
      mmani: mmaniList.length,
      animepahe: animepaheList.length,
      mkissa: mkissaList.length,
      animeya: animeyaList.length,
      miruro: mirSubs.length + mirDubs.length,
      anikoto: anikotoSubs.length + anikotoDubs.length,
      kaa: kaaServersSub.length + kaaServersDub.length,
      uniquestream: usqSubs.length + usqDubs.length,
    };
    return { servers: ordered, lanes };
  };

  if (outcome === "first") {
    // answer with the fast lanes now; finish the slow lanes in the background
    const partial = build();
    if (partial.servers.length) {
      // fast playability probe of the top candidates — validated servers are
      // served first so the FIRST server the player tries actually plays
      // (this is what other anime apps do before listing streams)
      partial.servers = await validateServers(origin, partial.servers);
      cacheSet2(`fresh:${cacheKey}`, partial, 45e3);
    }
    // THIN CORE: the productive lanes came up nearly empty (obscure title,
    // regional blocks) — pull the deep lanes into the pool so the follow-up
    // pickups still grow the list. The memory gate re-checks at kick time.
    if (partial.servers.length < 3 && !memTight) kickDeepLanes();
    // INCREMENTAL refresh: as every late lane (PhoeniX remote wave, AniPm,
    // KAA, UniqueStream, Miruro) lands, rebuild + re-validate + refresh the
    // cache IMMEDIATELY — the watch page's follow-up pickups then see the
    // growing server list within seconds instead of waiting for the whole
    // wave to finish (that wait is what left users with 1-2 servers).
    let lastCount = partial.servers.length;
    void (async () => {
      let done = false;
      void allDone.then(() => {
        done = true;
      });
      while (!done) {
        await new Promise((r) => setTimeout(r, 2000));
        const now = build();
        if (now.servers.length > lastCount) {
          lastCount = now.servers.length;
          try {
            now.servers = await validateServers(origin, now.servers);
          } catch {
            /* keep unvalidated order */
          }
          cacheSet2(`fresh:${cacheKey}`, now, FRESH_TTL);
          cacheSet2(`stale:${cacheKey}`, now, STALE_TTL);
        }
      }
      const full = build();
      if (full.servers.length > lastCount) {
        try {
          full.servers = await validateServers(origin, full.servers);
        } catch {
          /* keep unvalidated order */
        }
        cacheSet2(`fresh:${cacheKey}`, full, FRESH_TTL);
        cacheSet2(`stale:${cacheKey}`, full, STALE_TTL);
      }
    })().catch(() => {});
    return { anilistId, episode, servers: partial.servers, lanes: partial.lanes, cached: "none" };
  }

  const result = build();
  if (result.servers.length) {
    result.servers = await validateServers(origin, result.servers);
    cacheSet2(`stale:${cacheKey}`, result, STALE_TTL);
    return { anilistId, episode, servers: result.servers, lanes: result.lanes, cached: "none" };
  }
  // ALL LANES EMPTY (the "stuck on loading — no servers" bug): give the deep
  // lanes one bounded extra window inside the SAME request. The client's
  // empty-state retries join this in-flight job, so every retry rides this
  // wait instead of each spawning a fresh wave that repeats the same misses.
  if (!memTight) {
    kickDeepLanes();
    const deadline = Date.now() + EMPTY_EXTRA_MS;
    while (Date.now() < deadline) {
      await new Promise((r) => setTimeout(r, 400));
      if (anyCount() > 0) break;
    }
    const late = build();
    if (late.servers.length) {
      late.servers = await validateServers(origin, late.servers);
      cacheSet2(`fresh:${cacheKey}`, late, 45e3);
      cacheSet2(`stale:${cacheKey}`, late, STALE_TTL);
      return { anilistId, episode, servers: late.servers, lanes: late.lanes, cached: "none" };
    }
  }
  return { anilistId, episode, servers: result.servers, lanes: result.lanes, cached: "none" };
}

/** Detect sub/dub from a PhoeniX provider stream's own title/name. */
function audioDetect(s: ResolvedServer): "sub" | "hardsub" | "dub" | null {
  const hay = `${s.label} ${s.meta?.usq || ""}`.toLowerCase();
  if (/\bdub(s|bed)?\b|\benglish\b|\beng\b/.test(hay)) return "dub";
  if (/\bhard\s*sub|hardsub|\bhard\b/.test(hay)) return "hardsub";
  if (/\bsub(s|bed)?\b|\bjapanese\b|\bjp\b/.test(hay)) return "sub";
  return null;
}

/**
 * Fast playability probe (how other anime apps pre-validate streams):
 * a content-aware GET against the FINAL playback URL (through our own
 * proxy, exactly what the player will do). Validated candidates are ordered
 * first so playback starts instantly on a server that actually responds.
 *
 * The probe checks the BODY, not just the status: Cloudflare/WAF block
 * pages arrive with HTTP 200 + HTML, which the status-only probe wrongly
 * passed (that is exactly how dead sub/dub lanes ended up first in the
 * list and the player "played" an error page). Now:
 *   · HLS  — the body must start with #EXTM3U (full playlist body, small);
 *   · MP4  — the content-type must be a media type, never text/html.
 * Never adds more than ~3.5s (parallel), and dead lanes are pushed to the
 * back instead of burning the player's auto-fallback chain.
 */
async function validateServers(origin: string, servers: ResolvedServer[]): Promise<ResolvedServer[]> {
  const top = servers.slice(0, 10);
  const rest = servers.slice(10);
  const probe = async (s: ResolvedServer): Promise<boolean> => {
    const abs = s.url.startsWith("/") ? `${origin}${s.url}` : s.url;
    const ctrl = new AbortController();
    const t = setTimeout(() => ctrl.abort(), 3200);
    try {
      const isHls = s.type === "hls";
      if (isHls) {
        const res = await fetch(abs, {
          headers: { "User-Agent": UA },
          signal: ctrl.signal,
          redirect: "follow",
          cache: "no-store",
        });
        if (res.status !== 200 && res.status !== 206) return false;
        const head = (await res.text()).slice(0, 64).trimStart();
        return head.startsWith("#EXTM3U");
      }
      const res = await fetch(abs, {
        headers: { Range: "bytes=0-1", "User-Agent": UA },
        signal: ctrl.signal,
        redirect: "follow",
        cache: "no-store",
      });
      if (res.status !== 200 && res.status !== 206) return false;
      const ct = res.headers.get("content-type") || "";
      return !ct.includes("text/html");
    } catch {
      return false;
    } finally {
      clearTimeout(t);
    }
  };
  const settled = await Promise.all(top.map(async (s) => ({ s, ok: await probe(s) })));
  const good = settled.filter((x) => x.ok).map((x) => ({ ...x.s, validated: true }));
  const bad = settled.filter((x) => !x.ok).map((x) => x.s);
  return [...good, ...bad, ...rest];
}
