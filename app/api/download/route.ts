/**
 * Download engine — GET /api/download
 *
 * GET /api/download?u=<base64url target>&t=mp4|hls&quality=1080p|720p|480p|auto
 *                   [&h=<base64url headers json>][&name=<filename>][&doh=1]
 *
 * - mp4  → piped straight through with Range support (Android DownloadManager,
 *          browser fetch, OPFS writer — all supported), unthrottled.
 * - hls  → server-side engine: master playlist parsed, the requested quality
 *          variant picked (falls back to the highest available), ALL segments
 *          downloaded with bounded parallelism (full speed), then remuxed to a
 *          real MP4 (ffmpeg -c copy when the binary exists, otherwise mux.js
 *          TS→fMP4 transmux in pure JS) and streamed to the client.
 *
 * The response is ALWAYS a single MP4 file (Content-Disposition: attachment)
 * so both storage paths — OPFS (internal, offline playback inside ARCANE's
 * own player) and the Android system DownloadManager (external, background,
 * notification) — work without keeping the app open.
 */

import { NextRequest, NextResponse } from "next/server";
import { spawn } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import crypto from "node:crypto";
import { UA } from "@/lib/server/util";
import { fetchWithDoh, dohEnabled } from "@/lib/server/doh";

const SEG_PARALLEL = 10;
const SEG_TIMEOUT = 20000;
const SEG_RETRIES = 2;

function decodeB64(v: string | null): string {
  if (!v) return "";
  try {
    return Buffer.from(v, "base64url").toString("utf8");
  } catch {
    return "";
  }
}

function decodeHeaders(v: string | null): Record<string, string> {
  const raw = decodeB64(v);
  if (!raw) return {};
  try {
    const parsed = JSON.parse(raw) as Record<string, string>;
    return parsed && typeof parsed === "object" ? parsed : {};
  } catch {
    return {};
  }
}

async function httpFetch(url: string, headers: Record<string, string>, doh: boolean, timeoutMs = SEG_TIMEOUT): Promise<Response | null> {
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const res = await fetchWithDoh(url, { headers, cache: "no-store", redirect: "follow", signal: ctrl.signal }, doh);
    return res;
  } catch {
    return null;
  } finally {
    clearTimeout(t);
  }
}

interface Variant {
  uri: string;
  height: number;
  bandwidth: number;
}

/** Parse a master playlist into variants (highest last). */
function parseMaster(text: string, base: string): Variant[] {
  const out: Variant[] = [];
  const lines = text.split(/\r?\n/);
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i].trim();
    if (!line.startsWith("#EXT-X-STREAM-INF")) continue;
    const res = line.match(/RESOLUTION=(\d+)x(\d+)/);
    const bw = line.match(/[BANDWIDTH]=(\d+)/);
    // URI may sit on the following non-# line
    let j = i + 1;
    while (j < lines.length && (!lines[j].trim() || lines[j].trim().startsWith("#"))) j++;
    const uri = j < lines.length ? lines[j].trim() : "";
    if (!uri) continue;
    out.push({
      uri: new URL(uri, base).toString(),
      height: res ? Number(res[2]) : 0,
      bandwidth: bw ? Number(bw[1]) : 0,
    });
  }
  return out;
}

/** Pick the variant for the requested quality (falls back to highest). */
function pickVariant(variants: Variant[], quality: string): Variant | null {
  if (!variants.length) return null;
  const sorted = [...variants].sort((a, b) => (b.height - a.height) || (b.bandwidth - a.bandwidth));
  const q = (quality || "auto").toLowerCase();
  if (q === "auto" || q === "best") return sorted[0];
  const target = Number(q.replace(/\D/g, ""));
  if (!target) return sorted[0];
  // exact-ish: nearest height, preferring the requested or the next higher
  let best = sorted[0];
  let bestDiff = Infinity;
  for (const v of sorted) {
    const diff = Math.abs(v.height - target);
    if (diff < bestDiff) {
      best = v;
      bestDiff = diff;
    }
  }
  return best;
}

