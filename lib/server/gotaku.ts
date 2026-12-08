/**
 * Gotaku.to — VENDORED DIRECT LANE (port of the addon's measured gotaku.cjs
 * chain, self-contained in ARCANE's own server — no runtime dependency on the
 * remote addon instance).
 *
 * The site's whole delivery tree is encrypted for its own player (measured
 * in-page, reproduced offline by the addon Task-448 worklog):
 *   - API (gotaku.to/api/v1): plain JSON / zlib / SEALED [ver|iv|ct+tag]
 *     responses; key = HKDF-SHA256(static IKM, "", "api-seal|v1")
 *   - client-version gate: every k-carrying endpoint 426s when the ?k= stamp
 *     lags the deployed SPA → the k is DISCOVERED via a bounded ladder
 *     (1..40) against /api/v1/auth/me and cached (self-heals on bumps)
 *   - embed (gotakuplay.nl): page → manifest base+stamp → AES-GCM request
 *     token → manifest config {source, fallbacks, keySeed, token, ...}
 *   - playlists: AES-GCM blobs (key = HKDF(b64url(keySeed), salt=token,
 *     info="pl|v1")); segments: raw TS with the FIRST 8192 bytes XOR'd by
 *     AES-256-CTR (counter = SHA-256(fname)[0:8] || zeros)
 *
 * ARCANE serves the decrypted tree from its OWN origin:
 *   /api/gotaku/hls/<payload>  — master|variant playlists (GCM-decrypted,
 *                                children rewritten onto the same routes)
 *   /api/gotaku/seg/<payload>  — segments, first 8192 bytes de-obfuscated,
 *                                Range supported
 * Payloads are HMAC-signed (encodePayload/decodePayload) so the routes can
 * never be minted into an open relay.
 *
 * Server types carried: hard_sub (JA audio + burned subs), soft_sub (JA +
 * soft subs), dub (EN audio) — mapped onto ARCANE's audio lanes
 * hardsub/sub/dub. intro/outro skip windows ride the meta.
 */

import crypto from "node:crypto";
import { inflateSync } from "node:zlib";
import { UA, similarity, type ResolvedServer } from "./util";
import { fetchWithDoh } from "./doh";

const SITE_BASE = "https://gotaku.to";
const EMBED_HOST = "gotakuplay.nl";
const GOTAKU_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
const TIMEOUT_MS = 12000;

// static seal IKMs (measured 2026-11-23 re-capture — see the addon worklog)
const API_IKM = Buffer.from("f50c25cdc4fb974c90aace7684388e5a64521117877bab8a342dff0f36902907", "hex");
const EMB_IKM = Buffer.from("458e5403c40a73332706df406193dd6b040a2ea97a6bb59b52b294a61006e6ef", "hex");

/* ---------------- primitives ---------------- */
const b64u = (b: string | Buffer) => Buffer.from(b as string, "base64url");
function hkdf(ikm: Buffer, salt: Buffer, info: string, len = 32): Buffer {
  return Buffer.from(crypto.hkdfSync("sha256", ikm, salt, Buffer.from(info, "utf8"), len));
}
function gcmDec(key: Buffer, iv: Buffer, data: Buffer): Buffer {
  const d = crypto.createDecipheriv("aes-256-gcm", key, iv);
  d.setAuthTag(data.subarray(data.length - 16));
  return Buffer.concat([d.update(data.subarray(0, data.length - 16)), d.final()]);
}
function maybeInflate(buf: Buffer): Buffer {
  return buf.length > 1 && buf[0] === 0x78 ? inflateSync(buf) : buf;
}

/* ---------------- client-version (k) discovery ---------------- */
const K_LADDER_MAX = 40;
const K_TTL_MS = 6 * 60 * 60e3;
const kCache = { k: 0, at: 0 };

async function probeK(n: number): Promise<boolean> {
  try {
    const res = await fetch(`${SITE_BASE}/api/v1/auth/me?k=${n}`, {
      headers: { "User-Agent": GOTAKU_UA, Accept: "application/json", Referer: `${SITE_BASE}/` },
      signal: AbortSignal.timeout(6000),
      cache: "no-store",
    });
    return res.status === 200;
  } catch {
    return false;
  }
}

