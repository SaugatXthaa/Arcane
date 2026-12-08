import type { Media, Settings, StreamSource } from "./types";
import { streamsBase as shellStreamsBase, packagedShell as isPackagedShell, hardFetch } from "./shell";

/**
 * Anime streaming-source layer (client side).
 *
 * All provider lanes resolve SERVER-SIDE in /api/streams — 16 anime
 * providers, permanently integrated (no runtime dependence on other repos):
 *   1. PhoeniX     — the user's ignatiusphoenix addon (anime-classified
 *      whitelist, imdb + tmdb paths raced)
 *   2. AniPm       — anipm.pk settlar API (sub / hardsub / dub channels)
 *   3. MegaPlay    — megaplay.buzz (anilist-direct routes, AES sources,
 *      signed CDN URLs)
 *   4. JustAnime   — core.justanime.to (megaplay/zokoanime/animegg tracks)
 *   5. Vidly       — vidly.pro (sealed-payload streams)
 *   6. MKissa      — api.mkissa.net (signed + GCM-enveloped GraphQL)
 *   7. Animeya     — animeya.cc trpc (HLS + Mp4 lanes)
 *   8. AnimeGG     — animegg.org (hard-sub mirrors)
 *   9. AnimePahe   — animepahe.pw (kwik deobfuscation, hard subs)
 *  10. MMani       — mmani.com / play.anien.top
 *  11. AniZone     — anizone.to (Livewire site)
 *  12. 123Anime    — 123animehub.cc (echovideo hardsub)
 *  13. Anikoto     — anikototv.to (megaplay AES lanes)
 *  14. KickAssAnime — kaa.lt (fsearch + cat-player manifests)
 *  15. AnimeStream — anime.uniquestream.net (key-unwrap HLS)
 *  16. Miruro      — miruro.cx (XOR-obfuscated API, CF cascade)
 *
 * Every foreign URL is wrapped through /api/proxy, so ALL servers play in
 * ARCANE's own player — no embeds, no external players, no ads. The watch
 * page auto-falls-back to the next server on playback errors.
 */

export const SITE_ORIGIN = "https://anime-app-l6v5.zai-ai.site";

/** Kept for compatibility — the shell helper is the single source now. */
function streamsBase(): string {
  return shellStreamsBase();
}

/**
 * Proxy-wrapped URLs come back from the resolver as absolute site URLs (or
 * legacy relative "/api/proxy?.." paths from older caches) — the packaged
 * shells live on capacitor://localhost, so a relative URL there can never
 * play. Normalize EVERY server URL to an absolute site URL before use.
 */
function absolutizeUrl(url: string): string {
  if (!url.startsWith("/")) return url;
  if (typeof window === "undefined") return `${SITE_ORIGIN}${url}`;
  return isPackagedShell() ? `${SITE_ORIGIN}${url}` : `${window.location.origin}${url}`;
}

export interface WatchServer {
  id: string;
  label: string;
  group: string;
  kind: "direct";
  /** Audio lane: "sub" = Japanese + soft subs, "hardsub" = Japanese with
   *  burned-in subs, "dub" = English dub lane. */
  audio?: "sub" | "hardsub" | "dub";
  /** true once the resolver's playability probe passed for this server —
   *  the picker must start playback on a PROVEN-alive server, never on one
   *  that merely parsed (Cloudflare block pages used to parse fine). */
  validated?: boolean;
  /** OP/ED skip windows carried by the lane (gotaku + PhoeniX providers). */
  intro?: { start: number; end: number } | null;
  outro?: { start: number; end: number } | null;
  /** Provider subtitle tracks (VTT) for this lane — surfaced in the player
   *  subtitle menu and translatable through /api/subs/translate. */
  subtitles?: { label: string; url: string; lang?: string }[];
  source: StreamSource;
}

