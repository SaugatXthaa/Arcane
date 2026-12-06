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
import { phoenixFetch, phoenixPaths, toResolved, REMOTE_PHOENIX, animeWhitelistQuery, animeSourceMeta, isAnimeProviderStream, addonInternalOrigin, type StremioStream } from "./phoenix";

const FRESH_TTL = 2.5 * 60e3;
const STALE_TTL = 12 * 60 * 60e3;
// the fastest lane (anipm/miruro/phoenix) answers within a few seconds; the
// route returns at the FIRST playable server — anything slower keeps
// resolving in the background for the cache
const MAX_WAIT_MS = 18000;

export interface MediaLite {
  id: number;
  idMal: number | null;
  format: string | null;
  title: { romaji: string; english: string | null; native?: string | null; userPreferred?: string | null };
  seasonYear: number | null;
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
      id idMal format seasonYear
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
  // cold title and Render needs ~30s to wake from hibernation): the route
  // answers at the first lane anyway (INSTANT-FIRST-RESPONSE), while this
  // lane keeps resolving in the background and the incremental cache
  // refresh ships its results to the follow-up pickups.
  const bases: Array<{ base: string; timeoutMs: number }> = [
    { base: addonInternalOrigin(), timeoutMs: 50000 },
    { base: origin, timeoutMs: 48000 },
    { base: REMOTE_PHOENIX, timeoutMs: 42000 },
  ];
  const jobs = bases.flatMap(({ base, timeoutMs }) =>
    paths.map((p) => phoenixFetch(base, p, timeoutMs, whitelist).then((streams) => ({ streams, base })).catch(() => ({ streams: [] as StremioStream[], base })))
  );
  const settled = (await Promise.allSettled(jobs)) as PromiseSettledResult<{ streams: StremioStream[]; base: string }>[];
  let res = merge(settled);
  if (!res.length) {
    // WARM RETRY: the first round may have raced the addon's cold scrape
    // (its per-series cache is now warm, so this round lands in seconds) and
    // Render may still have been waking up. One extra round, then give up.
    await new Promise((r) => setTimeout(r, 2500));
    const retryBases: Array<{ base: string; timeoutMs: number }> = [
      { base: addonInternalOrigin(), timeoutMs: 30000 },
      { base: REMOTE_PHOENIX, timeoutMs: 36000 },
    ];
    const retryJobs = retryBases.flatMap(({ base, timeoutMs }) =>
      paths.map((p) => phoenixFetch(base, p, timeoutMs, whitelist).then((streams) => ({ streams, base })).catch(() => ({ streams: [] as StremioStream[], base })))
    );
    const retrySettled = (await Promise.allSettled(retryJobs)) as PromiseSettledResult<{ streams: StremioStream[]; base: string }>[];
    res = merge(retrySettled);
  }
  return res;
}