async function discoverK(): Promise<number> {
  // SMART BAND FIRST: the site accepts current AND previous builds (measured:
  // 11 and 10 both 200, 12+ 426) and bumps by small steps — so the likely
  // band (18..7, highest first) answers in ~2 probes. Only a big version
  // jump falls through to the full 40..1 ladder. Highest-accepted wins:
  // only the CURRENT build seals responses under the current IKM.
  const band = [18, 17, 16, 15, 14, 13, 12, 11, 10, 9, 8, 7];
  for (const n of band) {
    if (await probeK(n)) return latchK(n);
  }
  for (let n = K_LADDER_MAX; n >= 19; n--) {
    if (await probeK(n)) return latchK(n);
  }
  for (let n = 6; n >= 1; n--) {
    if (await probeK(n)) return latchK(n);
  }
  return 0;
}

function latchK(n: number): number {
  kCache.k = n;
  kCache.at = Date.now();
  return n;
}

function currentK(): number {
  if (kCache.k && Date.now() - kCache.at < K_TTL_MS) return kCache.k;
  return 0;
}

function withK(path: string, k: number): string {
  return `${path}${path.includes("?") ? "&" : "?"}k=${k}`;
}

/** Sealed/plain JSON client (plain `{`, zlib `\x78`, sealed auto-detect). */
async function apiFetch(path: string): Promise<unknown> {
  let k = currentK();
  if (!k) k = await discoverK();
  if (!k) throw new Error("gotaku k discovery failed");
  const url = `${SITE_BASE}${withK(path, k)}`;
  let res = await fetch(url, { headers: { "User-Agent": GOTAKU_UA, Accept: "application/json" }, signal: AbortSignal.timeout(TIMEOUT_MS), cache: "no-store" });
  if (res.status === 426) {
    const fresh = await discoverK();
    if (fresh && fresh !== k) {
      res = await fetch(`${SITE_BASE}${withK(path, fresh)}`, { headers: { "User-Agent": GOTAKU_UA, Accept: "application/json" }, signal: AbortSignal.timeout(TIMEOUT_MS), cache: "no-store" });
    }
  }
  if (!res.ok) throw new Error(`gotaku api ${res.status} for ${path}`);
  const buf = Buffer.from(await res.arrayBuffer());
  if (buf.length > 4 * 1024 * 1024) throw new Error("gotaku api body too large");
  if (buf[0] === 0x7b) return JSON.parse(buf.toString("utf8"));
  if (buf[0] === 0x78) return JSON.parse(inflateSync(buf).toString("utf8"));
  if (buf.length < 15) throw new Error("gotaku api short sealed body");
  const key = hkdf(API_IKM, Buffer.alloc(0), "api-seal|v1");
  return JSON.parse(maybeInflate(gcmDec(key, buf.subarray(1, 13), buf.subarray(13))).toString("utf8"));
}

/* ---------------- guarded binary fetch ---------------- */
async function guardedBuffer(url: string, headers: Record<string, string> = {}, timeout = TIMEOUT_MS): Promise<{ status: number; buf: Buffer }> {
  try {
    const res = await fetchWithDoh(url, { headers: { "User-Agent": GOTAKU_UA, ...headers }, redirect: "follow", cache: "no-store", signal: AbortSignal.timeout(timeout) }, false);
    if (!res) return { status: 0, buf: Buffer.alloc(0) };
    return { status: res.status, buf: Buffer.from(await res.arrayBuffer()) };
  } catch {
    return { status: 0, buf: Buffer.alloc(0) };
  }
}

/* ---------------- embed session ---------------- */
interface GotakuCfg {
  source: string;
  fallbacks?: string[];
  token: string;
  keySeed: string;
  [k: string]: unknown;
}
interface GotakuSession {
  epId: string;
  type: string;
  embedPageUrl: string;
  cfg: GotakuCfg;
  plKey: Buffer;
}

async function fetchEmbedPageUrl(epId: string, type: string): Promise<string> {
  const data = (await apiFetch(`/api/v1/episodes/${encodeURIComponent(epId)}/embed?type=${encodeURIComponent(type)}`)) as { data?: { url?: string } };
  const url = data?.data?.url;
  if (!url || !url.includes(EMBED_HOST)) throw new Error(`gotaku embed url missing for ${epId}:${type}`);
  return url;
}

