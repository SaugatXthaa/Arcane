/**
 * GET /api/gotaku/seg/<payload> — gotaku.to segments: fetched raw, the FIRST
 * 8192 bytes de-obfuscated (AES-256-CTR, counter = SHA-256(fname)[0:8] ||
 * zeros), served as clean TS with Range support (vendored port of the
 * addon's /gotaku/seg route). Stale sessions re-resolve once (fresh embed
 * round-trip) before giving up, so playback survives the ~157s session window.
 */

import { NextRequest, NextResponse } from "next/server";
import { decodePayload, getSession, fetchDeobfuscatedSegment, sessionAllowlist } from "@/lib/server/gotaku";

export async function GET(req: NextRequest, ctx: { params: Promise<{ payload: string }> }) {
  const { payload } = await ctx.params;
  let p: Record<string, unknown>;
  try {
    p = decodePayload(payload);
  } catch {
    return new NextResponse("Bad gotaku payload signature", { status: 403 });
  }
  if (p.k !== "seg" || typeof p.u !== "string") return new NextResponse("Bad gotaku payload kind", { status: 400 });
  const epId = String(p.e || "");
  const type = String(p.t || "");
  const childUrl = String(p.u || "");
  if (!epId || !type || !childUrl) return new NextResponse("Bad gotaku payload", { status: 400 });
  try {
    new URL(childUrl);
  } catch {
    return new NextResponse("Bad segment url", { status: 400 });
  }

  let out: Buffer | null = null;
  for (let attempt = 0; attempt < 2 && !out; attempt++) {
    try {
      const session = await getSession(epId, type, attempt > 0);
      const allowed = sessionAllowlist(session);
      try {
        if (!allowed.has(new URL(childUrl).hostname)) return new NextResponse("Segment host outside session allowlist", { status: 403 });
      } catch {
        return new NextResponse("Bad segment url", { status: 400 });
      }
      out = await fetchDeobfuscatedSegment(childUrl, session);
    } catch {
      /* retry once with a forced fresh session */
    }
  }
  if (!out || !out.length) return new NextResponse("Gotaku segment failed", { status: 502 });

  const headers = new Headers({
    "Content-Type": "video/mp2t",
    "Access-Control-Allow-Origin": "*",
    "Cache-Control": "public, max-age=300",
  });
  const range = req.headers.get("range") || "";
  const m = /^bytes=(\d+)-(\d*)$/.exec(range);
  if (m) {
    const start = parseInt(m[1], 10);
    const end = m[2] ? Math.min(parseInt(m[2], 10), out.length - 1) : out.length - 1;
    if (Number.isFinite(start) && start <= end) {
      headers.set("Content-Range", `bytes ${start}-${end}/${out.length}`);
      return new NextResponse(new Uint8Array(out.subarray(start, end + 1)), { status: 206, headers });
    }
  }
  headers.set("Content-Length", String(out.length));
  return new NextResponse(new Uint8Array(out), { status: 200, headers });
}