export interface StreamsLanes {
  phoenix: number;
  anipm: number;
  megaplay: number;
  justanime: number;
  vidly: number;
  animegg: number;
  anizone: number;
  anime123: number;
  mmani: number;
  animepahe: number;
  mkissa: number;
  animeya: number;
  miruro: number;
  anikoto: number;
  kaa: number;
  uniquestream: number;
}

export interface ResolvedServers {
  servers: WatchServer[];
  lanes: StreamsLanes;
  cached: "fresh" | "stale" | "none";
}

function toWatchServer(raw: {
  id: string;
  label: string;
  group: string;
  quality: string;
  url: string;
  type: "hls" | "mp4";
  audio?: "sub" | "hardsub" | "dub";
  validated?: boolean;
  intro?: { start: number; end: number } | null;
  outro?: { start: number; end: number } | null;
  subtitles?: { label: string; url: string; lang?: string }[];
}): WatchServer {
  return {
    id: raw.id,
    label: raw.label,
    group: raw.group,
    kind: "direct",
    audio: raw.audio,
    validated: raw.validated,
    intro: raw.intro || null,
    outro: raw.outro || null,
    subtitles: (raw.subtitles || []).map((s) => ({ label: s.label || "Subtitle", url: absolutizeUrl(s.url), lang: s.lang })),
    source: { quality: raw.quality || "auto", url: absolutizeUrl(raw.url), type: raw.type, label: raw.label, audio: raw.audio },
  };
}

// ---------------------------------------------------------------------------
// Instant-play prefetch — the tap-to-play engine.
//
// Every anime card on the home feed fires prefetchServers() the moment the
// user TAPS it, so /api/streams is already resolving while the watch page
// mounts. resolveServers() picks the in-flight/finished promise up instantly:
// the player starts on the first server the moment the page renders.
// ---------------------------------------------------------------------------
const prefetchMap = new Map<string, Promise<ResolvedServers>>();

export function prefetchServers(mediaId: number, ep: number): void {
  const key = `${mediaId}:${ep}`;
  if (prefetchMap.has(key)) return;
  const job = hardFetch(`${streamsBase()}/api/streams?anilist_id=${mediaId}&episode=${ep}`, undefined, 30000)
    .then((res) => (res.ok ? res.json() : { servers: [] }))
    .then((data) => ({
      servers: ((data as { servers?: Parameters<typeof toWatchServer>[0][] }).servers || []).map(toWatchServer).filter((s) => !!s.source.url),
      lanes: (data as { lanes?: Partial<StreamsLanes> }).lanes || {},
      cached: (data as { cached?: "fresh" | "stale" | "none" }).cached || "none",
    }))
    .catch(() => ({ servers: [], lanes: {}, cached: "none" as const }));
  prefetchMap.set(key, job as unknown as Promise<ResolvedServers>);
  // keep the map small
  setTimeout(() => prefetchMap.delete(key), 90_000);
}

/** Take a prefetched resolution (if any) — used by resolveServers. */
async function takePrefetch(mediaId: number, ep: number): Promise<ResolvedServers | null> {
  const key = `${mediaId}:${ep}`;
  const job = prefetchMap.get(key);
  if (!job) return null;
  try {
    const r = (await Promise.race([job, new Promise((res) => setTimeout(() => res(null), 20000))])) as ResolvedServers | null;
    return r && r.servers.length ? r : null;
  } catch {
    return null;
  }
}