async function resolveSession(epId: string, type: string): Promise<GotakuSession> {
  const embedPageUrl = await fetchEmbedPageUrl(epId, type);
  const page = await guardedBuffer(embedPageUrl, { Referer: `${SITE_BASE}/` });
  const html = page.buf.toString("utf8");
  const mbase = /data-manifest-base="([^"]+)"/.exec(html)?.[1];
  const mstamp = /data-manifest-stamp="([^"]+)"/.exec(html)?.[1];
  if (!mbase || !mstamp) throw new Error("gotaku embed page without manifest base/stamp");
  void /\/embed\/(\d+)\/manifest/.exec(mbase)?.[1];

  // request token: AES-GCM(EMB_IKM, rand12, {nonce, stamp}) → b64url(iv|ct|tag)
  const nonce = crypto.randomBytes(16);
  const iv = crypto.randomBytes(12);
  const c = crypto.createCipheriv("aes-256-gcm", EMB_IKM, iv);
  const ct = Buffer.concat([c.update(Buffer.from(JSON.stringify({ nonce: nonce.toString("base64url"), stamp: mstamp }), "utf8")), c.final(), c.getAuthTag()]);
  const token = Buffer.concat([iv, ct]).toString("base64url");

  const mr = await guardedBuffer(`${mbase}/${token}`, { Accept: "text/plain", Referer: `${embedPageUrl}?autoplay=true` });
  if (mr.status !== 200 || !mr.buf.length) throw new Error(`gotaku manifest HTTP ${mr.status}`);
  const mblob = b64u(mr.buf.toString("utf8").trim());
  const cfgRaw = gcmDec(hkdf(EMB_IKM, nonce, "manifest-resp|v1"), mblob.subarray(0, 12), mblob.subarray(12));
  const cfg = JSON.parse(maybeInflate(cfgRaw).toString("utf8")) as GotakuCfg;
  if (!cfg || typeof cfg.source !== "string" || !cfg.keySeed || !cfg.token) throw new Error("gotaku manifest config incomplete");
  const plKey = hkdf(b64u(cfg.keySeed), Buffer.from(cfg.token, "utf8"), "pl|v1");
  return { epId, type, embedPageUrl, cfg, plKey };
}

export async function fetchBlobText(url: string, plKey: Buffer): Promise<string> {
  const r = await guardedBuffer(url, { Referer: "https://gotakuplay.nl/" });
  if (r.status !== 200 || !r.buf.length) throw new Error(`gotaku blob HTTP ${r.status}`);
  const tryDecrypt = (data: Buffer): string | null => {
    if (data.length < 29) return null;
    try {
      return maybeInflate(gcmDec(plKey, data.subarray(0, 12), data.subarray(12))).toString("utf8");
    } catch {
      return null;
    }
  };
  const raw = tryDecrypt(r.buf);
  if (raw) return raw;
  const asText = tryDecrypt(b64u(r.buf.toString("utf8").trim()));
  if (asText) return asText;
  throw new Error("gotaku blob decrypt failed");
}

/* ---------------- segment de-obfuscation ---------------- */
export function segmentCounter(fname: string): Buffer {
  const base = String(fname || "").replace(/\.[a-z0-9]+$/i, "");
  return Buffer.concat([crypto.createHash("sha256").update(base, "utf8").digest().subarray(0, 8), Buffer.alloc(8)]);
}

export function deobfSegmentWithFname(buf: Buffer, keySeedB64: string, fname: string): Buffer {
  const OBF = 8192;
  const key = b64u(keySeedB64);
  const ctr = segmentCounter(fname);
  const d = crypto.createDecipheriv("aes-256-ctr", key, ctr);
  d.setAutoPadding(false);
  const out = Buffer.from(buf);
  const n = Math.min(OBF, out.length);
  d.update(out.subarray(0, n)).copy(out, 0);
  return out;
}

