/**
 * Subtitle provider (server-side).
 *
 * Many resolvers hand us HLS masters that already carry SUBTITLES renditions
 * (#EXT-X-MEDIA TYPE=SUBTITLES) — hls.js plays those natively. This module
 * adds what the player cannot do alone:
 *
 *   · parseSubTracks()   — list the subtitle renditions of a master playlist
 *   · mergeVtt()         — download a subtitle rendition (its media playlist
 *                          + every VTT segment) and re-base the cue timings
 *                          into ONE continuous VTT for the whole episode
 *   · translateVtt()     — translate that VTT into any target language
 *                          (per-cue machine translation, concurrency-limited,
 *                          cached in memory) so EVERY anime works in the
 *                          user's language even when the source only ships
 *                          one.
 *
 * All net work uses the shared DoH/WAF-aware fetch helpers.
 */

import { fetchWithDoh } from "./doh";
import { cfFetchBinary } from "./cfhttp";
import { UA } from "./util";

async function getText(url: string, headers: Record<string, string>, doh: boolean, timeoutMs = 20000): Promise<string | null> {
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const res = await fetchWithDoh(url, { headers: { "User-Agent": UA, ...headers }, cache: "no-store", redirect: "follow", signal: ctrl.signal }, doh);
    if (res && res.ok) return await res.text();
  } catch {
    /* fall through */
  } finally {
    clearTimeout(t);
  }
  const alt = await cfFetchBinary(url, { headers: { "User-Agent": UA, ...headers }, timeoutMs });
  if (alt) return new TextDecoder().decode(alt.buffer);
  return null;
}

export interface SubTrack {
  name: string;
  language: string;
  /** the rendition's media playlist URL (absolute) */
  uri: string;
}

/** Unwrap an /api/proxy?u=…&h=… wrapped URL into the upstream target and its
 *  exact headers — subtitle renditions must be fetched from the origin CDN
 *  with the resolver's headers, not through our own proxy twice. */
export function unwrapProxyUrl(raw: string): { url: string; headers: Record<string, string> } {
  let url = raw;
  const headers: Record<string, string> = {};
  try {
    if (url.includes("/api/proxy?")) {
      const q = new URL(url).searchParams;
      const up = q.get("u");
      if (up) {
        const norm = up.replace(/-/g, "+").replace(/_/g, "/");
        const pad = norm.length % 4 ? norm + "=".repeat(4 - (norm.length % 4)) : norm;
        url = Buffer.from(pad, "base64").toString("utf8") || url;
        const hp = q.get("h");
        if (hp) {
          try {
            const hn = hp.replace(/-/g, "+").replace(/_/g, "/");
            const hpad = hn.length % 4 ? hn + "=".repeat(4 - (hn.length % 4)) : hn;
            const parsed = JSON.parse(Buffer.from(hpad, "base64").toString("utf8")) as Record<string, string>;
            Object.assign(headers, parsed);
          } catch {
            /* headers are best-effort */
          }
        }
      }
    }
  } catch {
    /* return the original */
  }
  return { url, headers };
}

/** #EXT-X-MEDIA TYPE=SUBTITLES entries of an HLS master, absolutized. */
export function parseSubTracks(masterText: string, baseUrl: string): SubTrack[] {
  const out: SubTrack[] = [];
  for (const raw of masterText.split(/\r?\n/)) {
    const line = raw.trim();
    if (!line.startsWith("#EXT-X-MEDIA")) continue;
    if (!/TYPE=SUBTITLES/i.test(line)) continue;
    const uriM = line.match(/URI="([^"]+)"/);
    if (!uriM) continue;
    const nameM = line.match(/NAME="([^"]*)"/);
    const langM = line.match(/LANGUAGE="?([^",]+)"?/i);
    out.push({
      name: nameM?.[1] || langM?.[1] || "Subtitles",
      language: (langM?.[1] || "").toLowerCase(),
      uri: new URL(uriM[1], baseUrl).toString(),
    });
  }
  return out;
}

/* ---------------- VTT merge (timings re-based to episode time) ---------------- */