/** Resolve every provider lane for one episode (server-side, cached). */
export async function resolveServers(media: Pick<Media, "id">, ep: number, settings?: Settings, refetch = false): Promise<ResolvedServers> {
  const doh = settings?.antiBlockDns ? "&doh=1" : "";
  const empty: ResolvedServers = {
    servers: [],
    lanes: { phoenix: 0, anipm: 0, megaplay: 0, justanime: 0, vidly: 0, animegg: 0, anizone: 0, anime123: 0, mmani: 0, animepahe: 0, mkissa: 0, animeya: 0, miruro: 0, anikoto: 0, kaa: 0, uniquestream: 0 },
    cached: "none",
  };
  if (!refetch) {
    // tap-prefetch hit — servers may already be here before the page mounted
    const pre = await takePrefetch(media.id, ep);
    if (pre) return pre;
  }
  try {
    const res = await hardFetch(`${streamsBase()}/api/streams?anilist_id=${media.id}&episode=${ep}${refetch ? "&refetch=1" : ""}${doh}`, {
      signal: AbortSignal.timeout(50000),
    });
    if (!res.ok) return empty;
    const data = (await res.json()) as {
      servers?: Array<{ id: string; label: string; group: string; quality: string; url: string; type: "hls" | "mp4"; audio?: "sub" | "hardsub" | "dub"; intro?: { start: number; end: number } | null; outro?: { start: number; end: number } | null }>;
      lanes?: Partial<StreamsLanes>;
      cached?: "fresh" | "stale" | "none";
    };
    const servers = (data.servers || []).map(toWatchServer).filter((s) => !!s.source.url);
    return {
      servers,
      lanes: {
        phoenix: data.lanes?.phoenix || 0,
        anipm: data.lanes?.anipm || 0,
        megaplay: data.lanes?.megaplay || 0,
        justanime: data.lanes?.justanime || 0,
        vidly: data.lanes?.vidly || 0,
        animegg: data.lanes?.animegg || 0,
        anizone: data.lanes?.anizone || 0,
        anime123: data.lanes?.anime123 || 0,
        mmani: data.lanes?.mmani || 0,
        animepahe: data.lanes?.animepahe || 0,
        mkissa: data.lanes?.mkissa || 0,
        animeya: data.lanes?.animeya || 0,
        miruro: data.lanes?.miruro || 0,
        anikoto: data.lanes?.anikoto || 0,
        kaa: data.lanes?.kaa || 0,
        uniquestream: data.lanes?.uniquestream || 0,
      },
      cached: data.cached || "none",
    };
  } catch {
    return empty;
  }
}

/**
 * Does this server carry the wanted audio lane? Lane preferences cascade:
 *   sub     → sub, else hardsub, else any Japanese lane
 *   hardsub → hardsub, else sub, else any Japanese lane
 *   dub     → dub, else anything
 * Checks the explicit `audio` tag first, then the label ("Dub"/"Hard"
 * suffixes from the lanes).
 */
export function serverMatchesAudio(s: WatchServer, lang: string): boolean {
  const want = String(lang || "sub").toLowerCase();
  if (want.startsWith("d") || want.startsWith("e")) {
    // dub requested
    if (s.audio) return s.audio === "dub";
    const hay = `${s.label} ${s.source?.label || ""}`.toLowerCase();
    return /\bdub(s|bed)?\b|\benglish\b|\beng\b/.test(hay);
  }
  // sub-family requested
  if (s.audio) return s.audio === want || (want === "hardsub" && s.audio === "sub") || (want === "sub" && s.audio === "hardsub");
  const hay = `${s.label} ${s.source?.label || ""}`.toLowerCase();
  const isDub = /\bdub(s|bed)?\b|\benglish\b|\beng\b/.test(hay);
  return !isDub;
}

/** The server to start with: preferred audio lane first, then preferred slot,
 *  else the first one. Sub-family preference falls back across the pool.
 *  Within a pool, servers that PASSED the resolver's playability probe are
 *  always preferred over unvalidated ones — playback must start on a server
 *  that is proven alive, otherwise the user sits through fallback churn
 *  (this is what made sub↔dub switching look like it "did nothing": the
 *  first lane pick was a dead Cloudflare-blocked stream that fell back to
 *  the other language's server). */
