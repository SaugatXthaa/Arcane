/**
 * Live connection test for Settings › Network & DNS (Anti-block).
 * Resolves a well-known provider domain through the xdp.es DoH endpoint and
 * reports latency + the mapped address. Automatic fallback to system DNS is
 * the client's behavior when this reports ok:false.
 */

import { NextResponse } from "next/server";
import { dohSelfTest } from "@/lib/server/doh";



export async function GET() {
  const targets = ["anikototv.to", "api.mangadex.org"];
  const results = [];
  for (const host of targets) {
    try {
      results.push({ host, ...(await dohSelfTest(host)) });
    } catch (e) {
      results.push({ host, ok: false, ms: 0, ip: null, detail: (e as Error).message });
    }
  }
  const ok = results.some((r) => r.ok);
  return NextResponse.json(
    { ok, testedAt: Date.now(), results },
    { headers: { "Cache-Control": "no-store" } }
  );
}