interface VttCue {
  start: number;
  end: number;
  text: string;
}

function hmsToSec(ts: string): number {
  const m = ts.trim().match(/(?:(\d+):)?(\d+):(\d+)[.,](\d+)/);
  if (!m) return NaN;
  const [, h, mm, ss, ms] = m;
  return (Number(h || 0) * 3600) + Number(mm) * 60 + Number(ss) + Number(`${ms}`.padEnd(3, "0").slice(0, 3)) / 1000;
}

function secToHms(s: number): string {
  const ms = Math.max(0, Math.round(s * 1000));
  const h = Math.floor(ms / 3600000);
  const m = Math.floor((ms % 3600000) / 60000);
  const sec = Math.floor((ms % 60000) / 1000);
  const milli = ms % 1000;
  return `${String(h).padStart(2, "0")}:${String(m).padStart(2, "0")}:${String(sec).padStart(2, "0")}.${String(milli).padStart(3, "0")}`;
}

function parseVtt(text: string): VttCue[] {
  const cues: VttCue[] = [];
  const blocks = text.replace(/^WEBVTT[^\n]*\n/, "").split(/\r?\n\r?\n/);
  for (const block of blocks) {
    const lines = block.split(/\r?\n/).filter((l) => l.trim());
    let ti = lines.findIndex((l) => l.includes("-->"));
    if (ti < 0) continue;
    const [a, b] = lines[ti].split("-->");
    const start = hmsToSec(a);
    const end = hmsToSec(b);
    if (!Number.isFinite(start) || !Number.isFinite(end)) continue;
    const textLines = lines.slice(ti + 1).join("\n");
    if (textLines) cues.push({ start, end, text: textLines });
  }
  return cues;
}

/** Download a subtitle rendition playlist + all its segments and merge into
 *  one VTT whose cue timings run 0..episode-end. */
export async function mergeVtt(playlistUrl: string, headers: Record<string, string>, doh: boolean): Promise<string> {
  const text = await getText(playlistUrl, headers, doh);
  if (!text) throw new Error("subtitle playlist fetch failed");
  const base = playlistUrl;
  const segs: { url: string; dur: number }[] = [];
  let initUrl: string | null = null;
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim();
    if (!line) continue;
    if (line.startsWith("#EXT-X-MAP")) {
      const m = line.match(/URI="([^"]+)"/);
      if (m) initUrl = new URL(m[1], base).toString();
      continue;
    }
    if (line.startsWith("#")) {
      const d = line.match(/#EXTINF:([\d.]+)/);
      if (d && segs.length) segs[segs.length - 1].dur = Number(d[1]);
      continue;
    }
    segs.push({ url: new URL(line, base).toString(), dur: 0 });
  }
  if (!segs.length) {
    // the "playlist" is already a VTT document
    if (/WEBVTT/.test(text)) return text.replace(/^WEBVTT[^\n]*\n/, "WEBVTT\n");
    throw new Error("no subtitle segments");
  }

  const all: VttCue[] = [];
  let offset = 0;
  const BATCH = 6;
  for (let i = 0; i < segs.length; i += BATCH) {
    const slice = segs.slice(i, i + BATCH);
    const texts = await Promise.all(slice.map((s) => getText(s.url, headers, doh)));
    for (let k = 0; k < slice.length; k++) {
      const body = texts[k];
      if (body && /-->/.test(body)) {
        for (const cue of parseVtt(body)) all.push({ start: cue.start + offset, end: cue.end + offset, text: cue.text });
      }
      offset += slice[k].dur || 4;
    }
  }
  if (!all.length) throw new Error("no subtitle cues found");

  // last init segment (fMP4 subtitle renditions need nothing extra for VTT)
  void initUrl;

  all.sort((a, b) => a.start - b.start);
  let out = "WEBVTT\n\n";
  all.forEach((c, i) => {
    out += `${i + 1}\n${secToHms(c.start)} --> ${secToHms(Math.max(c.end, c.start + 0.4))}\n${c.text}\n\n`;
  });
  return out;
}

/* ---------------- external subtitle provider (vidy.st / ani.zip) ---------------- */

