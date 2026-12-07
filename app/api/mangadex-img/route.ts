/**
 * MangaDex image relay — covers (uploads.mangadex.org) and reader pages
 * (@home servers on *.mangadex.network / *.mangadex.org) proxied through our
 * origin with a disk cache. Some client networks cannot reach the MangaDex
 * CDNs directly; the Re-Otaku source module's permission set (api,
 * uploads, *.mangadex.network) is enforced here.
 */

import { NextRequest, NextResponse } from "next/server";
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";



const DATA_DIR = process.env.DATA_DIR || "/tmp/anime-data";
const CACHE_DIR = path.join(DATA_DIR, "mangadex-img");
const UA = "ARCANE/3.1.1 (web; anime-app)";

function allowedHost(hostname: string): boolean {
  return (
    hostname === "uploads.mangadex.org" ||
    hostname.endsWith(".mangadex.org") ||
    hostname.endsWith(".mangadex.network")
  );
}

export async function GET(req: NextRequest) {
  const u = req.nextUrl.searchParams.get("u");
  if (!u) return new NextResponse("missing u", { status: 400 });
  let target: URL;
  try {
    target = new URL(Buffer.from(u, "base64url").toString("utf8"));
  } catch {
    return new NextResponse("bad u", { status: 400 });
  }
  if (target.protocol !== "https:" || !allowedHost(target.hostname)) {
    return new NextResponse("host not allowed", { status: 403 });
  }

  const key = crypto.createHash("sha1").update(target.toString()).digest("hex");
  const file = path.join(CACHE_DIR, `${key}.img`);
  try {
    const cached = fs.readFileSync(file);
    return new NextResponse(new Uint8Array(cached), {
      headers: { "Content-Type": "image/jpeg", "Cache-Control": "public, max-age=604800" },
    });
  } catch {
    /* not cached */
  }

  try {
    const res = await fetch(target.toString(), {
      headers: { "User-Agent": UA, Accept: "image/*" },
      signal: AbortSignal.timeout(25000),
      cache: "no-store",
    });
    if (!res.ok || !res.headers.get("content-type")?.startsWith("image")) {
      return new NextResponse("upstream error", { status: 502 });
    }
    const buf = Buffer.from(await res.arrayBuffer());
    try {
      fs.mkdirSync(CACHE_DIR, { recursive: true });
      fs.writeFileSync(file, buf);
    } catch {
      /* best effort */
    }
    return new NextResponse(new Uint8Array(buf), {
      headers: { "Content-Type": res.headers.get("content-type") || "image/jpeg", "Cache-Control": "public, max-age=604800" },
    });
  } catch (err) {
    return new NextResponse((err as Error).message || "fetch failed", { status: 502 });
  }
}
