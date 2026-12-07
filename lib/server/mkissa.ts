/**
 * MKissa lane (mkissa.to / anime.nexus) — permanent port of the dango
 * MKissa provider (registry v76, mkissa-1.0.3.mjs), anime-only, sub + dub.
 *
 * The API (api.mkissa.net/graphql) signs every request with the public
 * client build protocol (buildId 192, HMAC-keyed AES-256-GCM envelopes) and
 * answers inside an encrypted envelope — the whole stack is ported below in
 * dependency-free Node (pure-JS SHA-256/HMAC/AES-GCM, exactly like the
 * provider ships, so no WebCrypto dependency differences).
 *
 * Source servers resolve through filelotion.fyi (the "Default" HLS CDN) or
 * direct m3u8/mp4 URLs. The `ok` server is an iframe — skipped (ARCANE
 * plays everything in its own player).
 */

import { cacheGet2, cacheSet2, similarity, type ResolvedServer } from "./util";
// plain fetch only — the signed API rejects impersonation headers

const SITE = "https://mkissa.to";
const API = "https://api.mkissa.net";
const BUILD = "192";
const MASK = [
  67, 73, 142, 125, 102, 65, 181, 202, 172, 251, 96, 70, 50, 170, 192, 3, 138, 159, 207, 240, 69,
  43, 203, 15, 129, 181, 152, 164, 37, 191, 8, 168,
];

/* ---------------- pure-JS crypto (ported from the provider) ---------------- */

class K {
  static utf8(v: string): number[] {
    return Array.from(Buffer.from(v, "utf8"));
  }
  static text(bytes: number[]): string {
    return Buffer.from(bytes).toString("utf8");
  }
  static hex(bytes: number[]): string {
    return bytes.map((b) => ("0" + b.toString(16)).slice(-2)).join("");
  }
  static base64(bytes: number[]): string {
    return Buffer.from(bytes).toString("base64");
  }
  static unbase64(value: string): number[] {
    if (!/^[A-Za-z0-9+/]*={0,2}$/.test(value) || value.length % 4) throw new Error("Invalid Base64");
    return Array.from(Buffer.from(value, "base64"));
  }
  static sha256(input: number[]): number[] {
    return Array.from(crypto.createHash("sha256").update(Buffer.from(input)).digest());
  }
  static hmac(key: number[], message: number[]): number[] {
    return Array.from(
      crypto.createHmac("sha256", Buffer.from(key)).update(Buffer.from(message)).digest()
    );
  }
  static multiply(a: number, b: number): number {
    let result = 0;
    for (let i = 0; i < 8; i++) {
      if (b & 1) result ^= a;
      a = ((a << 1) ^ (a & 128 ? 0x11b : 0)) & 255;
      b >>>= 1;
    }
    return result;
  }
  static schedule(key: number[]): { expanded: number[]; sbox: number[] } {
    if (key.length !== 32) throw new Error("AES key must be 32 bytes");
    const sbox: number[] = [];
    for (let value = 0; value < 256; value++) {
      let inverse = 0;
      if (value) {
        inverse = 1;
        let base = value;
        let power = 254;
        while (power) {
          if (power & 1) inverse = K.multiply(inverse, base);
          base = K.multiply(base, base);
          power >>>= 1;
        }
      }
      let s = inverse;
      for (let i = 1; i <= 4; i++) s ^= ((inverse << i) | (inverse >>> (8 - i))) & 255;
      sbox[value] = s ^ 99;
    }
    const expanded = key.slice();
    let rcon = 1;
    while (expanded.length < 240) {
      let t = expanded.slice(-4);
      const count = expanded.length;
      if (count % 32 === 0) {
        t.push(t.shift() as number);
        t = t.map((b) => sbox[b]);
        t[0] ^= rcon;
        rcon = K.multiply(rcon, 2);
      } else if (count % 32 === 16) t = t.map((b) => sbox[b]);
      for (let i = 0; i < 4; i++) expanded.push(expanded[count + i - 32] ^ t[i]);
    }
    return { expanded, sbox };
  }
  static aes(block: number[], schedule: { expanded: number[]; sbox: number[] }): number[] {
    const state = block.slice();
    const { expanded, sbox } = schedule;
    for (let i = 0; i < 16; i++) state[i] ^= expanded[i];
    for (let round = 1; round <= 14; round++) {
      const previous = state.map((b) => sbox[b]);
      for (let row = 0; row < 4; row++)
        for (let column = 0; column < 4; column++)
          state[column * 4 + row] = previous[((column + row) % 4) * 4 + row];
      if (round !== 14)
        for (let column = 0; column < 4; column++) {
          const p = column * 4;
          const a = state.slice(p, p + 4);
          const sum = a[0] ^ a[1] ^ a[2] ^ a[3];
          for (let row = 0; row < 4; row++)
            state[p + row] = a[row] ^ sum ^ K.multiply(a[row] ^ a[(row + 1) % 4], 2);
        }
      for (let i = 0; i < 16; i++) state[i] ^= expanded[round * 16 + i];
    }
    return state;
  }
  static ghash(ciphertext: number[], h: number[]): number[] {
    const y = Array(16).fill(0);
    const blocks = ciphertext.slice();
    while (blocks.length % 16) blocks.push(0);
    const lengthBlock = Array(16).fill(0);
    const bits = ciphertext.length * 8;
    for (let i = 0; i < 8; i++) lengthBlock[15 - i] = Math.floor(bits / Math.pow(256, i)) & 255;
    blocks.push(...lengthBlock);
    for (let offset = 0; offset < blocks.length; offset += 16) {
      const x = y.map((b, i) => b ^ blocks[offset + i]);
      const z = Array(16).fill(0);
      const v = h.slice();
      for (let bit = 0; bit < 128; bit++) {
        if ((x[bit >> 3] >> (7 - (bit & 7))) & 1) for (let i = 0; i < 16; i++) z[i] ^= v[i];
        const low = v[15] & 1;
        for (let i = 15; i >= 0; i--) v[i] = (v[i] >>> 1) | (i ? (v[i - 1] & 1) << 7 : 0);
        if (low) v[0] ^= 225;
      }
      y.splice(0, 16, ...z);
    }
    return y;
  }
  static gcm(key: number[], nonce: number[], input: number[], decrypt: boolean): number[] {
    if (nonce.length !== 12 || (decrypt && input.length < 16)) throw new Error("Invalid GCM envelope");
    const schedule = K.schedule(key);
    const zero = Array(16).fill(0);
    const j0 = nonce.concat([0, 0, 0, 1]);
    const body = decrypt ? input.slice(0, -16) : input.slice();
    const output: number[] = [];
    const counter = j0.slice();
    for (let offset = 0; offset < body.length; offset += 16) {
      for (let i = 15; i >= 12; i--) {
        counter[i] = (counter[i] + 1) & 255;
        if (counter[i]) break;
      }
      const stream = K.aes(counter, schedule);
      for (let i = 0; i < 16 && offset + i < body.length; i++)
        output.push(body[offset + i] ^ stream[i]);
    }
    const hash = K.ghash(decrypt ? body : output, K.aes(zero, schedule));
    const tag = K.aes(j0, schedule).map((b, i) => b ^ hash[i]);
    if (decrypt) {
      let diff = 0;
      for (let i = 0; i < 16; i++) diff |= tag[i] ^ input[input.length - 16 + i];
      if (diff) throw new Error("MKissa response authentication failed");
    }
    return decrypt ? output : output.concat(tag);
  }
}

