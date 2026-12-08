/**
 * Subtitle provider API — three independent sources behind one route.
 *
 * 1. HLS rendition subtitles (when the stream itself carries SUBTITLES
 *    renditions):
 *      ?mode=tracks&u=<b64url master>            → { tracks }
 *      ?mode=vtt&u=<b64url rendition playlist>   → merged episode VTT
 *      ?mode=translate&u=…&track=<idx>&lang=…    → translated VTT
 *
 * 2. EXTERNAL SUBTITLE PROVIDER (works for EVERY anime even when no server
 *    carries subtitle renditions): AniList id → ani.zip mapping → IMDb id →
 *    subtitles.vidy.st search (opensubtitles aggregate, 20+ languages):
 *      ?mode=find&anilist_id=<id>&ep=<n>         → { results: [...] }
 *      ?mode=load&id=<provider id>               → text/vtt
 *
 * 3. Translation of ANY VTT (provider or rendition): cue-by-cue machine
 *    translation, cached server-side:
 *      ?mode=translate&src=<b64url of a vtt url>&lang=<target>
 */

import { NextRequest, NextResponse } from "next/server";
import { parseSubTracks, mergeVtt, translateVtt, unwrapProxyUrl, imdbIdForAnilist, searchProviderSubs, fetchSubtitleAsVtt } from "@/lib/server/subs";
import { UA } from "@/lib/server/util";
import { dohEnabled } from "@/lib/server/doh";
import { cfFetchBinary } from "@/lib/server/cfhttp";

const CORS = { "Access-Control-Allow-Origin": "*" } as const;

function b64decode(v: string | null): string {
  if (!v) return "";
  try {
    return Buffer.from(v, "base64url").toString("utf8");
  } catch {
    return "";
  }
}

function decodeHeaders(v: string | null): Record<string, string> {
  const raw = b64decode(v);
  if (!raw) return {};
  try {
    const parsed = JSON.parse(raw) as Record<string, string>;
    return parsed && typeof parsed === "object" ? parsed : {};
  } catch {
    return {};
  }
}

