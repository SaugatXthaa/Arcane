/**
 * Unified server resolution endpoint.
 *
 * GET /api/streams?anilist_id=16498&episode=1
 * GET /api/streams?...&refetch=1   (bypass caches, force a fresh wave)
 * GET /api/streams?...&debug=1     (adds per-lane diagnostics)
 *
 * Every provider lane resolves in parallel and the route answers the moment
 * the first lane yields a playable server (instant playback); the slower
 * lanes finish in the background and refresh the cache. Foreign URLs are
 * wrapped through /api/proxy so all servers play in ARCANE's own player.
 *
 * CORS: `Access-Control-Allow-Origin: *` — the Android/iOS packaged shells
 * (capacitor://localhost / https://localhost) call this endpoint cross-origin;
 * without the header their resolution requests are blocked and the app shows
 * "no servers". Server URLs are also ABSOLUTIZED here so they play from any
 * origin (shells cannot resolve site-relative /api/proxy paths).
 */

import { NextRequest, NextResponse } from "next/server";
import { resolveAll } from "@/lib/server/resolve";
import { laneDiagnostics, latestDiagnostics } from "@/lib/server/diag";
import { setDohHint } from "@/lib/server/cfhttp";
import { startForensics, memLog } from "@/lib/server/forensics";
import fs from "node:fs";
import path from "node:path";

function diskMemLog(): unknown {
  try {
    const p = path.join(process.env.DATA_DIR || "/tmp/anime-data", "cache", "mem-log.json");
    return JSON.parse(fs.readFileSync(p, "utf8"));
  } catch {
    return null;
  }
}

startForensics();



const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type",
};

export async function OPTIONS() {
  return new NextResponse(null, { status: 204, headers: CORS });
}

export async function GET(req: NextRequest) {
  const p = req.nextUrl.searchParams;
  const anilistId = Number(p.get("anilist_id"));
  const episode = Number(p.get("episode"));
  if (!Number.isFinite(anilistId) || anilistId <= 0 || !Number.isFinite(episode) || episode <= 0) {
    return NextResponse.json({ error: "anilist_id and episode are required (numbers)" }, { status: 400, headers: CORS });
  }
  const proto = (req.headers.get("x-forwarded-proto") || "https").split(",")[0].trim() || "https";
  const host = (req.headers.get("x-forwarded-host") || req.headers.get("host") || "").split(",")[0].trim();
  const PUBLIC_ORIGIN = process.env.PUBLIC_ORIGIN || "https://anime-app-l6v5.zai-ai.site";
  // The edge chain reports multi-hop proto/host ("http, https") — take the
  // first values. Internal function hostnames cannot self-route to the
  // addon's /stream + /sources.json paths, so self-calls always use the
  // public site origin (the same target the integrated addon self-pings).
  let origin = host ? `${proto}://${host}` : PUBLIC_ORIGIN;
  const isLocalSelf = /^https?:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(origin);
  if (!isLocalSelf && !/^https?:\/\/[^/]+\.zai-ai\.site(\/|$)/.test(origin)) {
    origin = PUBLIC_ORIGIN;
  }

  try {
    const force = p.get("refetch") === "1";
    if (p.get("doh") === "1") setDohHint(true);
    const debug = p.get("debug") === "1";
    if (debug) await laneDiagnostics(anilistId, episode, origin);
    const result = await resolveAll(anilistId, episode, origin, force);
    // Absolutize every proxy-wrapped URL against the PUBLIC origin so the
    // packaged shells (capacitor://localhost) can play them directly.
    const payload = {
      ...result,
      servers: result.servers.map((s) => (s.url.startsWith("/") ? { ...s, url: `${PUBLIC_ORIGIN}${s.url}` } : s)),
    };
    return NextResponse.json(debug ? { ...payload, diag: { ...latestDiagnostics(), memLog: diskMemLog() || memLog().slice(-40) } } : payload, { headers: { "Cache-Control": "no-store", ...CORS } });
  } catch (err) {
    return NextResponse.json(
      { anilistId, episode, servers: [], lanes: {}, cached: "none", error: (err as Error).message },
      { status: 200, headers: CORS }
    );
  }
}