/** Full resolution. Never throws; an empty list means every lane failed. */
export async function resolveAll(anilistId: number, episode: number, origin: string, force = false): Promise<StreamsResult> {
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
  const job = (async () => {
    const result = await resolveAllUncached(anilistId, episode, origin, force);
    // when the primary PhoeniX lane hasn't landed yet keep the cache window
    // short so follow-up pickups (14s/34s) replace it with the full list
    const ttl = result.lanes.phoenix === 0 && result.servers.length ? 45e3 : FRESH_TTL;
    if (result.servers.length) cacheSet2(`fresh:${cacheKey}`, { servers: result.servers, lanes: result.lanes }, ttl);
    return result;
  })().finally(() => inflight.delete(inflightKey));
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

  const jobs: Record<string, Promise<unknown>> = {
    phoenix: phoeniXLane(origin, media, episode),
    anipm: anipmServers(titles, episode, media.seasonYear),
    anikotoS: anikotoServers(titles, episode, false, media.seasonYear),
    anikotoD: anikotoServers(titles, episode, true, media.seasonYear),
    kaaS: kaaServers(titles, episode, false, media.seasonYear),
    kaaD: kaaServers(titles, episode, true, media.seasonYear),
    usqS: uniquestreamServers(titles, episode, false, media.idMal),
    usqD: uniquestreamServers(titles, episode, true, media.idMal),
    mirS: miruroServers(anilistId, titles, episode, false),
    mirD: miruroServers(anilistId, titles, episode, true),
  };

  const settled: Record<string, unknown> = {};
  const anyCount = (): number =>
    Object.entries(settled).reduce((n, [, v]) => {
      if (!v) return n;
      if (Array.isArray(v)) return n + v.length;
      if (typeof v === "object" && v !== null && Array.isArray((v as { servers?: unknown[] }).servers)) return n + (v as { servers: unknown[] }).servers.length;
      return n;
    }, 0);
  const tracked = Object.entries(jobs).map(async ([k, p]) => {
    try {
      settled[k] = await p;
    } catch {
      settled[k] = undefined;
    }
  });
  const allDone = Promise.allSettled(tracked).then(() => "all" as const);

  // INSTANT-FIRST-RESPONSE: answer the moment the first lane yields at least
  // one playable server (polled every 150ms) — playback starts right then;
  // the remaining lanes finish in the background and refresh the cache.
  const firstBatch = (async () => {
    const t0 = Date.now();
    while (Date.now() - t0 < MAX_WAIT_MS) {
      if (anyCount() > 0) return "first" as const;
      await new Promise((r) => setTimeout(r, 150));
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
    const anipmRes = val<{ servers: ResolvedServer[]; hasSub: boolean; hasDub: boolean }>("anipm", { servers: [], hasSub: false, hasDub: false });
    const anikotoSubs = val<ResolvedServer[]>("anikotoS", []);
    const anikotoDubs = val<ResolvedServer[]>("anikotoD", []);
    const kaaServersSub = val<ResolvedServer[]>("kaaS", []);
    const kaaServersDub = val<ResolvedServer[]>("kaaD", []);
    const usqSubs = val<ResolvedServer[]>("usqS", []);
    const usqDubs = val<ResolvedServer[]>("usqD", []);
    const mirSubs = val<ResolvedServer[]>("mirS", []);
    const mirDubs = val<ResolvedServer[]>("mirD", []);
    // tag every lane with its audio language ("sub" = Japanese, "dub" = English
    // dub) so the player can honor the Audio setting with exact matching —
    // PhoeniX providers self-describe via title/name ("(Dub)" suffix etc.)
    const tag = (list: ResolvedServer[], audio: "sub" | "dub"): ResolvedServer[] =>
      list.map((s) => ({ ...s, audio: audioDetect(s) ?? audio }));
    const ordered = dedupe([
      ...tag(phxServers, "sub").map(wrap),
      ...tag(anipmRes.servers, "sub").map(wrap),
      ...tag(mirSubs, "sub").map(wrap),
      ...tag(mirDubs, "dub").map(wrap),
      ...tag(anikotoSubs, "sub").map(wrap),
      ...tag(anikotoDubs, "dub").map(wrap),
      ...tag(kaaServersSub, "sub").map(wrap),
      ...tag(kaaServersDub, "dub").map(wrap),
      ...tag(usqSubs, "sub").map(wrap),
      ...tag(usqDubs, "dub").map(wrap),
    ]);
    // play-first order: HLS (universally decodable h264) before direct-file
    // lanes (often HEVC — many devices/browser builds can't decode them and
    // would burn through the fallback chain first). Stable sort keeps the
    // lane priority inside each type.
    ordered.sort((a, b) => (a.type === "hls" ? 0 : 1) - (b.type === "hls" ? 0 : 1));
    const lanes: Record<string, number> = {
      phoenix: phxServers.length,
      anipm: anipmRes.servers.length,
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
  }
  return { anilistId, episode, servers: result.servers, lanes: result.lanes, cached: "none" };
}

/** Detect sub/dub from a PhoeniX provider stream's own title/name. */
function audioDetect(s: ResolvedServer): "sub" | "dub" | null {
  const hay = `${s.label} ${s.meta?.usq || ""}`.toLowerCase();
  if (/\bdub(s|bed)?\b|\benglish\b|\beng\b/.test(hay)) return "dub";
  if (/\bsub(s|bed)?\b|\bjapanese\b|\bjp\b/.test(hay)) return "sub";
  return null;
}

/**
 * Fast playability probe (how other anime apps pre-validate streams):
 * a 2.6s-capped ranged GET against the FINAL playback URL (through our own
 * proxy, exactly what the player will do). Validated candidates are ordered
 * first so playback starts instantly on a server that actually responds.
 * Never adds more than ~2.6s, and dead lanes are pushed to the back instead
 * of burning the player's auto-fallback chain.
 */
async function validateServers(origin: string, servers: ResolvedServer[]): Promise<ResolvedServer[]> {
  const top = servers.slice(0, 6);
  const rest = servers.slice(6);
  const probe = async (s: ResolvedServer): Promise<boolean> => {
    const abs = s.url.startsWith("/") ? `${origin}${s.url}` : s.url;
    const ctrl = new AbortController();
    const t = setTimeout(() => ctrl.abort(), 2600);
    try {
      const res = await fetch(abs, {
        headers: { Range: "bytes=0-1", "User-Agent": UA },
        signal: ctrl.signal,
        redirect: "follow",
        cache: "no-store",
      });
      // 200/206/416-with-body = alive; 403/404/410/5xx = dead token or gone
      return res.status === 200 || res.status === 206;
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