function target(url: URL): { u: string; headers: Record<string, string>; doh: boolean } | null {
  const raw = b64decode(url.searchParams.get("u"));
  if (!raw || !/^https?:\/\//i.test(raw)) return null;
  // proxy-wrapped sources (/api/proxy?u=…&h=…) are unwrapped upstream so
  // renditions are fetched from the origin CDN with the resolver headers
  const { url: unwrapped, headers: proxyHeaders } = unwrapProxyUrl(raw);
  const headers = decodeHeaders(url.searchParams.get("h"));
  Object.assign(headers, proxyHeaders);
  if (!headers["User-Agent"]) headers["User-Agent"] = UA;
  return { u: unwrapped, headers, doh: dohEnabled(url.searchParams.get("doh")) };
}

async function fetchText(url: string, headers: Record<string, string>): Promise<string | null> {
  try {
    const res = await fetch(url, { headers, cache: "no-store" });
    if (res.ok) return await res.text();
  } catch {
    /* cascade below */
  }
  const alt = await cfFetchBinary(url, { headers, timeoutMs: 20000 });
  return alt ? new TextDecoder().decode(alt.buffer) : null;
}

export async function GET(req: NextRequest) {
  const url = new URL(req.nextUrl);
  const mode = url.searchParams.get("mode") || "tracks";

  try {
    /* ---- external subtitle provider (no u required) ---- */
    if (mode === "find") {
      const anilistId = Number(url.searchParams.get("anilist_id"));
      const ep = Math.max(1, Number(url.searchParams.get("ep")) || 1);
      if (!Number.isFinite(anilistId) || anilistId <= 0) {
        return NextResponse.json({ results: [], error: "anilist_id required" }, { status: 400, headers: { ...CORS, "Cache-Control": "no-store" } });
      }
      const imdb = await imdbIdForAnilist(anilistId);
      if (!imdb) return NextResponse.json({ results: [], error: "no IMDb mapping for this series" }, { headers: { ...CORS, "Cache-Control": "public, max-age=1800" } });
      const results = await searchProviderSubs(imdb, ep);
      return NextResponse.json({ results, imdbId: imdb }, { headers: { ...CORS, "Cache-Control": "public, max-age=1800" } });
    }

    if (mode === "load") {
      const id = url.searchParams.get("id") || "";
      if (!id) return NextResponse.json({ error: "id required" }, { status: 400, headers: { ...CORS, "Cache-Control": "no-store" } });
      const vtt = await fetchSubtitleAsVtt(id);
      return new NextResponse(vtt, {
        status: 200,
        headers: { ...CORS, "Content-Type": "text/vtt; charset=utf-8", "Cache-Control": "public, max-age=604800, immutable" },
      });
    }

    /* ---- translate ANY VTT url (provider load-url or rendition) ---- */
    if (mode === "translate" && url.searchParams.get("src")) {
      const lang = (url.searchParams.get("lang") || "en").slice(0, 8).replace(/[^a-zA-Z-]/g, "");
      const raw = url.searchParams.get("src") || "";
      // accept the plain url or its base64url form — validate BEFORE using
      const decoded = b64decode(raw);
      const srcParam = /^https?:\/\//i.test(raw) ? raw : /^https?:\/\//i.test(decoded) ? decoded : "";
      if (!srcParam) {
        return NextResponse.json({ error: "src must be an http url" }, { status: 400, headers: { ...CORS, "Cache-Control": "no-store" } });
      }
      const res = await fetch(srcParam, { cache: "no-store", headers: { "User-Agent": UA, Accept: "text/vtt, */*" } });
      if (!res.ok) throw new Error(`subtitle fetch failed (${res.status})`);
      const vtt = await res.text();
      const translated = await translateVtt(vtt, lang);
      return new NextResponse(translated, {
        status: 200,
        headers: { ...CORS, "Content-Type": "text/vtt; charset=utf-8", "Cache-Control": "public, max-age=86400, immutable" },
      });
    }

    /* ---- HLS rendition modes ---- */
    const t = target(url);
    if (!t) return NextResponse.json({ error: "missing u" }, { status: 400, headers: { ...CORS, "Cache-Control": "no-store" } });

    if (mode === "tracks") {
      const master = await fetchText(t.u, t.headers);
      if (!master) return NextResponse.json({ tracks: [] }, { headers: { ...CORS, "Cache-Control": "no-store" } });
      const tracks = parseSubTracks(master, t.u);
      return NextResponse.json({ tracks }, { headers: { ...CORS, "Cache-Control": "public, max-age=1800" } });
    }

    if (mode === "vtt") {
      const vtt = await mergeVtt(t.u, t.headers, t.doh);
      return new NextResponse(vtt, {
        status: 200,
        headers: { ...CORS, "Content-Type": "text/vtt; charset=utf-8", "Cache-Control": "public, max-age=86400, immutable" },
      });
    }

    if (mode === "translate") {
      const lang = (url.searchParams.get("lang") || "en").slice(0, 8).replace(/[^a-zA-Z-]/g, "");
      // source: (a) any VTT URL via src=…, or (b) master playlist + track idx
      const srcParam = b64decode(url.searchParams.get("src"));
      let vtt: string;
      if (srcParam && /^https?:\/\//i.test(srcParam)) {
        const res = await fetch(srcParam, { cache: "no-store" });
        if (!res.ok) throw new Error(`subtitle fetch failed (${res.status})`);
        vtt = await res.text();
      } else {
        const trackIdx = Number(url.searchParams.get("track"));
        let renditionUrl = t.u;
        if (Number.isFinite(trackIdx) && trackIdx >= 0) {
          const master = await fetchText(t.u, t.headers);
          if (!master) throw new Error("master playlist fetch failed");
          const tracks = parseSubTracks(master, t.u);
          if (!tracks.length) throw new Error("no subtitle renditions on this stream");
          renditionUrl = tracks[trackIdx].uri;
        }
        vtt = await mergeVtt(renditionUrl, t.headers, t.doh);
      }
      const translated = await translateVtt(vtt, lang);
      return new NextResponse(translated, {
        status: 200,
        headers: { ...CORS, "Content-Type": "text/vtt; charset=utf-8", "Cache-Control": "public, max-age=86400, immutable" },
      });
    }

    return NextResponse.json({ error: "unknown mode" }, { status: 400, headers: { ...CORS, "Cache-Control": "no-store" } });
  } catch (e) {
    return NextResponse.json(
      { error: (e as Error).message || "subtitle fetch failed" },
      { status: 502, headers: { ...CORS, "Cache-Control": "no-store" } }
    );
  }
}
