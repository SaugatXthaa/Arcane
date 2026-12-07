/**
 * GET /api/download-file?id=<jobId> — serves the finished download-job MP4
 * (or last-resort TS) with Content-Disposition + Range support. This is the
 * URL the OPFS writer fetches with progress and the Android system
 * DownloadManager consumes for true background downloads.
 */

import { NextRequest, NextResponse } from "next/server";
import fs from "node:fs";
import { getJob, jobOutput, jobFileName } from "@/lib/server/downloadEngine";

export async function GET(req: NextRequest) {
  const id = req.nextUrl.searchParams.get("id") || "";
  const job = getJob(id);
  const file = jobOutput(id);
  if (!job || !file) return new NextResponse("job not finished", { status: 404 });

  const stat = fs.statSync(file);
  const name = jobFileName(job);
  const headers = new Headers({
    "Content-Type": file.endsWith(".ts") ? "video/mp2t" : "video/mp4",
    "Content-Disposition": `attachment; filename="${name}"; filename*=UTF-8''${encodeURIComponent(name)}`,
    "Accept-Ranges": "bytes",
    "Cache-Control": "no-store",
    "Access-Control-Allow-Origin": "*",
  });

  const range = req.headers.get("range") || "";
  const m = /^bytes=(\d+)-(\d*)$/.exec(range);
  if (m) {
    const start = parseInt(m[1], 10);
    const end = m[2] ? Math.min(parseInt(m[2], 10), stat.size - 1) : stat.size - 1;
    if (Number.isFinite(start) && start <= end) {
      headers.set("Content-Range", `bytes ${start}-${end}/${stat.size}`);
      headers.set("Content-Length", String(end - start + 1));
      const stream = fs.createReadStream(file, { start, end }) as unknown as ReadableStream;
      return new NextResponse(stream, { status: 206, headers });
    }
  }
  headers.set("Content-Length", String(stat.size));
  const stream = fs.createReadStream(file) as unknown as ReadableStream;
  return new NextResponse(stream, { status: 200, headers });
}

export async function HEAD(req: NextRequest) {
  const id = req.nextUrl.searchParams.get("id") || "";
  const job = getJob(id);
  const file = jobOutput(id);
  if (!job || !file) return new NextResponse(null, { status: 404 });
  const name = jobFileName(job);
  return new NextResponse(null, {
    status: 200,
    headers: {
      "Content-Type": file.endsWith(".ts") ? "video/mp2t" : "video/mp4",
      "Content-Length": String(fs.statSync(file).size),
      "Content-Disposition": `attachment; filename="${name}"`,
      "Access-Control-Allow-Origin": "*",
    },
  });
}
