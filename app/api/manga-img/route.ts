import { NextResponse } from "next/server";
import { cfFetchBinary } from "@/lib/server/cfhttp";

export const dynamic = "force-dynamic";
export const maxDuration = 60;

/**
 * Manga image relay — every foreign manga cover/page goes through here so the
 * WebView never fights CORS, hotlink protection or missing referers.
 * GET /api/manga-img?u=<base64url of the original url>
 */
export async function GET(req: Request) {
  const u = new URL(req.url).searchParams.get("u") || "";
  if (!u) return NextResponse.json({ error: "missing u" }, { status: 400 });

  let target: string;
  try {
    target = Buffer.from(u, "base64url").toString("utf8");
  } catch {
    return NextResponse.json({ error: "bad encoding" }, { status: 400 });
  }
  if (!/^https?:\/\//i.test(target)) {
    return NextResponse.json({ error: "bad url" }, { status: 400 });
  }

  const referer = new URL(target).origin + "/";
  const bin = await cfFetchBinary(target, { referer });
  if (!bin) {
    return NextResponse.json({ error: "upstream failed" }, { status: 502 });
  }
  return new NextResponse(new Uint8Array(bin.buffer), {
    status: 200,
    headers: {
      "Content-Type": "image/jpeg",
      "Cache-Control": "public, max-age=86400, s-maxage=86400",
      "Access-Control-Allow-Origin": "*",
    },
  });
}
