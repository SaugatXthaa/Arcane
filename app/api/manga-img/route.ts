import { NextResponse } from "next/server";
import { cfFetchBinary } from "@/lib/server/cfhttp";

export const dynamic = "force-dynamic";
export const maxDuration = 60;

/**
 * Manga image relay — every foreign manga cover/page goes through here so the
 * WebView never fights CORS, hotlink protection or missing referers.
 * GET /api/manga-img?u=<base64url of the original url>[&r=<base64url referer>]
 *
 * Referer contract (the blank-page bug): hotlink-protected page CDNs check the
 * referer against the SITE that embeds the image (mangapill.com, the madara
 * site, …). The old relay always sent the CDN's own origin, which those CDNs
 * answer 403 → the reader mounted with every page a 502. Engines now carry the
 * source base through imgWrap's `r` param; without it the relay falls back to
 * the old origin heuristic and then to the two most common alternates.
 */
export async function GET(req: Request) {
  const u = new URL(req.url).searchParams.get("u") || "";
  const r = new URL(req.url).searchParams.get("r") || "";
  if (!u) return NextResponse.json({ error: "missing u" }, { status: 400 });

  let target: string;
  let explicitReferer = "";
  try {
    target = Buffer.from(u, "base64url").toString("utf8");
    if (r) explicitReferer = Buffer.from(r, "base64url").toString("utf8");
  } catch {
    return NextResponse.json({ error: "bad encoding" }, { status: 400 });
  }
  if (!/^https?:\/\//i.test(target)) {
    return NextResponse.json({ error: "bad url" }, { status: 400 });
  }

  const bin = await relayBinary(target, explicitReferer);
  if (!bin) {
    return NextResponse.json({ error: "upstream failed" }, { status: 502 });
  }
  return new NextResponse(new Uint8Array(bin.buffer as ArrayBuffer), {
    status: 200,
    headers: {
      "Content-Type": "image/jpeg",
      "Cache-Control": "public, max-age=86400, s-maxage=86400",
      "Access-Control-Allow-Origin": "*",
    },
  });
}

/** Referer ladder — first match wins. Open CDNs (MangaDex uploads) accept any
 *  referer; hotlink-guarded ones (readdetectiveconan & most madara/themesia
 *  CDNs) want the PARENT SITE, a few want no Referer at all. */
async function relayBinary(target: string, explicitReferer: string): Promise<Buffer | null> {
  let origin = "";
  try {
    origin = new URL(target).origin + "/";
  } catch {
    return null;
  }
  const candidates = explicitReferer
    ? [explicitReferer, origin, ""]
    : [origin, ""];
  for (const referer of candidates) {
    const bin = await cfFetchBinary(target, { referer: referer || undefined });
    if (bin && bin.buffer.length > 0) return bin.buffer;
    // hard miss — the file is gone, no referer change will bring it back
    if (bin && bin.status === 404) return null;
  }
  return null;
}