/** AniList id → IMDb id via ani.zip's multi-source mapping (the subtitle
 *  provider is keyed on IMDb ids; the APP catalog itself stays AniList+MAL). */
export async function imdbIdForAnilist(anilistId: number): Promise<string | null> {
  try {
    const res = await fetch(`https://api.ani.zip/mappings?anilist_id=${anilistId}`, { cache: "no-store" });
    if (!res.ok) return null;
    const j = (await res.json()) as { mappings?: { imdb_id?: string | null } };
    return j?.mappings?.imdb_id || null;
  } catch {
    return null;
  }
}

export interface ProviderSubtitle {
  id: string;
  language: string;
  display: string;
  release: string;
  format: string;
  downloads: number;
  hearingImpaired: boolean;
}

export async function searchProviderSubs(imdbId: string, ep: number): Promise<ProviderSubtitle[]> {
  const tries: string[] = [
    `https://subtitles.vidy.st/search?id=${encodeURIComponent(imdbId)}&season=1&episode=${ep}`,
    `https://subtitles.vidy.st/search?id=${encodeURIComponent(imdbId)}&episode=${ep}`,
    `https://subtitles.vidy.st/search?id=${encodeURIComponent(imdbId)}`,
  ];
  for (const u of tries) {
    try {
      const res = await fetch(u, { cache: "no-store", headers: { "User-Agent": UA, Accept: "application/json" } });
      if (!res.ok) continue;
      const j = (await res.json()) as unknown;
      if (!Array.isArray(j)) continue;
      const out: ProviderSubtitle[] = [];
      for (const s of j as Array<Record<string, unknown>>) {
        const id = typeof s.id === "string" ? s.id : "";
        const url = typeof s.url === "string" ? s.url : "";
        if (!id || !url) continue;
        out.push({
          id,
          language: String(s.language || ""),
          display: String(s.display || s.language || "").toUpperCase(),
          release: String(s.release || s.fileName || ""),
          format: String(s.format || "srt").toLowerCase(),
          downloads: Number(s.downloadCount || 0),
          hearingImpaired: !!s.isHearingImpaired,
        });
      }
      if (out.length) return out;
    } catch {
      /* next try */
    }
  }
  return [];
}

/** Download one provider subtitle file (SRT/ASS/VTT) and normalize it to VTT. */
export async function fetchSubtitleAsVtt(vidyId: string): Promise<string> {
  const res = await fetch(`https://subtitles.vidy.st/download?id=${encodeURIComponent(vidyId)}`, {
    cache: "no-store",
    headers: { "User-Agent": UA, Accept: "*/*" },
  });
  if (!res.ok) throw new Error(`subtitle download failed (${res.status})`);
  const body = await res.text();
  if (body.startsWith("WEBVTT")) return body;
  if (/^\s*\[Script Info\]/im.test(body)) {
    const vtt = assToVtt(body);
    if (vtt) return vtt;
    throw new Error("unsupported ASS subtitle");
  }
  // SRT → VTT: comma milliseconds to dots + WEBVTT header
  if (/-->/.test(body)) {
    return "WEBVTT\n\n" + body.replace(/(\d{2}:\d{2}:\d{2}),(\d{3})/g, "$1.$2").replace(/^\uFEFF/, "").trim();
  }
  throw new Error("unrecognized subtitle format");
}

/** Minimal ASS → VTT (ported from the dango extension's converter: strips
 *  override tags, keeps start/end/text). */