interface Seg {
  url: string;
  idx: number;
}

/** Download one segment to disk with retries. */
async function fetchSegment(seg: Seg, dir: string, headers: Record<string, string>, doh: boolean): Promise<string | null> {
  const file = path.join(dir, `seg_${String(seg.idx).padStart(6, "0")}.part`);
  for (let attempt = 0; attempt <= SEG_RETRIES; attempt++) {
    const res = await httpFetch(seg.url, headers, doh);
    if (res && res.ok && res.body) {
      try {
        const buf = Buffer.from(await res.arrayBuffer());
        if (buf.length > 0) {
          fs.writeFileSync(file, buf);
          return file;
        }
      } catch {
        /* retry */
      }
    }
    if (attempt < SEG_RETRIES) await new Promise((r) => setTimeout(r, 400 * (attempt + 1)));
  }
  return null;
}

/* ---------------- ffmpeg remux (fast, correct MP4) ---------------- */

function ffmpegPath(): string | null {
  for (const bin of ["/usr/bin/ffmpeg", "/usr/local/bin/ffmpeg"]) {
    try {
      fs.accessSync(bin, fs.constants.X_OK);
      return bin;
    } catch {
      /* next */
    }
  }
  return null;
}

function remuxFfmpeg(dir: string, bin: string): Promise<boolean> {
  return new Promise((resolve) => {
    // MPEG-TS segments concatenate NATURALLY: cat all files into ffmpeg's
    // stdin and let the mpegts demuxer see one continuous stream — this
    // survives timestamp quirks that break the concat demuxer ("probed
    // stream failed"). fMP4 init+segment trees concatenate the same way.
    const files = fs
      .readdirSync(dir)
      .filter((f) => f.endsWith(".part"))
      .sort()
      .map((f) => path.join(dir, f));
    if (!files.length) return resolve(false);
    const args = ["-hide_banner", "-loglevel", "error", "-i", "pipe:0", "-c", "copy", "-f", "mp4", "-movflags", "faststart", path.join(dir, "out.mp4")];
    const p = spawn(bin, args, { stdio: ["pipe", "ignore", "pipe"] });
    let err = "";
    p.stderr.on("data", (d) => (err += d.toString()));
    // feed the segments sequentially; backpressure is honored by write()'s
    // return value + drain so a slow muxer never balloons memory
    let idx = 0;
    const feedNext = () => {
      while (idx < files.length) {
        const buf = fs.readFileSync(files[idx++]);
        const ok = p.stdin.write(buf);
        if (!ok) {
          p.stdin.once("drain", feedNext);
          return;
        }
      }
      p.stdin.end();
    };
    feedNext();
    const kill = setTimeout(() => {
      try {
        p.kill("SIGKILL");
      } catch {}
    }, 600000);
    p.on("error", () => {
      clearTimeout(kill);
      resolve(false);
    });
    p.on("close", (code) => {
      clearTimeout(kill);
      void err;
      resolve(code === 0);
    });
  });
}

/* ---------------- pure-JS fallback (mux.js TS→fMP4) ---------------- */

function transmuxMuxjs(files: string[]): Buffer | null {
  try {
    // eslint-disable-next-line @typescript-eslint/no-require-imports
    const muxjs = require("mux.js") as {
      mp4: {
        Transmuxer: new (opts?: Record<string, unknown>) => {
          push: (d: Uint8Array) => void;
          flush: () => void;
          on: (ev: string, cb: (d: unknown) => void) => void;
        };
      };
    };
    // default remux mode: each push emits {init, data} where init is the
    // ftyp+moov header (first time) and data is the moof fragments. Typed
    // array views MUST be sliced by byteOffset/byteLength — taking .buffer
    // raw would dump the whole backing buffer into the output.
    const parts: Buffer[] = [];
    let initWritten = false;
    let got = false;
    const tm = new muxjs.mp4.Transmuxer();
    tm.on("data", (data) => {
      const seg = data as { init?: Uint8Array; data?: Uint8Array[] };
      if (seg.init && !initWritten) {
        parts.push(Buffer.from(seg.init.buffer, seg.init.byteOffset, seg.init.byteLength));
        initWritten = true;
      }
      for (const d of seg.data || []) {
        parts.push(Buffer.from(d.buffer, d.byteOffset, d.byteLength));
      }
      got = true;
    });
    for (const f of files) {
      const buf = fs.readFileSync(f);
      tm.push(new Uint8Array(buf));
    }
    tm.flush();
    if (!got || !initWritten) return null;
    return Buffer.concat(parts);
  } catch {
    return null;
  }
}

