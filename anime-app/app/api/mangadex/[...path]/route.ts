import fs from "node:fs";

/**
 * MangaDex relay — same-origin passthrough to the official public REST API
 * (api.mangadex.org). The upstream does not emit CORS headers, so the app
 * fetches catalog/feed data through here; covers and reader images load
 * directly from uploads.mangadex.org / at-home servers as plain <img> srcs.
 * Disk-cached 10 minutes (same TTL shape as the other server lanes).
 */

import { NextRequest, NextResponse } from "next/server";



const UPSTREAM = "https://api.mangadex.org";
// MangaDex's API rules ask apps to identify themselves.
const UA = "ARCANE/3.1.1 (web; anime-app)";

const DATA_DIR = process.env.DATA_DIR || "/tmp/anime-data";
const CACHE_DIR = `${DATA_DIR}/mangadex`;
const TTL = 10 * 60e3;

function cachePath(key: string): string {
  const safe = key.replace(/[^a-zA-Z0-9_.:-]/g, "_").slice(0, 200);
  return `${CACHE_DIR}/${safe}.json`;
}

function cacheGet(key: string): unknown | null {
  try {
    const raw = fs.readFileSync(cachePath(key), "utf8");
    const json = JSON.parse(raw) as { expires: number; value: unknown };
    if (Date.now() > json.expires) {
      try {
        fs.unlinkSync(cachePath(key));
      } catch {}
      return null;
    }
    return json.value;
  } catch {
    return null;
  }
}

function cacheSet(key: string, value: unknown): void {
  try {
    fs.mkdirSync(CACHE_DIR, { recursive: true });
    fs.writeFileSync(cachePath(key), JSON.stringify({ expires: Date.now() + TTL, value }));
  } catch {
    /* best effort */
  }
}

export async function GET(req: NextRequest) {
  const sub = req.nextUrl.pathname.replace(/^\/api\/mangadex/, "") || "/";
  const search = req.nextUrl.search;
  const key = `${sub}${search}`;

  const hit = cacheGet(key);
  if (hit !== null) {
    return NextResponse.json(hit as Record<string, unknown>, { headers: { "Cache-Control": "no-store" } });
  }

  try {
    const res = await fetch(`${UPSTREAM}${sub}${search}`, {
      headers: { Accept: "application/json", "User-Agent": UA },
      signal: AbortSignal.timeout(20000),
      cache: "no-store",
    });
    if (!res.ok) {
      return NextResponse.json({ error: `MangaDex ${res.status}` }, { status: res.status });
    }
    const json = (await res.json()) as unknown;
    cacheSet(key, json);
    return NextResponse.json(json as Record<string, unknown>, { headers: { "Cache-Control": "no-store" } });
  } catch (err) {
    return NextResponse.json({ error: (err as Error).message || "MangaDex relay failed" }, { status: 502 });
  }
}
