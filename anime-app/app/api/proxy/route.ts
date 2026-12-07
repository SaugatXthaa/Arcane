/**
 * Streaming relay for ARCANE's own player.
 *
 * GET /api/proxy?u=<base64url target>&t=hls|mp4&h=<base64url headers json>
 *                [&usq=<uniquestream content id>]
 * GET /api/proxy?keyid=<id>  — serves an unwrapped AES-128 HLS key
 *
 * - HLS playlists are fetched, their child URIs (segments, variants, keys,
 *   maps, subtitle tracks) are rewritten onto this same proxy and served
 *   clean, so hls.js in ARCANE's player can play streams that would otherwise
 *   be blocked by CORS or hotlink protection.
 * - Segments / mp4 files are piped straight through (Range supported,
 *   unthrottled).
 * - AnimeStream's wrapped key.bin is fetched with the x-am-media-id header,
 *   unwrapped (sha256-derived AES-128-CBC) and served from memory.
 */

import { NextRequest, NextResponse } from "next/server";
import { UA, memGet, memSet, cacheGet2 } from "@/lib/server/util";
import { fetchWithDoh, dohEnabled } from "@/lib/server/doh";
import { cfFetchBinary } from "@/lib/server/cfhttp";
import crypto from "node:crypto";




/* ---------------- decrypted key store ---------------- */

interface KeyEntry {
  bytes: Buffer;
  at: number;
}
const keyStore = new Map<string, KeyEntry>();
setInterval(() => {
  const cutoff = Date.now() - 30 * 60e3;
  for (const [k, v] of keyStore) if (v.at < cutoff) keyStore.delete(k);
}, 5 * 60e3).unref?.();

function unwrapUniquestreamKey(wrapped: Buffer, mediaId: string): Buffer {
  const aesKey = crypto.createHash("sha256").update(`key${mediaId}`, "utf8").digest().subarray(0, 16);
  const aesIv = crypto.createHash("sha256").update(`iv${mediaId}`, "utf8").digest().subarray(0, 16);
  const d = crypto.createDecipheriv("aes-128-cbc", aesKey, aesIv);
  return Buffer.concat([d.update(wrapped), d.final()]);
}

function decodeParam<T>(v: string | null, fallback: T): T {
  if (!v) return fallback;
  try {
    return JSON.parse(Buffer.from(v, "base64url").toString("utf8")) as T;
  } catch {
    return fallback;
  }
}

const PASS_HEADERS = ["content-type", "content-length", "content-range", "accept-ranges", "etag", "last-modified"];

function newUrl(base: string, rel: string): string {
  try {
    return new URL(rel, base).toString();
  } catch {
    return rel;
  }
}

