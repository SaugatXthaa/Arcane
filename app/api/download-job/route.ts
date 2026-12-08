/**
 * Download job API (survives the ~120s platform gateway ceiling).
 *
 * POST /api/download-job   {u, t, quality, h?, name, doh?}  → {id}
 *   (u/h are base64url-encoded target URL / headers JSON — same encoding as
 *    lib/streams.ts downloadUrl())
 * GET  /api/download-job?id=<id> → {id, status, message, segmentsDone,
 *                                   segmentsTotal, bytes}
 */

import { NextRequest, NextResponse } from "next/server";
import { startJob, getJob, canAcceptJob, type DownloadJobParams } from "@/lib/server/downloadEngine";
import { UA } from "@/lib/server/util";
import { dohEnabled } from "@/lib/server/doh";
import { downloadGateOpen } from "@/lib/server/resolve";

function b64decode(v: string | null): string {
  if (!v) return "";
  try {
    return Buffer.from(v, "base64url").toString("utf8");
  } catch {
    return "";
  }
}

function decodeHeaders(v: string | null): Record<string, string> {
  const raw = b64decode(v);
  if (!raw) return {};
  try {
    const parsed = JSON.parse(raw) as Record<string, string>;
    return parsed && typeof parsed === "object" ? parsed : {};
  } catch {
    return {};
  }
}

export async function POST(req: NextRequest) {
  const body = (await req.json().catch(() => ({}))) as Record<string, string>;
  // cancellation: {cancel: "<jobId>"} — stops the lanes and frees the slot
  const cancelId = typeof body.cancel === "string" ? body.cancel : "";
  if (cancelId) {
    const j = getJob(cancelId);
    if (j && (j.status === "queued" || j.status === "downloading")) {
      j.status = "canceled";
      j.message = "canceled";
      return NextResponse.json({ ok: true }, { headers: { "Access-Control-Allow-Origin": "*" } });
    }
    return NextResponse.json({ ok: false }, { headers: { "Access-Control-Allow-Origin": "*" } });
  }
  const target = b64decode(body.u) || body.url || "";
  if (!target) return NextResponse.json({ error: "missing u" }, { status: 400 });
  const type = (body.t || "hls").toLowerCase() === "mp4" ? "mp4" : "hls";
  const quality = body.quality || "auto";
  const name = (body.name || "download").replace(/[\\/:*?"<>|\r\n]/g, "_").slice(0, 110) || "download";
  const headers = decodeHeaders(body.h);
  if (!headers["User-Agent"]) headers["User-Agent"] = UA;
  const params: DownloadJobParams = {
    url: target,
    type,
    quality,
    headers,
    name,
    doh: dohEnabled(body.doh) || dohEnabled(process.env.ANIME_FORCE_DOH),
  };
  // the addon shares this container's budget — don't add a download job's
  // memory on top of a genuinely OOM-bound heap (the old check used the
  // resolve-side threshold, which sat below production idle RSS and 503'd
  // every download)
  if (!downloadGateOpen()) {
    return NextResponse.json({ error: "busy", message: "Server is busy — retry in a minute" }, { status: 503, headers: { "Access-Control-Allow-Origin": "*" } });
  }
  // DISK + QUEUE GATE: refuse BEFORE burning bandwidth when the disk cannot
  // hold an episode or the queue is at its concurrency cap — both surface to
  // the user as a friendly, retryable message instead of a raw ENOSPC death.
  const diskGate = canAcceptJob();
  if (!diskGate.ok) {
    return NextResponse.json({ error: "busy", message: diskGate.message }, { status: diskGate.status, headers: { "Access-Control-Allow-Origin": "*" } });
  }
  const id = startJob(params);
  return NextResponse.json({ id }, { headers: { "Access-Control-Allow-Origin": "*" } });
}

export async function GET(req: NextRequest) {
  const id = req.nextUrl.searchParams.get("id") || "";
  const job = getJob(id);
  if (!job) return NextResponse.json({ error: "unknown job" }, { status: 404 });
  return NextResponse.json(
    {
      id: job.id,
      status: job.status,
      message: job.message,
      segmentsDone: job.segmentsDone,
      segmentsTotal: job.segmentsTotal,
      bytes: job.bytes,
    },
    { headers: { "Access-Control-Allow-Origin": "*", "Cache-Control": "no-store" } }
  );
}
