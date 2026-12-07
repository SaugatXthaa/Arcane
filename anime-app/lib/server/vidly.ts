/**
 * Vidly lane (vidly.pro) — permanent port of the dango Vidly provider
 * (registry v76, vidly-1.0.0.mjs), anime-only.
 *
 *   https://vidly.pro/anime/{anilistId}/{ep}/{sub|dub}  → page embeds a
 *   sealed payload `v1.<data>` per stream; the seal is a custom
 *   FNV/xor-shift stream cipher keyed with TR_SECRET + the payload nonce —
 *   ported byte-for-byte below. The unsealed JSON carries per-quality HLS
 *   sources + subtitles for the requested audio language.
 */

import { cacheGet2, cacheSet2, UA, type ResolvedServer } from "./util";
import { cfFetch } from "./cfhttp";

const SITE = "https://vidly.pro";
const TR_SECRET = "vY7#qL2!mZ9@wK4$";

function unseal(payload: string): { streams?: { url?: string; quality?: string; subtitles?: { url?: string; lang?: string; label?: string }[] }[]; provider?: { label?: string } } {
  const b64 = payload.slice(3).replace(/-/g, "+").replace(/_/g, "/");
  const raw = Buffer.from(b64.padEnd(b64.length + ((4 - (b64.length % 4)) % 4), "="), "base64");
  const data = new Uint8Array(raw.subarray(12));
  const nonce = new Uint8Array(raw.subarray(0, 12));
  const keys: number[] = [];
  for (let i = 0; i < 4; i++) {
    let h = (0x811c9dc5 ^ (0x9e3779b9 * i)) >>> 0;
    for (const ch of TR_SECRET) h = Math.imul(h ^ ch.charCodeAt(0), 0x1000193) >>> 0;
    for (const x of nonce) h = Math.imul(h ^ x, 0x1000193) >>> 0;
    keys.push(h);
  }
  let [s, n, l, a] = keys;
  let r = 0;
  for (let i = 0; i < data.length; i++) {
    if ((3 & i) === 0) {
      l >>>= 0;
      a >>>= 0;
      let t = ((s >>>= 0) + (n >>>= 0)) | 0;
      s = n ^ (n >>> 9);
      n = (l + (l << 3)) | 0;
      l = ((l = (l << 21) | (l >>> 11)) + (t = (t + (a = (a + 1) | 0)) | 0)) | 0;
      r = t >>> 0;
    }
    data[i] ^= (r >>> ((3 & i) * 8)) & 255;
  }
  return JSON.parse(new TextDecoder().decode(data));
}

function sealedStreams(html: string) {
  for (const match of html.matchAll(/v1\.[a-zA-Z0-9_-]+/g)) {
    try {
      const data = unseal(match[0]);
      if (data?.streams?.length) return data;
    } catch {
      /* try next token */
    }
  }
  return null;
}

async function tryFetchStream(anilistId: number, ep: number, mode: "sub" | "dub"): Promise<ResolvedServer[]> {
  const pageUrl = `${SITE}/anime/${anilistId}/${ep}/${mode}`;
  const res = await cfFetch(pageUrl, {
    headers: { "User-Agent": UA, Accept: "text/html,*/*" },
    referer: `${SITE}/`,
    timeoutMs: 20000,
  });
  if (!res || res.status >= 400) return [];
  const data = sealedStreams(res.body);
  if (!data?.streams?.length) return [];
  const servers: ResolvedServer[] = [];
  for (const stream of data.streams.slice(0, 3)) {
    if (!stream.url || !/^https?:\/\//i.test(stream.url)) continue;
    const subtitles = (stream.subtitles || [])
      .filter((s) => s.url && /^https?:\/\//i.test(s.url))
      .map((s) => ({ label: s.label || s.lang || "English", url: s.url as string }));
    servers.push({
      id: `vidly:${anilistId}:${ep}:${mode}:${servers.length}`,
      label: `Vidly ${mode === "dub" ? "Dub" : "Sub"}`,
      group: "Vidly",
      quality: stream.quality || "auto",
      url: stream.url,
      type: stream.url.includes(".m3u8") ? "hls" : "mp4",
      audio: mode === "dub" ? "dub" : "sub",
      headers: { "User-Agent": UA, Referer: `${SITE}/`, Origin: SITE },
      subtitles: subtitles.length ? subtitles : undefined,
    });
  }
  return servers;
}

export async function vidlyServers(anilistId: number, episode: number): Promise<ResolvedServer[]> {
  const cacheKey = `vidly:${anilistId}:${episode}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  try {
    const [sub, dub] = await Promise.all([
      tryFetchStream(anilistId, episode, "sub").catch(() => [] as ResolvedServer[]),
      tryFetchStream(anilistId, episode, "dub").catch(() => [] as ResolvedServer[]),
    ]);
    const servers = [...sub, ...dub];
    if (servers.length) cacheSet2(cacheKey, servers, 3 * 60e3);
    return servers;
  } catch {
    return [];
  }
}