export async function GET(req: NextRequest) {
  const p = req.nextUrl.searchParams;

  /* ---- key serving ---- */
  const keyId = p.get("keyid");
  if (keyId) {
    const entry = keyStore.get(keyId);
    if (!entry) return new NextResponse("key expired", { status: 404 });
    return new NextResponse(new Uint8Array(entry.bytes), {
      status: 200,
      headers: { "Content-Type": "application/octet-stream", "Cache-Control": "no-store" },
    });
  }

  const targetB64 = p.get("u");
  if (!targetB64) return new NextResponse("missing u", { status: 400 });
  const target = Buffer.from(targetB64, "base64url").toString("utf8");
  const headers = decodeParam<Record<string, string>>(p.get("h"), {});
  if (!headers["User-Agent"]) headers["User-Agent"] = UA;
  const typeHint = p.get("t") || "hls";
  const usqId = p.get("usq");

  const fwdHeaders: Record<string, string> = { ...headers };
  const range = req.headers.get("range");
  if (range) fwdHeaders.Range = range;

  let upstream: Response;
  try {
    upstream = await fetchWithDoh(target, { headers: fwdHeaders, cache: "no-store", redirect: "follow" }, dohEnabled(req.nextUrl.searchParams.get("doh")) || dohEnabled(process.env.ANIME_DOH_DEFAULT));
    // TLS-fingerprint WAFs (measured: media.settlar.io) reject Node's undici
    // handshake with 403 while serving curl's OpenSSL one — retry the blocked
    // shapes through the binary-safe cascade with the stream's OWN headers.
    if (!upstream.ok && upstream.status !== 404 && upstream.status !== 410 && [401, 403, 429, 503].includes(upstream.status)) {
      const alt = await cfFetchBinary(target, { headers: fwdHeaders, timeoutMs: 25000 });
      if (alt && alt.status >= 200 && alt.status < 400) {
        const h = new Headers();
        for (const hdr of PASS_HEADERS) {
          const v = upstream.headers.get(hdr);
          if (v) h.set(hdr, v);
        }
        if (!h.has("Content-Type")) h.set("Content-Type", "application/octet-stream");
        h.set("Access-Control-Allow-Origin", "*");
        const r = new Response(new Uint8Array(alt.buffer), { status: alt.status, headers: h });
        Object.defineProperty(r, "url", { value: target });
        upstream = r;
      }
    }
  } catch (err) {
    return new NextResponse(`upstream error: ${(err as Error).message}`, { status: 502 });
  }

  const ct = upstream.headers.get("content-type") || "";
  // robust detection without buffering big bodies: check the path or content type
  const playlistLike = typeHint === "hls" && (target.includes(".m3u8") || ct.includes("mpegurl"));
  if (!playlistLike) {
    // Guard against WAF error pages served with HTTP 200: an mp4/segment
    // request answered with text/html is a Cloudflare block, not media —
    // retry through the cascade once, then give up so the player falls back.
    if (ct.includes("text/html")) {
      const alt = await cfFetchBinary(target, { headers: fwdHeaders, timeoutMs: 18000 });
      if (alt && alt.status >= 200 && alt.status < 400 && alt.buffer.length > 0) {
        const ct2 = "application/octet-stream";
        const h = new Headers({ "Content-Type": ct2, "Access-Control-Allow-Origin": "*", "Cache-Control": "no-store" });
        for (const hdr of PASS_HEADERS) {
          const v = upstream.headers.get(hdr);
          if (v && !v.includes("text/html")) h.set(hdr, v);
        }
        h.set("Content-Type", ct2);
        return new Response(new Uint8Array(alt.buffer), { status: 200, headers: h });
      }
      return new NextResponse("upstream blocked (waf html)", { status: 502 });
    }
    const outHeaders = new Headers();
    for (const h of PASS_HEADERS) {
      const v = upstream.headers.get(h);
      if (v) outHeaders.set(h, v);
    }
    outHeaders.set("Access-Control-Allow-Origin", "*");
    outHeaders.set("Cache-Control", "no-store");
    return new NextResponse(upstream.body, { status: upstream.status, headers: outHeaders });
  }

  /* ---- playlist rewriting ----
   * CRITICAL GUARD: only rewrite bodies that ARE playlists. Cloudflare/WAF
   * block pages arrive with HTTP 200 + an HTML body — the old code split
   * that HTML into "segments" and the player burned through fake segment
   * URLs (this is the corruption behind dead sub/dub lanes). Validate,
   * cascade-retry, and if the upstream still refuses → 502 so hls.js fails
   * on THIS server instantly and the watch page auto-falls back. */
  let text = await upstream.text();
  if (!text.trimStart().startsWith("#EXTM3U")) {
    const alt = await cfFetchBinary(target, { headers: fwdHeaders, timeoutMs: 20000 });
    const altText = alt && alt.status >= 200 && alt.status < 400 ? Buffer.from(alt.buffer).toString("utf8") : "";
    if (altText.trimStart().startsWith("#EXTM3U")) {
      text = altText;
    } else {
      return new NextResponse("upstream blocked (not a playlist)", { status: 502 });
    }
  }
  const base = upstream.url && upstream.url !== target ? upstream.url : target;
  const carry = new URLSearchParams({ t: "hls" });
  if (headers && Object.keys(headers).length) carry.set("h", Buffer.from(JSON.stringify(headers), "utf8").toString("base64url"));
  if (usqId) carry.set("usq", usqId);

  const proxyFor = (childUrl: string, extra?: Record<string, string>) => {
    const q = new URLSearchParams(carry);
    q.set("u", Buffer.from(childUrl, "utf8").toString("base64url"));
    if (extra) for (const [k, v] of Object.entries(extra)) q.set(k, v);
    return `/api/proxy?${q.toString()}`;
  };

  const lines = text.split(/\r?\n/);
  const out: string[] = [];
  let sawKey = false;
  for (const raw of lines) {
    const line = raw.trim();
    if (!line) continue;
    if (line.startsWith("#")) {
      // #EXT-X-KEY / #EXT-X-MAP / #EXT-X-MEDIA / #EXT-X-I-FRAME-STREAM-INF carry URI attributes
      const uriAttr = line.match(/URI="([^"]+)"/);
      if (uriAttr) {
        const childAbs = newUrl(base, uriAttr[1]);
        if (line.startsWith("#EXT-X-KEY")) {
          sawKey = true;
          if (usqId && /key\.bin/i.test(childAbs)) {
            const mediaId = cacheGet2<string>(`usq:media:${usqId}`);
            if (mediaId) {
              try {
                const wrappedBuf = Buffer.from(
                  await (
                    await fetch(childAbs, { headers: { ...headers, "User-Agent": UA, "x-am-media-id": mediaId, Referer: headers.Referer || "https://anime.uniquestream.net/" }, cache: "no-store" })
                  ).arrayBuffer()
                );
                const keyBytes = unwrapUniquestreamKey(wrappedBuf, mediaId);
                const id = crypto.randomBytes(8).toString("hex");
                keyStore.set(id, { bytes: keyBytes, at: Date.now() });
                out.push(line.replace(uriAttr[0], `URI="/api/proxy?keyid=${id}"`));
                continue;
              } catch {
                /* fall through to proxying the key normally */
              }
            }
          }
          out.push(line.replace(uriAttr[0], `URI="${proxyFor(childAbs)}"`));
          continue;
        }
        if (line.startsWith("#EXT-X-MAP") || line.startsWith("#EXT-X-MEDIA") || line.startsWith("#EXT-X-I-FRAME-STREAM-INF")) {
          out.push(line.replace(uriAttr[0], `URI="${proxyFor(childAbs)}"`));
          continue;
        }
      }
      out.push(line);
      continue;
    }
    // plain URI line (segment or variant playlist)
    out.push(proxyFor(newUrl(base, line)));
  }
  void sawKey;
  return new NextResponse(out.join("\n") + "\n", {
    status: 200,
    headers: { "Content-Type": "application/vnd.apple.mpegurl", "Cache-Control": "no-store", "Access-Control-Allow-Origin": "*" },
  });
}
