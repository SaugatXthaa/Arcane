import { NextResponse } from "next/server";
import { catalogRows, engineFor, sourceById, rewrapRowCovers, rewrapCover } from "@/lib/server/manga";
import { EngineError } from "@/lib/server/manga/engines/base";
import { seedCookieJar } from "@/lib/server/cfhttp";

export const dynamic = "force-dynamic";
export const maxDuration = 60;

type Action = "catalog" | "browse" | "search" | "details" | "chapters" | "pages" | "health";

function fail(message: string, status = 502, extra: Record<string, unknown> = {}) {
  return NextResponse.json({ ok: false, error: message, ...extra }, { status });
}

export async function GET(req: Request) {
  const url = new URL(req.url);
  const action = (url.searchParams.get("action") || "") as Action;
  const sourceId = url.searchParams.get("source") || "mangadex:all";
  const adult = url.searchParams.get("adult") === "1";
  const page = Number(url.searchParams.get("page") || "1") || 1;
  const order = (url.searchParams.get("order") || "popular") as "popular" | "latest" | "rating";
  const q = url.searchParams.get("q") || "";
  const mangaId = url.searchParams.get("manga") || "";
  const chapterId = url.searchParams.get("chapter") || "";

  if (action === "catalog") {
    return NextResponse.json({ ok: true, count: catalogRows(adult).length, sources: catalogRows(adult) });
  }

  const src = sourceById(sourceId);
  if (!src) return fail(`unknown source ${sourceId}`, 400);
  const engine = engineFor(src);
  const ctx = { src, adult: adult || (src.nsfw && adult) };

  // clearance cookies captured by an in-app solve land here so later requests
  // replay them (Yomou parity: solve once inside the app, source keeps working)
  const clearance = url.searchParams.get("cf_clearance");
  if (clearance) {
    try {
      const host = new URL(src.base).host;
      seedCookieJar(host, `cf_clearance=${clearance}`);
    } catch { /* bad base — ignore */ }
  }

  try {
    switch (action) {
      case "browse": {
        const rows = await engine.browse(ctx, order, page);
        return NextResponse.json({ ok: true, source: sourceId, page, order, rows: rewrapRowCovers(rows, src.base) });
      }
      case "search": {
        if (!q.trim()) return fail("empty query", 400);
        const rows = await engine.search(ctx, q.trim(), page);
        return NextResponse.json({ ok: true, source: sourceId, page, q, rows: rewrapRowCovers(rows, src.base) });
      }
      case "details": {
        if (!mangaId) return fail("missing manga id", 400);
        const detail = await engine.details(ctx, mangaId);
        return NextResponse.json({ ok: true, source: sourceId, detail: { ...detail, cover: rewrapCover(detail.cover || "", src.base) } });
      }
      case "chapters": {
        if (!mangaId) return fail("missing manga id", 400);
        const chapters = await engine.chapters(ctx, mangaId);
        return NextResponse.json({ ok: true, source: sourceId, chapters });
      }
      case "pages": {
        if (!chapterId) return fail("missing chapter id", 400);
        const pages = await engine.pages(ctx, chapterId);
        return NextResponse.json({ ok: true, source: sourceId, pages });
      }
      case "health": {
        const t0 = Date.now();
        const rows = await engine.browse(ctx, "popular", 1);
        return NextResponse.json({ ok: rows.length > 0, source: sourceId, count: rows.length, ms: Date.now() - t0 });
      }
      default:
        return fail("unknown action", 400);
    }
  } catch (e) {
    const err = e as Error;
    if (e instanceof EngineError && e.challenge) {
      return NextResponse.json(
        { ok: false, error: "cloudflare-challenge", source: sourceId, challengeUrl: src.base, message: err.message },
        { status: 403 },
      );
    }
    return fail(err.message || "source failed", 502, { source: sourceId });
  }
}
