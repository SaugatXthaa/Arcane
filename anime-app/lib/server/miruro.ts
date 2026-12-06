/**
 * Miruro lane (miruro.cx / miruro.to) — API v1 with XOR-obfuscated catalog
 * responses ("miruro/catalog" key) behind gzip/brotli/deflate encodings.
 */
import zlib from "node:zlib";
import { cacheGet2, cacheSet2, UA, type ResolvedServer } from "./util";
import { cfFetchRaw } from "./cfhttp";

const BASES = ["https://www.miruro.cx", "https://miruro.cx", "https://miruro.to"];
const XOR_KEY = Buffer.from("miruro/catalog", "utf8");

const challenge = (s: string): boolean => {
  if (!s) return false;
  const t = s.slice(0, 4096);
  return t.includes("Just a moment") || t.includes("cf-chl") || t.includes("challenges.cloudflare.com");
};

function xorDecode(buf: Buffer, key: Buffer): Buffer {
  const out = Buffer.allocUnsafe(buf.length);
  for (let i = 0; i < buf.length; i++) out[i] = buf[i] ^ key[i % key.length];
  return out;
}

const MAX_DECOMPRESSED = 24 * 1024 * 1024; // 24MB — the catalog JSON for a
// 1100-episode show would otherwise decompress to hundreds of MB and OOM the
// container (the exact crash the forensics caught on lane `mirD`)

function decodeBody(buf: Buffer, encoding: string): string {
  if (!buf || buf.length === 0) return "";
  if (buf.length > 6 * 1024 * 1024) return ""; // refuse huge bodies outright
  const enc = (encoding || "").toLowerCase();
  let data = buf;
  try {
    if (enc === "gzip" || (data[0] === 31 && data[1] === 139)) data = zlib.gunzipSync(data, { maxOutputLength: MAX_DECOMPRESSED });
    else if (enc === "br") data = zlib.brotliDecompressSync(data, { maxOutputLength: MAX_DECOMPRESSED });
    else if (enc === "deflate" || (data[0] === 120 && [156, 1, 218].includes(data[1]))) data = zlib.inflateSync(data, { maxOutputLength: MAX_DECOMPRESSED });
  } catch {
    data = buf;
  }
  if (data[0] === 123 || data[0] === 91) return data.toString("utf8"); // plain JSON
  try {
    return zlib
      .gunzipSync(xorDecode(data, XOR_KEY), { maxOutputLength: MAX_DECOMPRESSED })
      .toString("utf8");
  } catch {
    return data.toString("latin1");
  }
}

async function miruroJson<T>(path: string, timeoutMs = 15000): Promise<T | null> {
  for (const base of BASES) {
    try {
      const res = await cfFetchRaw(`${base}${path}`, {
        headers: {
          "User-Agent": UA,
          Accept: "application/json, text/plain, */*",
          "Accept-Language": "en-US,en;q=0.9",
          Origin: base,
          Referer: `${base}/`,
          "sec-fetch-site": "same-origin",
        },
        timeoutMs,
      });
      if (!res || res.status >= 400) continue;
      const text = decodeBody(res.buffer, res.buffer[0] === 31 ? "gzip" : "");
      if (!text || text.includes("Just a moment") || text.includes("cf-chl")) continue;
      return JSON.parse(text) as T;
    } catch {
      continue;
    }
  }
  return null;
}

interface MiruroSearchItem {
  id?: number | string;
  anilistId?: number | string;
  title?: { english?: string; romaji?: string };
}

interface MiruroTrack {
  track?: string;
  providers?: {
    provider?: string;
    subtitles?: { label?: string; language?: string; file?: string; format?: string }[];
    servers?: {
      server?: string;
      headers?: Record<string, string>;
      streams?: { url?: string; format?: string; quality?: string }[];
    }[];
  }[];
}

export async function miruroServers(anilistId: number, titles: string[], episode: number, dub: boolean): Promise<ResolvedServer[]> {
  const cacheKey = `miruro:${anilistId}:${episode}:${dub ? "d" : "s"}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  const servers: ResolvedServer[] = [];
  try {
    const search = await miruroJson<MiruroSearchItem[] | { results?: MiruroSearchItem[]; data?: MiruroSearchItem[] }>(
      `/api/v1/anime?q=${encodeURIComponent(titles[0] || "")}&limit=15&is_adult=false`
    );
    const items = Array.isArray(search) ? search : search?.results || search?.data || [];
    const hit =
      items.find((m) => String(m.anilistId) === String(anilistId)) ||
      items.find((m) =>
        titles.some(
          (t) =>
            (m.title?.english || "").toLowerCase() === t.toLowerCase() || (m.title?.romaji || "").toLowerCase() === t.toLowerCase()
        )
      ) ||
      null;
    const miruroId = hit?.id != null ? String(hit.id) : null;
    if (!miruroId) return servers;
    const play = await miruroJson<{ tracks?: MiruroTrack[] } | MiruroTrack>(`/api/v1/anime/${encodeURIComponent(miruroId)}/episodes/${episode}/play`);
    const playObj = play as { tracks?: MiruroTrack[] };
    const tracks = (playObj?.tracks || []) as MiruroTrack[];
    if (!tracks.length) return servers;
    for (const track of tracks) {
      const trackName = String(track.track || "").toLowerCase();
      if (dub !== (trackName === "dub")) continue;
      for (const provider of track.providers || []) {
        const subtitles = (provider.subtitles || [])
          .filter((s) => s?.file && (s.format === "vtt" || s.format === "srt"))
          .map((s) => ({
            label: s.label || s.language || "Subtitle",
            url: String(s.file).replace(/^(https?:\/\/)\/+/i, "$1"),
          }));
        for (const server of provider.servers || []) {
          for (const stream of server.streams || []) {
            if (!stream?.url) continue;
            const format = String(stream.format || "").toLowerCase();
            if (format !== "hls" && format !== "mp4") continue;
            const url = stream.url.replace(/^(https?:\/\/)\/+/i, "$1");
            const name = provider.provider || server.server || "Miruro";
            servers.push({
              id: `miruro:${provider.provider || ""}:${server.server || ""}:${trackName}:${servers.length}`,
              label: `${name} ${stream.quality || ""}`.trim() + (trackName === "dub" ? " Dub" : ""),
              group: "Miruro",
              quality: stream.quality || "auto",
              url,
              type: format === "hls" ? "hls" : "mp4",
              headers: server.headers && Object.keys(server.headers).length ? server.headers : undefined,
              subtitles: subtitles.length ? subtitles : undefined,
            });
          }
        }
      }
    }
    if (servers.length) cacheSet2(cacheKey, servers, 180e3);
    return servers;
  } catch {
    return servers;
  }
}