import crypto from "node:crypto";

/* ---------------- client ---------------- */

interface Session {
  epoch: number;
  key: number[];
}

let sessionCache: Session | null = null;

async function request(path: string, opts: { method?: string; headers?: Record<string, string>; body?: string; timeoutMs?: number } = {}): Promise<{ status: number; body: string }> {
  // plain node fetch with EXACTLY the provider's header set — the signed
  // API rejects requests carrying the impersonation header set
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), opts.timeoutMs ?? 25000);
  try {
    const res = await fetch(path, {
      method: opts.method || "GET",
      headers: { "User-Agent": "Mozilla/5.0", Referer: `${SITE}/`, Origin: SITE, ...(opts.headers || {}) },
      body: opts.body,
      signal: ctrl.signal,
      cache: "no-store",
    });
    const body = await res.text();
    return { status: res.status, body };
  } finally {
    clearTimeout(t);
  }
}

async function bootstrap(): Promise<Session> {
  if (sessionCache) return sessionCache;
  const period = 315360000000;
  const now = Date.now();
  const current = Math.floor(now / period);
  const epochs = now - current * period < 86400000 ? [current - 1, current] : [current, current - 1];
  let failure: unknown;
  for (const epoch of epochs) {
    try {
      const intermediate = K.hmac(MASK, K.utf8("nJ8T1biU:" + BUILD));
      const signature = K.hex(K.hmac(intermediate, K.utf8(`k7:mkissa.to:mkissa:${epoch}:${BUILD}`)));
      const res = await request(`${API}/client-crypto/v1/bootstrap?buildId=${BUILD}&k=k7`, {
        headers: { "x-build-id": BUILD, "x-aa-boot": signature },
      });
      if (res.status !== 200) throw new Error(`bootstrap HTTP ${res.status}`);
      const data = JSON.parse(res.body) as { k?: string; epoch?: number; partB?: string };
      const part = K.unbase64(data.partB || "");
      if (data.k !== "k7" || !Number.isInteger(data.epoch) || part.length !== 32)
        throw new Error("bootstrap format changed");
      const session = { epoch: data.epoch as number, key: part.map((b, i) => b ^ MASK[i]) };
      sessionCache = session;
      return session;
    } catch (e) {
      failure = e;
    }
  }
  throw new Error(`MKissa protocol unavailable: ${(failure as Error)?.message}`);
}