function looksLikeTs(buf: Buffer): boolean {
  let hits = 0;
  let n = 0;
  for (let i = 0; i + 188 <= Math.min(buf.length, 1880); i += 188) {
    n++;
    if (buf[i] === 0x47) hits++;
  }
  return n > 0 && hits >= n - 1;
}

function qualityLabelFromMaster(masterText: string): string {
  let best = 0;
  for (const m of String(masterText || "").matchAll(/RESOLUTION=\d+x(\d+)/g)) {
    const h = parseInt(m[1], 10);
    if (h > best) best = h;
  }
  if (!best) return "Auto";
  if (best >= 2160) return "4K";
  return `${best}p`;
}

/* ---------------- signed payload codec ---------------- */
let secretCache: string | null = null;
function proxySecret(): string {
  if (secretCache) return secretCache;
  const scope = process.env.GOTAKU_PROXY_SECRET || "gotaku-proxy-v1|arcane-app";
  secretCache = crypto.createHash("sha256").update(scope, "utf8").digest("hex");
  return secretCache;
}

export function encodePayload(obj: Record<string, unknown>): string {
  const body = Buffer.from(JSON.stringify(obj), "utf8").toString("base64url");
  const sig = crypto.createHmac("sha256", proxySecret()).update(body).digest("base64url");
  return `${body}.${sig}`;
}

export function decodePayload(str: string): Record<string, unknown> {
  const dot = String(str || "").lastIndexOf(".");
  if (dot <= 0) throw new Error("bad gotaku payload");
  const body = String(str).slice(0, dot);
  const sig = String(str).slice(dot + 1);
  const expect = crypto.createHmac("sha256", proxySecret()).update(body).digest("base64url");
  const a = Buffer.from(sig);
  const b = Buffer.from(expect);
  if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) throw new Error("gotaku payload signature mismatch");
  return JSON.parse(Buffer.from(body, "base64url").toString("utf8")) as Record<string, unknown>;
}

/* ---------------- caches ---------------- */
const PAGE_TTL = 30 * 60e3;
const SESSION_TTL = 90e3;
const searchCache = new Map<string, { value: GotakuTitle[]; at: number }>();
const epListCache = new Map<string, { value: GotakuEpisode[]; at: number }>();
const sessionCache = new Map<string, { value: GotakuSession; at: number }>();
const inflightSession = new Map<string, Promise<GotakuSession>>();

function cget<T>(map: Map<string, { value: T; at: number }>, key: string, ttl: number): T | null {
  const hit = map.get(key);
  if (!hit) return null;
  if (Date.now() - hit.at > ttl) {
    map.delete(key);
    return null;
  }
  return hit.value;
}
function cset<T>(map: Map<string, { value: T; at: number }>, key: string, value: T): void {
  if (map.size > 256) map.clear();
  map.set(key, { value, at: Date.now() });
}

export async function getSession(epId: string, type: string, force = false): Promise<GotakuSession> {
  const ck = `${epId}:${type}`;
  if (!force) {
    const hit = cget(sessionCache, ck, SESSION_TTL);
    if (hit) return hit;
  }
  const inflight = inflightSession.get(ck);
  if (inflight) return inflight;
  const p = (async () => {
    try {
      const s = await resolveSession(epId, type);
      cset(sessionCache, ck, s);
      return s;
    } finally {
      inflightSession.delete(ck);
    }
  })();
  inflightSession.set(ck, p);
  return p;
}

/* ---------------- catalog ---------------- */
interface GotakuTitle {
  id: string;
  name: string;
  full_name?: string;
  year?: number | string;
  backdrop_url?: string;
  poster_url?: string;
  seasons?: { id?: string; name?: string }[];
}
interface GotakuEpisode {
  id: string;
  number: number | string;
  name?: string;
  label?: string;
  thumbnail_url?: string;
}