export function assToVtt(body: string): string | null {
  if (!/^\s*\[Script Info\]/im.test(body)) return null;
  const assTime = (v: string): string | null => {
    const m = v.trim().match(/^(-?\d+):(\d{2}):(\d{2})[.:](\d{2,3})$/);
    if (!m) return null;
    const h = String(Math.max(0, parseInt(m[1], 10))).padStart(2, "0");
    const ms = m[4].length === 2 ? `${m[4]}0` : m[4];
    return `${h}:${m[2]}:${m[3]}.${ms}`;
  };
  const lines = body.replace(/\r\n/g, "\n").split("\n");
  let inEvents = false;
  let format: string[] | null = null;
  const cues: string[] = [];
  for (const raw of lines) {
    const line = raw.trim();
    if (/^\[Events\]/i.test(line)) {
      inEvents = true;
      continue;
    }
    if (/^\[/.test(line)) {
      inEvents = false;
      continue;
    }
    if (!inEvents) continue;
    if (/^Format\s*:/i.test(line)) {
      format = line
        .replace(/^Format\s*:/i, "")
        .split(",")
        .map((s) => s.trim().toLowerCase());
      continue;
    }
    if (!/^Dialogue\s*:/i.test(line) || !format) continue;
    const payload = line.replace(/^Dialogue\s*:/i, "");
    const parts: string[] = [];
    let rest = payload;
    for (let i = 0; i < format.length - 1; i++) {
      const idx = rest.indexOf(",");
      if (idx < 0) break;
      parts.push(rest.slice(0, idx));
      rest = rest.slice(idx + 1);
    }
    parts.push(rest);
    const start = assTime(parts[format.indexOf("start")] ?? "");
    const end = assTime(parts[format.indexOf("end")] ?? "");
    if (!start || !end || format.indexOf("text") < 0) continue;
    const text = (parts[format.indexOf("text")] ?? "")
      .replace(/\{[^}]*\}/g, "")
      .replace(/\\N/gi, "\n")
      .replace(/\\n/g, "\n")
      .replace(/\\h/gi, " ")
      .split("\n")
      .map((s) => s.trim())
      .filter(Boolean)
      .join("\n");
    if (!text) continue;
    cues.push(`${start} --> ${end}\n${text}`);
    if (cues.length > 5000) break;
  }
  if (!cues.length) return null;
  return `WEBVTT\n\n${cues.join("\n\n")}\n`;
}

const TRANS_CONCURRENCY = 8;
const transCache = new Map<string, string>();

async function translateOne(text: string, target: string, signal?: AbortSignal): Promise<string> {
  const url =
    `https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=${encodeURIComponent(target)}&dt=t&q=` +
    encodeURIComponent(text.slice(0, 1200));
  const res = await fetch(url, { signal, headers: { "User-Agent": UA, Accept: "application/json" }, cache: "no-store" });
  if (!res.ok) throw new Error(`translate ${res.status}`);
  const j = (await res.json()) as unknown;
  if (!Array.isArray(j) || !Array.isArray(j[0])) return text;
  const parts: string[] = [];
  for (const seg of j[0] as unknown[]) {
    if (Array.isArray(seg) && typeof seg[0] === "string") parts.push(seg[0]);
  }
  const joined = parts.join("");
  return joined.trim() || text;
}

/** Translate a full VTT document, cue-by-cue with limited concurrency. */
export async function translateVtt(vtt: string, target: string): Promise<string> {
  const key = `${target}:${vtt.length}:${vtt.slice(0, 120)}`;
  const hit = transCache.get(key);
  if (hit) return hit;
  const cues = parseVtt(vtt.replace(/^WEBVTT\n\n?/, "WEBVTT\n"));
  if (!cues.length) return vtt;

  const results: string[] = new Array(cues.length).fill("");
  let cursor = 0;
  const worker = async () => {
    for (;;) {
      const i = cursor++;
      if (i >= cues.length) return;
      try {
        results[i] = await translateOne(cues[i].text, target);
      } catch {
        results[i] = cues[i].text; // keep the original on failure
      }
    }
  };
  await Promise.all(Array.from({ length: Math.min(TRANS_CONCURRENCY, cues.length) }, worker));

  let out = "WEBVTT\n\n";
  cues.forEach((c, i) => {
    out += `${i + 1}\n${secToHms(c.start)} --> ${secToHms(Math.max(c.end, c.start + 0.4))}\n${results[i] || c.text}\n\n`;
  });
  // cap the cache (~60 entries) — full-episode VTTs are a few hundred KB
  if (transCache.size > 60) {
    const first = transCache.keys().next().value;
    if (first) transCache.delete(first);
  }
  transCache.set(key, out);
  return out;
}