async function graphql<T>(query: string, variables: Record<string, unknown>, secured = false): Promise<T> {
  for (let attempt = 0; attempt < (secured ? 2 : 1); attempt++) {
    const body: Record<string, unknown> = { query, variables: variables || {} };
    const headers: Record<string, string> = { "Content-Type": "application/json" };
    let session: Session | null = null;
    if (secured) {
      session = await bootstrap();
      const qh = K.hex(K.sha256(K.utf8(query)));
      const ts = Math.floor(Date.now() / 300000) * 300000;
      const iv = K.sha256(K.utf8(`${session.epoch}:${BUILD}:${qh}:${ts}:k7`)).slice(0, 12);
      const message = K.utf8(JSON.stringify({ v: 1, ts, epoch: session.epoch, buildId: BUILD, qh, k: "k7" }));
      body.extensions = {
        persistedQuery: { version: 1, sha256Hash: qh },
        k: "k7",
        aaReq: K.base64([1].concat(iv, K.gcm(session.key, iv, message, false))),
      };
      headers["x-build-id"] = BUILD;
    }
    const res = await request(`${API}/api`, { method: "POST", headers, body: JSON.stringify(body) });
    if (res.status !== 200) throw new Error(`mkissa api HTTP ${res.status}`);
    const data = JSON.parse(res.body) as { errors?: unknown[]; data?: { tobeparsed?: string } & Record<string, unknown> };
    if (data.errors?.length) throw new Error("mkissa upstream error");
    if (!data.data) throw new Error("mkissa no data");
    if (typeof data.data.tobeparsed === "string") {
      if (!session) throw new Error("unexpected encrypted response");
      if (data.data.tobeparsed.length > 2 * 1024 * 1024) {
        // huge envelopes (1000+-episode shows) would burn CPU in the pure-JS
        // GCM — bail, the other lanes carry the episode
        throw new Error("mkissa envelope too large");
      }
      const envelope = K.unbase64(data.data.tobeparsed);
      if (envelope.length < 29 || envelope[0] !== 1) throw new Error("unsupported envelope");
      return JSON.parse(K.text(K.gcm(session.key, envelope.slice(1, 13), envelope.slice(13), true))) as T;
    }
    return data.data as T;
  }
  throw new Error("mkissa signing stale");
}

/* ---------------- lane ---------------- */

interface MkShow {
  _id?: string;
  name?: string;
  englishName?: string;
  aniListId?: number | null;
  availableEpisodes?: unknown;
}
interface MkSource {
  sourceName?: string;
  sourceUrl?: string;
}

const SF = "query($search:SearchInput,$limit:Int,$page:Int,$translationType:VaildTranslationTypeEnumType){shows(search:$search,limit:$limit,page:$page,translationType:$translationType){pageInfo{total} edges{_id name englishName aniListId availableEpisodes}}}";

async function searchShow(anilistId: number, titles: string[], mode: "sub" | "dub"): Promise<string | null> {
  const key = `mkissa:show:${anilistId}:${mode}`;
  const cached = cacheGet2<string>(key);
  if (cached) return cached;
  for (const query of titles.slice(0, 2)) {
    try {
      const data = await graphql<{ shows?: { edges?: MkShow[] } }>(SF, {
        search: { query, allowAdult: false, allowUnknown: false },
        limit: 40,
        page: 1,
        translationType: mode,
      });
      const edges = data.shows?.edges || [];
      const countFor = (e: MkShow): number => {
        const a = e.availableEpisodes as unknown;
        if (typeof a === "number") return a;
        if (a && typeof a === "object") return Number((a as Record<string, number>)[mode] || 0);
        return 0;
      };
      const exact = edges.find((e) => Number(e.aniListId) === anilistId && countFor(e) > 0);
      const pick = exact || edges.find((e) => countFor(e) > 0 && Math.max(...titles.map((t) => similarity(t, e.name || e.englishName || ""))) >= 0.75);
      if (pick?._id) {
        cacheSet2(key, pick._id, 24 * 60 * 60e3);
        return pick._id;
      }
    } catch {
      /* next */
    }
  }
  return null;
}

const EQ =
  "query($showId:String!,$translationType:VaildTranslationTypeEnumType!,$episodeString:String!){episode(showId:$showId,translationType:$translationType,episodeString:$episodeString){episodeString sourceUrls show{_id name countryOfOrigin}}}";