function normTitle(v: string): string {
  if (!v) return "";
  return String(v)
    .toLowerCase()
    .replace(/\b(the|a|an)\b/g, "")
    .replace(/[^\w\s]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

async function searchTitles(query: string, limit = 24): Promise<GotakuTitle[]> {
  const q = String(query || "").trim();
  if (!q) return [];
  const ck = `q:${q.toLowerCase()}:${limit}`;
  const hit = cget(searchCache, ck, PAGE_TTL);
  if (hit) return hit;
  const data = (await apiFetch(`/api/v1/titles?q=${encodeURIComponent(q)}&limit=${limit}`)) as { data?: GotakuTitle[] };
  const titles = Array.isArray(data?.data) ? data.data : [];
  if (titles.length) cset(searchCache, ck, titles);
  return titles;
}

async function episodeList(titleId: string): Promise<GotakuEpisode[]> {
  const ck = `e:${titleId}`;
  const hit = cget(epListCache, ck, PAGE_TTL);
  if (hit) return hit;
  const data = (await apiFetch(`/api/v1/titles/${encodeURIComponent(titleId)}/episodes`)) as { data?: GotakuEpisode[] };
  const eps = Array.isArray(data?.data) ? data.data : [];
  if (eps.length) cset(epListCache, ck, eps);
  return eps;
}

interface GotakuEpDetail {
  hard_sub?: boolean;
  soft_sub?: boolean;
  dub?: boolean;
  skip?: { intro?: { start: number; end: number }; outro?: { start: number; end: number } };
}

async function episodeDetail(epId: string): Promise<GotakuEpDetail | null> {
  const data = (await apiFetch(`/api/v1/episodes/${encodeURIComponent(epId)}`)) as { data?: GotakuEpDetail };
  return data?.data || null;
}

function queryLadder(title: string): string[] {
  const full = String(title || "").trim();
  const out: string[] = [];
  const push = (q: string) => {
    const t = String(q || "").trim();
    if (t && !out.includes(t)) out.push(t);
  };
  push(full);
  push(full.split(":")[0]);
  push(full.replace(/\s*[(\[][^)\]]*[)\]]/g, ""));
  const words = full.split(/\s+/).filter(Boolean);
  if (words.length > 3) push(words.slice(0, 3).join(" "));
  if (words.length > 2) push(words.slice(0, 2).join(" "));
  return out;
}

/** Find the gotaku catalog entry for an AniList title + absolute episode. */
async function resolveCatalog(query: string, wanted: number): Promise<{ titleId: string; episodeId: string; gotakuName: string; skip: GotakuEpDetail["skip"] } | null> {
  if (!query.trim()) return null;
  let anchor: GotakuTitle | null = null;
  for (const q of queryLadder(query)) {
    const hits = await searchTitles(q, 24).catch(() => [] as GotakuTitle[]);
    if (!hits.length) continue;
    const scored = hits
      .map((t) => ({ t, score: similarity(t.name, query) }))
      .filter((x) => x.score >= 0.55)
      .sort((a, b) => b.score - a.score);
    if (!scored.length) continue;
    anchor = scored[0].t;
    break;
  }
  if (!anchor) return null;
  const eps = await episodeList(anchor.id).catch(() => [] as GotakuEpisode[]);
  if (!eps.length) return null;
  const ep = eps.find((x) => parseInt(String(x.number), 10) === wanted) || (wanted === 1 ? eps[0] : null);
  if (!ep) return null;
  const flags = await episodeDetail(ep.id).catch(() => null);
  return {
    titleId: anchor.id,
    episodeId: ep.id,
    gotakuName: anchor.full_name || anchor.name,
    skip: flags?.skip ?? undefined,
  };
}

/* ---------------- tree validation (honest zero beats a dead card) -------- */
async function validateTree(session: GotakuSession): Promise<{ ok: boolean; reason?: string; quality?: string }> {
  try {
    const master = await fetchBlobText(session.cfg.source, session.plKey);
    if (!master.includes("#EXTM3U")) return { ok: false, reason: "master not-hls" };
    const variantLine = master.split("\n").map((l) => l.trim()).find((l) => l && !l.startsWith("#"));
    if (!variantLine) return { ok: false, reason: "master has no variants" };
    const variant = await fetchBlobText(variantLine, session.plKey);
    if (!variant.includes("#EXTM3U")) return { ok: false, reason: "variant not-hls" };
    const segLine = variant.split("\n").map((l) => l.trim()).find((l) => l && !l.startsWith("#"));
    if (!segLine) return { ok: false, reason: "variant has no segments" };
    const seg = await guardedBuffer(segLine, { Referer: "https://gotakuplay.nl/" }, 20000);
    if (seg.status !== 200 || !seg.buf.length) return { ok: false, reason: `segment ${seg.status}` };
    const fname = (segLine.split("/").pop() || "").replace(/\.[a-z0-9]+$/i, "");
    const deobf = deobfSegmentWithFname(seg.buf, session.cfg.keySeed, fname);
    if (!looksLikeTs(deobf)) return { ok: false, reason: "segment de-obf failed" };
    return { ok: true, quality: qualityLabelFromMaster(master) };
  } catch (e) {
    return { ok: false, reason: String((e as Error)?.message || e).slice(0, 80) };
  }
}

