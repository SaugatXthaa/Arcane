/**
 * GET /api/gotaku/hls/<payload> — serves the gotaku.to encrypted HLS tree as
 * clean playlists from ARCANE's own origin (vendored port of the addon's
 * /gotaku/hls route). Payloads are HMAC-signed; child URIs (variants,
 * segments) are rewritten onto these same routes so hls.js plays the tree
 * end to end without ever touching the encrypted upstream.
 */

import { NextRequest, NextResponse } from "next/server";
import { decodePayload, getSession, fetchBlobText, encodePayload, sessionAllowlist } from "@/lib/server/gotaku";

export async function GET(req: NextRequest, ctx: { params: Promise<{ payload: string }> }) {
  const { payload } = await ctx.params;
  let p: Record<string, unknown>;
  try {
    p = decodePayload(payload);
  } catch {
    return new NextResponse("Bad gotaku payload signature", { status: 403 });
  }
  const kind = p.k as string;
  if (kind !== "master" && kind !== "variant") return new NextResponse("Bad gotaku payload kind", { status: 400 });
  const epId = String(p.e || "");
  const type = String(p.t || "");
  if (!epId || !type) return new NextResponse("Bad gotaku payload", { status: 400 });

  try {
    const session = await getSession(epId, type);
    const allowed = sessionAllowlist(session);

    let text: string;
    if (kind === "master") {
      text = await fetchBlobText(session.cfg.source, session.plKey);
      if (!text.includes("#EXTM3U")) return new NextResponse("Upstream master did not decrypt to HLS", { status: 502 });
    } else {
      const childUrl = String(p.u || "");
      let host: string | null = null;
      try {
        host = new URL(childUrl).hostname;
      } catch {
        return new NextResponse("Bad variant url", { status: 400 });
      }
      if (!host || !allowed.has(host)) return new NextResponse("Variant host outside session allowlist", { status: 403 });
      text = await fetchBlobText(childUrl, session.plKey);
      if (!text.includes("#EXTM3U")) return new NextResponse("Upstream variant did not decrypt to HLS", { status: 502 });
    }

    // rewrite child lines onto our own signed routes — RELATIVE paths so
    // hls.js resolves them against the manifest's own origin (absolute URLs
    // would bake the internal PORT into the playlist)
    const childKind = kind === "master" ? "variant" : "seg";
    const childPath = childKind === "seg" ? "/api/gotaku/seg/" : "/api/gotaku/hls/";
    const baseForChildren = kind === "master" ? session.cfg.source : String(p.u || session.cfg.source);
    const rewritten = text
      .split("\n")
      .map((line) => {
        const t = line.trim();
        if (!t || t.startsWith("#")) return line;
        try {
          const child = new URL(t, baseForChildren).href;
          try {
            if (!allowed.has(new URL(child).hostname)) return line;
          } catch {
            return line;
          }
          return `${childPath}${encodePayload({ e: epId, t: type, k: childKind, u: child })}`;
        } catch {
          return line;
        }
      })
      .join("\n");

    return new NextResponse(rewritten + "\n", {
      status: 200,
      headers: { "Content-Type": "application/vnd.apple.mpegurl", "Cache-Control": "no-store", "Access-Control-Allow-Origin": "*" },
    });
  } catch {
    return new NextResponse("Gotaku resolve failed", { status: 502 });
  }
}