const typeOf = (url: string): "m3u8" | "mp4" | "unknown" =>
  /\.m3u8(?:[?#]|$)/i.test(url) ? "m3u8" : /\.mp4(?:[?#]|$)/i.test(url) ? "mp4" : "unknown";

function decodeHexSource(url: string): string {
  if (/^--[a-f0-9]+$/i.test(url) && (url.length - 2) % 2 === 0) {
    return (url.slice(2).match(/../g) || [])
      .map((v) => String.fromCharCode(parseInt(v, 16) ^ 56))
      .join("");
  }
  return url;
}

async function resolveSource(sourceUrl: string, referer: string): Promise<Array<{ url: string; type: "hls" | "mp4" }>> {
  const url = decodeHexSource(String(sourceUrl || ""));
  // Default server: filelotion.fyi JSON links
  if (/^\/apivtwo\/[a-z0-9/]+\?id=/i.test(url)) {
    const endpoint = `https://filelotion.fyi${url.replace("?id=", ".json?id=")}`;
    const res = await request(endpoint, { headers: { Referer: "https://filelotion.fyi/" } });
    const data = JSON.parse(res.body) as { links?: Array<{ link?: string; url?: string; hls?: boolean; resolutionStr?: string }> };
    const out: Array<{ url: string; type: "hls" | "mp4" }> = [];
    for (const link of data.links || []) {
      const media = link.link || link.url;
      if (!media || !/^https?:\/\//i.test(media)) continue;
      const type = link.hls || /\.m3u8/i.test(media) ? "hls" : /\.mp4/i.test(media) ? "mp4" : null;
      if (!type) continue;
      out.push({ url: media, type });
    }
    return out.slice(0, 1);
  }
  if (/^https?:\/\//i.test(url) && typeOf(url) !== "unknown") {
    return [{ url, type: typeOf(url) === "m3u8" ? "hls" : "mp4" }];
  }
  // embed page scrape
  if (/^https?:\/\//i.test(url)) {
    const res = await request(url, { headers: { Referer: referer } });
    const out: Array<{ url: string; type: "hls" | "mp4" }> = [];
    for (const m of res.body.matchAll(/\b(?:file|src|source)\s*[:=]\s*["']([^"']+)["']/g)) {
      const value = m[1].replace(/\\\//g, "/").replace(/&quot;/g, '"').replace(/&amp;/g, "&");
      if (/^https?:\/\//i.test(value) && typeOf(value) !== "unknown") {
        out.push({ url: value, type: typeOf(value) === "m3u8" ? "hls" : "mp4" });
      }
    }
    return out.slice(0, 1);
  }
  return [];
}

async function tryFetchStream(showId: string, ep: number, mode: "sub" | "dub"): Promise<ResolvedServer[]> {
  const data = await graphql<{ episode?: { sourceUrls?: MkSource[] } }>(
    EQ,
    { showId, translationType: mode, episodeString: String(ep) },
    true
  );
  const sources = (data.episode?.sourceUrls || []).filter((s) => s.sourceUrl);
  const servers: ResolvedServer[] = [];
  const referer = `${SITE}/anime/${showId}`;
  for (const source of sources.slice(0, 5)) {
    const name = String(source.sourceName || "Server");
    if (name.toLowerCase() === "ok") continue; // iframe server — not playable in-app
    try {
      const links = await resolveSource(source.sourceUrl as string, referer);
      const first = links[0];
      if (!first) continue;
      servers.push({
        id: `mkissa:${showId}:${ep}:${mode}:${servers.length}`,
        label: `MKissa ${name} ${mode === "dub" ? "Dub" : "Sub"}`,
        group: "MKissa",
        quality: "auto",
        url: first.url,
        type: first.type,
        audio: mode === "dub" ? "dub" : "sub",
        headers: { "User-Agent": "Mozilla/5.0", Referer: name.toLowerCase() === "default" ? "https://filelotion.fyi/" : referer },
      });
    } catch {
      /* next source */
    }
    if (servers.length >= 3) break;
  }
  return servers;
}

export async function mkissaServers(anilistId: number, titles: string[], episode: number): Promise<ResolvedServer[]> {
  const cacheKey = `mkissa:${anilistId}:${episode}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  try {
    const [subId, dubId] = await Promise.all([
      searchShow(anilistId, titles, "sub"),
      searchShow(anilistId, titles, "dub"),
    ]);
    const jobs: Promise<ResolvedServer[]>[] = [];
    if (subId) jobs.push(tryFetchStream(subId, episode, "sub").catch(() => []));
    if (dubId && dubId !== subId) jobs.push(tryFetchStream(dubId, episode, "dub").catch(() => []));
    else if (dubId) jobs.push(tryFetchStream(dubId, episode, "dub").catch(() => []));
    const settled = await Promise.all(jobs);
    const servers = settled.flat();
    if (servers.length) cacheSet2(cacheKey, servers, 3 * 60e3);
    return servers;
  } catch {
    return [];
  }
}