export function pickPreferredServer(servers: WatchServer[], settings: Settings): WatchServer | null {
  if (!servers.length) return null;
  // honor the Audio setting: start on a server that carries the chosen lane
  const want = settings.audioLang === "dub" ? "dub" : settings.audioLang || "sub";
  const matching = servers.filter((s) => serverMatchesAudio(s, want));
  const pool = matching.length ? matching : servers;
  const proven = pool.filter((s) => s.validated);
  const candidates = proven.length ? proven : pool;
  if (settings.defaultServer !== "auto") {
    const idx = Number(settings.defaultServer) - 1;
    if (!Number.isNaN(idx) && idx >= 0 && idx < candidates.length) return candidates[idx];
  }
  return candidates[0];
}

/**
 * Next auto-fallback server after a failed one (skips already-failed ids and
 * stays on the user's chosen audio lane whenever any matching server is
 * left — only falls out of the lane pool when nothing else is available).
 */
export function nextFallbackServer(servers: WatchServer[], failedIds: Set<string>, currentId: string | null, audioLang?: string): WatchServer | null {
  if (!servers.length) return null;
  const startIdx = Math.max(0, servers.findIndex((s) => s.id === currentId));
  const pool = audioLang ? servers.filter((s) => serverMatchesAudio(s, audioLang)) : servers;
  // prefer lane servers that passed the resolver probe (dead tokens lose the
  // race against proven ones instead of being tried first)
  const provenPool = pool.filter((s) => s.validated);
  const ordered = provenPool.length ? [...provenPool, ...pool.filter((s) => !s.validated)] : pool;
  for (let i = 1; i <= ordered.length; i++) {
    const cand = ordered[(Math.max(0, ordered.findIndex((s) => s.id === currentId)) + i) % ordered.length];
    if (!failedIds.has(cand.id)) return cand;
  }
  const provenAll = servers.filter((s) => s.validated);
  const orderedAll = provenAll.length ? [...provenAll, ...servers.filter((s) => !s.validated)] : servers;
  for (let i = 1; i <= orderedAll.length; i++) {
    const cand = orderedAll[(startIdx + i) % orderedAll.length];
    if (!failedIds.has(cand.id)) return cand;
  }
  return null;
}

/** Downloadable (direct) sources for the download sheet — HLS and MP4 both. */
export function downloadableSources(servers: WatchServer[]): StreamSource[] {
  return servers.filter((s) => s.kind === "direct").map((s) => s.source as StreamSource);
}

/**
 * Build a server-side download URL for one source at a requested quality.
 * HLS sources are transmuxed to MP4 server-side (full speed, no throttle,
 * disk-cached); MP4 sources stream straight through.
 */
export function downloadUrl(
  source: StreamSource,
  opts: { name: string; quality?: string }
): string {
  const b64 = (s: string) => {
    // browser-safe base64url
    const bytes = new TextEncoder().encode(s);
    let bin = "";
    bytes.forEach((b) => (bin += String.fromCharCode(b)));
    return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  };
  const p = new URLSearchParams({ u: b64(source.url), t: source.type, quality: opts.quality || "auto" });
  try {
    // eslint-disable-next-line @typescript-eslint/no-var-requires
    const { useSettings } = require("./stores") as typeof import("./stores");
    if (useSettings.getState().settings.antiBlockDns) p.set("doh", "1");
  } catch {
    /* settings store not ready — default off */
  }
  if (source.headers && Object.keys(source.headers).length) p.set("h", b64(JSON.stringify(source.headers)));
  p.set("name", opts.name);
  return `${streamsBase()}/api/download?${p.toString()}`;
}

/** Download URL for a proxied /api/proxy stream (unwraps back to the origin). */
export function downloadUrlFromProxied(proxiedUrl: string, opts: { name: string; quality?: string }): string | null {
  try {
    const u = new URL(proxiedUrl, typeof window !== "undefined" ? window.location.origin : SITE_ORIGIN);
    const target = u.searchParams.get("u");
    if (!target) return null;
    const headers = u.searchParams.get("h") || "";
    const p = new URLSearchParams({ u: target, t: "hls", quality: opts.quality || "auto", name: opts.name });
    if (headers) p.set("h", headers);
    return `${streamsBase()}/api/download?${p.toString()}`;
  } catch {
    return null;
  }
}
