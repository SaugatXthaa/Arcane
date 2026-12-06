import type { Media, Settings, StreamSource } from "./types";

/**
 * Anime streaming-source layer (client side).
 *
 * All provider lanes now resolve SERVER-SIDE in /api/streams:
 *   1. PhoeniX  — PRIMARY (the user's own ignatiusphoenix addon ships inside
 *      the deployment; imdb + tmdb id paths are raced in parallel so no more
 *      empty "no servers" rounds)
 *   2. AniPm    — ani.pm / anipm.pk (AniList/MAL-native, HLS + subtitles)
 *   3. Miruro   — miruro.cx (AniList-native port of the user's miruro-api)
 *   4. Anikoto  — anikototv.to (megaplay AES lanes)
 *   5. KickAssAnime — kaa.lt (astro-island manifest lanes)
 *   6. AnimeStream  — anime.uniquestream.net (key-unwrap HLS lanes)
 *
 * Every foreign URL is wrapped through /api/proxy, so ALL servers play in
 * ARCANE's own player — no embeds, no external players, no ads. The watch
 * page auto-falls-back to the next server on playback errors.
 */

/** Origin of the deployed site that carries the resolver (packaged shells). */
const SITE_ORIGIN = "https://anime-app-l6v5.zai-ai.site";

function packagedShell(): boolean {
  if (typeof window === "undefined") return false;
  const origin = window.location.origin;
  return (
    origin.startsWith("capacitor://") ||
    origin.startsWith("ionic:") ||
    origin.startsWith("anime://") ||
    /^https?:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(origin)
  );
}

function streamsBase(): string {
  return packagedShell() ? SITE_ORIGIN : "";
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
  return packagedShell() ? `${SITE_ORIGIN}${url}` : `${window.location.origin}${url}`;
}

export interface WatchServer {
  id: string;
  label: string;
  group: string;
  kind: "direct";
  /** "sub" = Japanese audio lane, "dub" = English dub lane. */
  audio?: "sub" | "dub";
  source: StreamSource;
}

export interface StreamsLanes {
  phoenix: number;
  anipm: number;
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
  audio?: "sub" | "dub";
}): WatchServer {
  return {
    id: raw.id,
    label: raw.label,
    group: raw.group,
    kind: "direct",
    audio: raw.audio,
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
  const job = fetch(`${streamsBase()}/api/streams?anilist_id=${mediaId}&episode=${ep}`)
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
    lanes: { phoenix: 0, anipm: 0, miruro: 0, anikoto: 0, kaa: 0, uniquestream: 0 },
    cached: "none",
  };
  if (!refetch) {
    // tap-prefetch hit — servers may already be here before the page mounted
    const pre = await takePrefetch(media.id, ep);
    if (pre) return pre;
  }
  try {
    const res = await fetch(`${streamsBase()}/api/streams?anilist_id=${media.id}&episode=${ep}${refetch ? "&refetch=1" : ""}${doh}`, {
      signal: AbortSignal.timeout(50000),
    });
    if (!res.ok) return empty;
    const data = (await res.json()) as {
      servers?: Array<{ id: string; label: string; group: string; quality: string; url: string; type: "hls" | "mp4"; audio?: "sub" | "dub" }>;
      lanes?: Partial<StreamsLanes>;
      cached?: "fresh" | "stale" | "none";
    };
    const servers = (data.servers || []).map(toWatchServer).filter((s) => !!s.source.url);
    return {
      servers,
      lanes: {
        phoenix: data.lanes?.phoenix || 0,
        anipm: data.lanes?.anipm || 0,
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
 * Does this server carry the wanted audio language? Checks the explicit
 * `audio` tag first, then the label ("Dub"/"Sub" suffixes from the lanes).
 */
export function serverMatchesAudio(s: WatchServer, lang: string): boolean {
  const wantDub = String(lang).toLowerCase().startsWith("e"); // "english"
  if (s.audio) return wantDub ? s.audio === "dub" : s.audio === "sub";
  const hay = `${s.label} ${s.source?.label || ""}`.toLowerCase();
  const isDub = /\bdub(s|bed)?\b|\benglish\b|\beng\b/.test(hay);
  return wantDub ? isDub : !isDub;
}

/** The server to start with: preferred audio language first, then preferred slot, else the first one. */
export function pickPreferredServer(servers: WatchServer[], settings: Settings): WatchServer | null {
  if (!servers.length) return null;
  // honor the Audio setting: start on a server that carries the chosen language
  const want = settings.audioLang === "english" ? "dub" : "sub";
  const matching = servers.filter((s) => serverMatchesAudio(s, settings.audioLang));
  const pool = matching.length ? matching : servers;
  if (settings.defaultServer !== "auto") {
    const idx = Number(settings.defaultServer) - 1;
    if (!Number.isNaN(idx) && idx >= 0 && idx < pool.length) return pool[idx];
  }
  return pool[0];
}

/**
 * Next auto-fallback server after a failed one (skips already-failed ids and
 * stays on the user's chosen audio language whenever any matching server is
 * left — only falls out of the language pool when nothing else is available).
 */
export function nextFallbackServer(servers: WatchServer[], failedIds: Set<string>, currentId: string | null, audioLang?: string): WatchServer | null {
  if (!servers.length) return null;
  const startIdx = Math.max(0, servers.findIndex((s) => s.id === currentId));
  const pool = audioLang ? servers.filter((s) => serverMatchesAudio(s, audioLang)) : servers;
  for (let i = 1; i <= pool.length; i++) {
    const cand = pool[(Math.max(0, pool.findIndex((s) => s.id === currentId)) + i) % pool.length];
    if (!failedIds.has(cand.id)) return cand;
  }
  for (let i = 1; i <= servers.length; i++) {
    const cand = servers[(startIdx + i) % servers.length];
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