/* ---------------- public lane: gotakuServers ---------------- */
type GotakuType = "hard_sub" | "soft_sub" | "dub";
const AUDIO_BY_TYPE: Record<GotakuType, "hardsub" | "sub" | "dub"> = { hard_sub: "hardsub", soft_sub: "sub", dub: "dub" };
const TYPE_LABEL: Record<GotakuType, string> = { hard_sub: "Gotaku Hardsub", soft_sub: "Gotaku Sub", dub: "Gotaku Dub" };

/** Resolve every available gotaku server type for one AniList episode. */
export async function gotakuServers(titles: string[], episode: number, seasonHint?: number | null): Promise<ResolvedServer[]> {
  const wanted = Math.max(1, episode || 1);
  let cat: Awaited<ReturnType<typeof resolveCatalog>> = null;
  // AniList sequels carry their season in the title ("… Season 2"); walk the
  // ladder over each candidate title, season-hint strict first when present.
  const ordered = seasonHint && seasonHint >= 2 ? titles.map((t) => `${t} Season ${seasonHint}`).concat(titles) : titles;
  for (const q of ordered) {
    cat = await resolveCatalog(q, wanted).catch(() => null);
    if (cat) break;
  }
  if (!cat) return [];

  const flags = await episodeDetail(cat.episodeId).catch(() => null);
  const types: GotakuType[] = [];
  if (flags?.hard_sub) types.push("hard_sub");
  if (flags?.soft_sub) types.push("soft_sub");
  if (flags?.dub) types.push("dub");
  if (!types.length) return [];

  const out: ResolvedServer[] = [];
  for (const type of types) {
    try {
      const session = await getSession(cat.episodeId, type);
      const v = await validateTree(session);
      if (!v.ok) continue; // per "only add if it works"
      const payload = encodePayload({ e: cat.episodeId, t: type, k: "master" });
      out.push({
        id: `gotaku-${type}`,
        label: `${TYPE_LABEL[type]} • ${v.quality || "Auto"}`,
        group: "Gotaku",
        quality: v.quality || "auto",
        url: `/api/gotaku/hls/${payload}`,
        type: "hls",
        audio: AUDIO_BY_TYPE[type],
        subtitles: type === "dub" ? undefined : [{ label: "English", url: "burned" }],
        intro: flags?.skip?.intro ?? undefined,
        outro: flags?.skip?.outro ?? undefined,
        meta: { gotaku: "1" },
      });
    } catch {
      /* next type */
    }
  }
  return out;
}

/** Fetch + de-obfuscate one segment (the /api/gotaku/seg route body). */
export async function fetchDeobfuscatedSegment(url: string, session: GotakuSession): Promise<Buffer | null> {
  const r = await guardedBuffer(url, { Referer: "https://gotakuplay.nl/" }, 20000);
  if (r.status !== 200 || !r.buf.length) return null;
  const fname = (url.split("/").pop() || "").replace(/\.[a-z0-9]+$/i, "");
  return deobfSegmentWithFname(r.buf, session.cfg.keySeed, fname);
}

/** Host allowlist for the serving routes (defense in depth). */
export function sessionAllowlist(session: GotakuSession): Set<string> {
  const hosts = new Set<string>();
  try {
    hosts.add(new URL(session.cfg.source).hostname);
  } catch {
    /* ignore */
  }
  for (const f of session.cfg.fallbacks || []) {
    try {
      hosts.add(new URL(f).hostname);
    } catch {
      /* ignore */
    }
  }
  return hosts;
}

void UA;
void normTitle;
