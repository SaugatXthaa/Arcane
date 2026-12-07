/**
 * AniList relay — POST passthrough to graphql.anilist.co.
 *
 * The packaged shells (capacitor://localhost) used to hit AniList DIRECTLY
 * from the device: on networks where graphql.anilist.co is blocked or DNS
 * fails, every catalog page (home, explore, detail, results) stayed empty —
 * the "random white screens / DNS error" the user saw. All catalog traffic
 * now rides the deployed origin's DNS + caching; the disk cache keeps
 * repeat navigations instant even while the upstream is unreachable.
 */

import { NextRequest, NextResponse } from "next/server";
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";

const UPSTREAM = "https://graphql.anilist.co";
const UA = "ARCANE/3.7.0 (web; anime-app)";

const DATA_DIR = process.env.DATA_DIR || "/tmp/anime-data";
const CACHE_DIR = path.join(DATA_DIR, "anilist");
const TTL = 5 * 60e3; // short — catalog pages refresh normally

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type",
};

function cachePath(key: string): string {
  const safe = key.replace(/[^a-zA-Z0-9_.:-]/g, "_").slice(0, 200);
  return path.join(CACHE_DIR, `${safe}.json`);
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

function cacheSet(key: string, value: unknown, ttl: number): void {
  try {
    fs.mkdirSync(CACHE_DIR, { recursive: true });
    fs.writeFileSync(cachePath(key), JSON.stringify({ expires: Date.now() + ttl, value }));
  } catch {
    /* read-only fs */
  }
}

function hashKey(query: string, variables: Record<string, unknown>): string {
  return crypto.createHash("sha256").update(`${query}::${JSON.stringify(variables)}`).digest("hex");
}

export async function OPTIONS() {
  return new NextResponse(null, { status: 204, headers: CORS });
}

export async function POST(req: NextRequest) {
  let body: { query?: string; variables?: Record<string, unknown> } = {};
  try {
    body = (await req.json()) as { query?: string; variables?: Record<string, unknown> };
  } catch {
    return NextResponse.json({ errors: [{ message: "invalid JSON body" }] }, { status: 400, headers: CORS });
  }
  const query = body.query || "";
  const variables = body.variables || {};
  if (!query) return NextResponse.json({ errors: [{ message: "query required" }] }, { status: 400, headers: CORS });

  const key = hashKey(query, variables);
  const cached = cacheGet(key);
  if (cached) {
    return NextResponse.json(cached as object, { headers: { "Cache-Control": "no-store", ...CORS } });
  }

  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), 20000);
  try {
    const res = await fetch(UPSTREAM, {
      method: "POST",
      headers: { "Content-Type": "application/json", Accept: "application/json", "User-Agent": UA },
      body: JSON.stringify({ query, variables }),
      signal: ctrl.signal,
      cache: "no-store",
    });
    const json = (await res.json()) as unknown;
    const hasErrors = (json as { errors?: unknown[] })?.errors?.length;
    if (res.ok && !hasErrors) cacheSet(key, json, TTL);
    return NextResponse.json(json as object, { headers: { "Cache-Control": "no-store", ...CORS } });
  } catch (e) {
    // upstream unreachable — structured error (the client falls back to its
    // own direct attempt / stale cache)
    return NextResponse.json(
      { errors: [{ message: `AniList relay unreachable: ${(e as Error).message}` }], relayed: true },
      { status: 502, headers: CORS }
    );
  } finally {
    clearTimeout(t);
  }
}