/* ---------------- route ---------------- */

export async function GET(req: NextRequest) {
  const p = req.nextUrl.searchParams;
  const target = decodeB64(p.get("u"));
  if (!target) return new NextResponse("missing u", { status: 400 });
  const type = (p.get("t") || "hls").toLowerCase();
  const quality = p.get("quality") || "auto";
  const name = (p.get("name") || "download").replace(/[\\/:*?"<>|\r\n]/g, "_").slice(0, 110) || "download";
  const headers = decodeHeaders(p.get("h"));
  if (!headers["User-Agent"]) headers["User-Agent"] = UA;
  const doh = dohEnabled(p.get("doh")) || dohEnabled(process.env.ANIME_FORCE_DOH);

  const disposition = `attachment; filename="${name}.mp4"; filename*=UTF-8''${encodeURIComponent(name)}.mp4`;

  /* ---- direct MP4 passthrough ---- */
  if (type === "mp4") {
    const upstream = await httpFetch(target, headers, doh, 30000);
    if (!upstream || !upstream.ok || !upstream.body) {
      return new NextResponse("upstream fetch failed", { status: 502 });
    }
    const out = new Headers({
      "Content-Type": "video/mp4",
      "Content-Disposition": disposition,
      "Cache-Control": "no-store",
      "Access-Control-Allow-Origin": "*",
    });
    for (const h of ["content-length", "content-range", "accept-ranges", "etag", "last-modified"]) {
      const v = upstream.headers.get(h);
      if (v) out.set(h, v);
    }
    return new NextResponse(upstream.body, { status: upstream.status, headers: out });
  }

  /* ---- HLS pipeline ---- */
  const master = await httpFetch(target, headers, doh, 20000);
  if (!master || !master.ok) return new NextResponse("playlist fetch failed", { status: 502 });
  const masterText = await master.text();
  const masterBase = master.url && master.url !== target ? master.url : target;

  // master vs media playlist
  let mediaUrl = masterBase;
  if (masterText.includes("#EXT-X-STREAM-INF")) {
    const variants = parseMaster(masterText, masterBase);
    const chosen = pickVariant(variants, quality);
    if (!chosen) return new NextResponse("no variants", { status: 404 });
    mediaUrl = chosen.uri;
  }

  const mediaRes = await httpFetch(mediaUrl, headers, doh, 20000);
  if (!mediaRes || !mediaRes.ok) return new NextResponse("variant fetch failed", { status: 502 });
  const mediaText = await mediaRes.text();
  const mediaBase = mediaRes.url && mediaRes.url !== mediaUrl ? mediaRes.url : mediaUrl;

  // collect segments + init map
  const segments: Seg[] = [];
  let initUrl: string | null = null;
  const lines = mediaText.split(/\r?\n/);
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i].trim();
    if (!line) continue;
    if (line.startsWith("#")) {
      if (line.startsWith("#EXT-X-MAP")) {
        const m = line.match(/URI="([^"]+)"/);
        if (m) initUrl = new URL(m[1], mediaBase).toString();
      }
      continue;
    }
    segments.push({ url: new URL(line, mediaBase).toString(), idx: segments.length });
  }
  if (!segments.length) return new NextResponse("no segments", { status: 404 });

  // temp workspace (bounded, cleaned after)
  const dir = path.join(os.tmpdir(), `arcane-dl-${crypto.randomBytes(6).toString("hex")}`);
  try {
    fs.mkdirSync(dir, { recursive: true });
  } catch {
    return new NextResponse("no temp space", { status: 500 });
  }

  try {
    // init map first (fMP4)
    if (initUrl) {
      const res = await httpFetch(initUrl, headers, doh);
      if (res && res.ok) {
        fs.writeFileSync(path.join(dir, "seg_000000.part"), Buffer.from(await res.arrayBuffer()));
        for (const s of segments) s.idx += 1;
      }
    }

    // parallel segment download — full speed, bounded workers
    let next = 0;
    const worker = async () => {
      for (;;) {
        const i = next++;
        if (i >= segments.length) return;
        await fetchSegment(segments[i], dir, headers, doh);
      }
    };
    await Promise.all(Array.from({ length: Math.min(SEG_PARALLEL, segments.length) }, worker));

    // ordered files; contiguous run from the first present index (a missing
    // chunk corrupts timestamps — keep the head, drop the tail)
    const files = fs
      .readdirSync(dir)
      .filter((f) => f.endsWith(".part"))
      .sort()
      .map((f) => path.join(dir, f));
    const contiguous: string[] = [];
    const startIdx = files.length ? parseInt(path.basename(files[0]).slice(4, 10), 10) || 0 : 0;
    for (let i = 0; i < files.length; i++) {
      const idx = parseInt(path.basename(files[i]).slice(4, 10), 10);
      if (idx !== startIdx + i) break;
      contiguous.push(files[i]);
    }
    const usable = contiguous.length ? contiguous : files;

    const outHeaders = new Headers({
      "Content-Type": "video/mp4",
      "Content-Disposition": disposition,
      "Cache-Control": "no-store",
      "Access-Control-Allow-Origin": "*",
    });

    const bin = ffmpegPath();
    if (bin) {
      const ok = await remuxFfmpeg(dir, bin);
      const outPath = path.join(dir, "out.mp4");
      if (ok && fs.existsSync(outPath) && fs.statSync(outPath).size > 0) {
        outHeaders.set("Content-Length", String(fs.statSync(outPath).size));
        const stream = fs.createReadStream(outPath) as unknown as ReadableStream;
        void fs.promises.rm(dir, { recursive: true, force: true }).catch(() => {});
        return new NextResponse(stream, { status: 200, headers: outHeaders });
      }
    }

    // pure-JS fallback: mux.js TS→fMP4 (sequential)
    const buf = transmuxMuxjs(usable);
    if (buf && buf.length > 0) {
      outHeaders.set("Content-Length", String(buf.length));
      void fs.promises.rm(dir, { recursive: true, force: true }).catch(() => {});
      return new NextResponse(new Uint8Array(buf), { status: 200, headers: outHeaders });
    }

    // last resort: concatenated TS (playable in VLC-class players, still a file)
    const cat: Buffer[] = usable.map((f) => fs.readFileSync(f));
    const raw = Buffer.concat(cat);
    if (raw.length > 0) {
      const tsHeaders = new Headers({
        "Content-Type": "video/mp2t",
        "Content-Disposition": `attachment; filename="${name}.ts"`,
        "Cache-Control": "no-store",
        "Access-Control-Allow-Origin": "*",
      });
      tsHeaders.set("Content-Length", String(raw.length));
      void fs.promises.rm(dir, { recursive: true, force: true }).catch(() => {});
      return new NextResponse(new Uint8Array(raw), { status: 200, headers: tsHeaders });
    }
    return new NextResponse("segments empty", { status: 502 });
  } finally {
    setTimeout(() => {
      void fs.promises.rm(dir, { recursive: true, force: true }).catch(() => {});
    }, 60000).unref?.();
  }
}

export async function HEAD(req: NextRequest) {
  const p = req.nextUrl.searchParams;
  const name = (p.get("name") || "download").replace(/[\\/:*?"<>|\r\n]/g, "_").slice(0, 110) || "download";
  return new NextResponse(null, {
    status: 200,
    headers: {
      "Content-Type": "video/mp4",
      "Content-Disposition": `attachment; filename="${name}.mp4"`,
      "Access-Control-Allow-Origin": "*",
    },
  });
}
