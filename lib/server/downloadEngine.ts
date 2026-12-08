/**
 * Server-side download job engine.
 *
 * WHY: the platform gateway cuts requests at ~120s — a full episode through a
 * rate-limited CDN exceeds that, so the old sync route died mid-download.
 * The job engine moves the heavy work OUT of the request: POST starts a job,
 * GET polls its progress, and when the MP4 is on disk the client (or the
 * Android system DownloadManager) fetches it from /api/download-file — a
 * fast, Range-capable response that always fits the window.
 *
 * Pipeline (per job): playlist parse → quality pick → parallel segment
 * download (6 lanes, full speed) → sequential straggler catch-up for every
 * missing chunk (rate-limited CDNs) → remux to MP4 (ffmpeg cat-pipe stdin,
 * mux.js streaming fallback) → DATA_DIR/downloads-tmp/<job>/out.mp4.
 * Jobs self-clean after 2h.
 */

import { spawn } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import crypto from "node:crypto";
import { UA } from "./util";
import { fetchWithDoh, dohEnabled } from "./doh";
import { cfFetchBinary } from "./cfhttp";

const SEG_PARALLEL = 7; // finish WITHIN the upstream token's ~3 min TTL —
// slower lane counts let the token die mid-job and the tail 403s forever
const SEG_TIMEOUT = 20000;
const SEG_RETRIES = 3;
const JOB_TTL = 2 * 60 * 60e3;
const STALL_MS = 75000; // no progress for this long → the token is dead

export interface DownloadJobParams {
  url: string;
  type: "hls" | "mp4";
  quality: string;
  headers: Record<string, string>;
  name: string;
  doh: boolean;
}

export interface DownloadJob {
  id: string;
  status: "queued" | "downloading" | "remuxing" | "done" | "error" | "canceled";
  message?: string;
  segmentsDone: number;
  segmentsTotal: number;
  bytes: number;
  createdAt: number;
  params: DownloadJobParams;
  /** last progress tick — the stall watchdog reads this */
  lastProgress?: number;
}

const jobs = new Map<string, DownloadJob>();

/**
 * DISK GUARD — the #1 killer of downloads was ENOSPC: an episode buffers
 * ~2x its size on the server disk (segments + remuxed MP4), and after any
 * server restart the jobs Map is empty so old downloads-tmp/<job> dirs
 * became ORPHANS that nothing ever cleaned — the disk silently filled up
 * and EVERY download died "queued → error → disappears".
 */
function tmpRoot(): string {
  return path.join(process.env.DATA_DIR || os.tmpdir(), "downloads-tmp");
}

function diskFreeBytes(): number {
  try {
    const st = fs.statfsSync(tmpRoot());
    return st.bfree * st.bsize;
  } catch {
    try {
      const st2 = fs.statfsSync(os.tmpdir());
      return st2.bfree * st2.bsize;
    } catch {
      return Number.POSITIVE_INFINITY;
    }
  }
}

/** One episode needs segments (~400 MB worst case) + the remuxed MP4
 *  (~350 MB) alive at once; refuse the job BEFORE burning any bandwidth
 *  when the disk cannot hold both. */
const MIN_FREE_TO_START = 850 * 1024 * 1024;
/** Mid-job floor — abort with a clear message before raw ENOSPC. */
const MIN_FREE_TO_CONTINUE = 250 * 1024 * 1024;

function diskTooFull(): boolean {
  return diskFreeBytes() < MIN_FREE_TO_START;
}

function diskRoomForJob(): boolean {
  return diskFreeBytes() >= MIN_FREE_TO_CONTINUE;
}

function friendlyError(e: unknown): string {
  const code = (e as NodeJS.ErrnoException)?.code || "";
  const msg = String((e as Error)?.message || e || "");
  if (code === "ENOSPC" || /no space left/i.test(msg)) {
    return "Server storage is full — try a lower quality or external storage, and retry in a few minutes (space frees automatically).";
  }
  if (code === "ENOENT") return "Temporary file was cleaned mid-job — retry";
  return msg.slice(0, 160);
}

// BOOT SWEEP: at module load no jobs exist yet — every downloads-tmp child
// is an orphan from a previous process; remove it immediately.
try {
  const root = tmpRoot();
  fs.mkdirSync(root, { recursive: true });
  for (const child of fs.readdirSync(root)) {
    try {
      fs.rmSync(path.join(root, child), { recursive: true, force: true });
    } catch {
      /* in use — the TTL sweeper retries */
    }
  }
} catch {
  /* DATA_DIR not writable — jobs surface their own error */
}

/** Max simultaneous heavy jobs — each holds ~800 MB of disk and 7 network
 *  lanes; more than 2 starve both the disk and the CDN token window. */
const MAX_CONCURRENT_JOBS = 2;
export function activeJobCount(): number {
  let n = 0;
  for (const j of jobs.values()) if (j.status === "queued" || j.status === "downloading" || j.status === "remuxing") n++;
  return n;
}

/** Pre-flight gate for POST /api/download-job — disk + concurrency. */
export function canAcceptJob(): { ok: boolean; status: number; message: string } {
  if (activeJobCount() >= MAX_CONCURRENT_JOBS) {
    return { ok: false, status: 429, message: "Download queue is full (2 jobs) — retry in a minute" };
  }
  if (diskTooFull()) {
    return { ok: false, status: 507, message: "Server storage is full — downloads resume automatically once finished jobs free their space" };
  }
  return { ok: true, status: 200, message: "" };
}


// SERVER-SIDE CONCURRENCY: whole-season downloads fire several jobs at once
// from multiple clients; more than 3 at a time thrashes the container. Extra
// jobs sit in "queued" (the client shows Queued) and start FIFO as running
// ones finish.
const MAX_ACTIVE_JOBS = 3;
const waitQueue: string[] = [];
let activeCount = 0;

function promoteQueuedJobs() {
  while (activeCount < MAX_ACTIVE_JOBS && waitQueue.length) {
    const id = waitQueue.shift() as string;
    const j = jobs.get(id);
    if (!j || j.status !== "queued") continue;
    activeCount++;
    void runJob(j).finally(() => {
      activeCount--;
      promoteQueuedJobs();
    });
  }
}

setInterval(() => {
  const cutoff = Date.now() - JOB_TTL;
  for (const [id, j] of jobs) {
    if (j.createdAt < cutoff) {
      jobs.delete(id);
      try {
        fs.rmSync(jobDir(id), { recursive: true, force: true });
      } catch {
        /* gone */
      }
    }
  }
}, 10 * 60e3).unref?.();

export function getJob(id: string): DownloadJob | undefined {
  return jobs.get(id);
}

function jobDir(id: string): string {
  return path.join(process.env.DATA_DIR || os.tmpdir(), "downloads-tmp", id);
}

function outPath(id: string): string {
  return path.join(jobDir(id), "out.mp4");
}

/* ---------------- HTTP helper ---------------- */

async function httpFetch(url: string, headers: Record<string, string>, doh: boolean, timeoutMs = SEG_TIMEOUT): Promise<Response | null> {
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const res = await fetchWithDoh(url, { headers, cache: "no-store", redirect: "follow", signal: ctrl.signal }, doh);
    // TLS-fingerprint WAFs (measured: media.settlar.io) 403 Node's undici
    // handshake while serving curl's OpenSSL one — retry the blocked shapes
    // through the binary-safe cascade with the caller's EXACT headers.
    if (res && res.ok) return res;
    if (res && (res.status === 404 || res.status === 410)) return res; // genuinely gone
    if (res && res.status !== 403 && res.status !== 503 && res.status !== 429 && res.status !== 401) {
      // other non-ok statuses (5xx upstream, 416) — surface them as-is
      if (res.status >= 400 && res.status < 500 && res.status !== 429) return res;
    }
  } catch {
    /* network failure — try the cascade */
  } finally {
    clearTimeout(t);
  }
  const alt = await cfFetchBinary(url, { headers, timeoutMs });
  if (!alt) return null;
  const r = new Response(new Uint8Array(alt.buffer), { status: alt.status });
  // preserve redirect-chain awareness for the callers' re-basing logic
  Object.defineProperty(r, "url", { value: url });
  return r;
}

/* ---------------- HLS parse ---------------- */

interface Variant {
  uri: string;
  height: number;
  bandwidth: number;
}

function parseMaster(text: string, base: string): Variant[] {
  const out: Variant[] = [];
  const lines = text.split(/\r?\n/);
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i].trim();
    if (!line.startsWith("#EXT-X-STREAM-INF")) continue;
    const res = line.match(/RESOLUTION=(\d+)x(\d+)/);
    const bw = line.match(/[BANDWIDTH]=(\d+)/);
    let j = i + 1;
    while (j < lines.length && (!lines[j].trim() || lines[j].trim().startsWith("#"))) j++;
    const uri = j < lines.length ? lines[j].trim() : "";
    if (!uri) continue;
    out.push({ uri: new URL(uri, base).toString(), height: res ? Number(res[2]) : 0, bandwidth: bw ? Number(bw[1]) : 0 });
  }
  return out;
}

function pickVariant(variants: Variant[], quality: string): Variant | null {
  if (!variants.length) return null;
  const sorted = [...variants].sort((a, b) => (b.height - a.height) || (b.bandwidth - a.bandwidth));
  const q = (quality || "auto").toLowerCase();
  if (q === "auto" || q === "best") return sorted[0];
  const target = Number(q.replace(/\D/g, ""));
  if (!target) return sorted[0];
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

async function fetchSegment(url: string, file: string, headers: Record<string, string>, doh: boolean): Promise<number> {
  for (let attempt = 0; attempt <= SEG_RETRIES; attempt++) {
    const res = await httpFetch(url, headers, doh);
    if (res && res.ok && res.body) {
      try {
        const buf = Buffer.from(await res.arrayBuffer());
        if (buf.length > 0) {
          fs.writeFileSync(file, buf);
          return buf.length;
        }
      } catch {
        /* retry */
      }
    }
    if (attempt < SEG_RETRIES) await new Promise((r) => setTimeout(r, 400 * (attempt + 1)));
  }
  return 0;
}

/* ---------------- remux ---------------- */

function ffmpegPath(): string | null {
  if (process.env.ARCAINE_DISABLE_FFMPEG === "1") return null;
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

function remuxFfmpeg(files: string[], bin: string, dest: string): Promise<boolean> {
  return new Promise((resolve) => {
    if (!files.length) return resolve(false);
    // MPEG-TS segments concatenate naturally through stdin (one continuous
    // mpegts stream — survives the concat-demuxer's per-file probe failures)
    const p = spawn(bin, ["-hide_banner", "-loglevel", "error", "-i", "pipe:0", "-c", "copy", "-f", "mp4", "-movflags", "faststart", dest], { stdio: ["pipe", "ignore", "pipe"] });
    let err = "";
    p.stderr.on("data", (d) => (err += d.toString()));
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

function transmuxMuxjsStream(files: string[]): ReadableStream<Uint8Array> | null {
  try {
    // eslint-disable-next-line @typescript-eslint/no-require-imports
    const muxjs = require("mux.js") as {
      mp4: {
        Transmuxer: new (opts?: Record<string, unknown>) => {
          push: (d: Uint8Array) => void;
          flush: () => void;
          on: (ev: string, cb: (data: unknown) => void) => void;
        };
      };
    };
    // STREAMING fallback: push+flush PER segment (mux.js buffers until
    // flush — one flush at the end would hold the whole episode in the
    // heap); the same instance keeps baseMediaDecodeTime continuity.
    let tm: {
      push: (d: Uint8Array) => void;
      flush: () => void;
      on: (ev: string, cb: (data: unknown) => void) => void;
    } | null = null;
    let idx = 0;
    let initSent = false;
    let flushed = false;
    let closed = false;
    const queue: Uint8Array[] = [];
    let controllerRef: ReadableStreamDefaultController<Uint8Array> | null = null;

    const pump = () => {
      while (queue.length && controllerRef && (controllerRef.desiredSize === null || controllerRef.desiredSize > 0)) {
        controllerRef.enqueue(queue.shift() as Uint8Array);
      }
      if (flushed && !queue.length && controllerRef && !closed) {
        closed = true;
        try {
          controllerRef.close();
        } catch {
          /* already closed */
        }
        controllerRef = null;
      }
    };

    tm = new muxjs.mp4.Transmuxer();
    tm.on("data", (data) => {
      // MEASURED mux.js shape: {initSegment: Uint8Array, data: Uint8Array}
      const seg = data as { initSegment?: Uint8Array; data?: Uint8Array };
      if (seg.initSegment && !initSent) {
        const i = seg.initSegment;
        queue.push(new Uint8Array(i.buffer, i.byteOffset, i.byteLength));
        initSent = true;
      }
      if (seg.data && seg.data.byteLength) {
        const d = seg.data;
        queue.push(new Uint8Array(d.buffer, d.byteOffset, d.byteLength));
      }
      pump();
    });

    return new ReadableStream<Uint8Array>(
      {
        start(c) {
          controllerRef = c;
          pump();
        },
        pull() {
          try {
            if (queue.length < 2) {
              if (idx < files.length) {
                const buf = fs.readFileSync(files[idx++]);
                (tm as { push: (d: Uint8Array) => void }).push(new Uint8Array(buf));
                (tm as { flush: () => void }).flush();
              } else if (idx >= files.length) {
                flushed = true;
              }
            }
          } catch {
            flushed = true;
          }
          pump();
        },
        cancel() {
          queue.length = 0;
          flushed = true;
          closed = true;
        },
      },
      { highWaterMark: 8 }
    );
  } catch {
    return null;
  }
}

/* ---------------- job runner ---------------- */

export function startJob(params: DownloadJobParams): string {
  const id = crypto.randomBytes(8).toString("hex");
  const job: DownloadJob = { id, status: "queued", segmentsDone: 0, segmentsTotal: 0, bytes: 0, createdAt: Date.now(), params, lastProgress: Date.now() };
  jobs.set(id, job);
  waitQueue.push(id);
  promoteQueuedJobs();
  return id;
}

async function runJob(job: DownloadJob): Promise<void> {
  const { url, type, quality, headers, doh } = job.params;
  const dir = jobDir(job.id);
  const dest = outPath(job.id);
  // STALL WATCHDOG: rate-limited CDNs and expired tokens stop serving
  // segments mid-job — without this the job hangs forever and the user
  // stares at a frozen progress bar. 75s without a new segment = dead
  // upstream → clean error (the client then re-resolves a FRESH token and
  // retries once automatically).
  const watchdog = setInterval(() => {
    if (job.status !== "downloading") return;
    if (Date.now() - (job.lastProgress || job.createdAt) > STALL_MS) {
      job.status = "error";
      job.message = "stream token expired — tap retry for a fresh link";
    }
  }, 5000);
  watchdog.unref?.();
  const tick = () => {
    job.lastProgress = Date.now();
  };
  try {
    fs.mkdirSync(dir, { recursive: true });
    job.status = "downloading";

    if (type === "mp4") {
      job.segmentsTotal = 1;
      tick();
      const res = await httpFetch(url, headers, doh, 600000);
      if (!res || !res.ok || !res.body) throw new Error(`upstream refused (${res ? res.status : "no response"})`);
      const buf = Buffer.from(await res.arrayBuffer());
      fs.writeFileSync(dest, buf);
      job.segmentsDone = 1;
      job.bytes = buf.length;
      job.status = "done";
      return;
    }

    // HLS pipeline
    const master = await httpFetch(url, headers, doh, 20000);
    if (!master || !master.ok) throw new Error(`playlist fetch failed (${master ? master.status : "no response"})`);
    const masterText = await master.text();
    const masterBase = master.url && master.url !== url ? master.url : url;

    let mediaUrl = masterBase;
    if (masterText.includes("#EXT-X-STREAM-INF")) {
      const chosen = pickVariant(parseMaster(masterText, masterBase), quality);
      if (!chosen) throw new Error("no variants");
      mediaUrl = chosen.uri;
    }
    const mediaRes = await httpFetch(mediaUrl, headers, doh, 20000);
    if (!mediaRes || !mediaRes.ok) throw new Error(`variant fetch failed (${mediaRes ? mediaRes.status : "no response"})`);
    const mediaText = await mediaRes.text();
    const mediaBase = mediaRes.url && mediaRes.url !== mediaUrl ? mediaRes.url : mediaUrl;

    const segments: { url: string; idx: number }[] = [];
    let initUrl: string | null = null;
    for (const raw of mediaText.split(/\r?\n/)) {
      const line = raw.trim();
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
    if (!segments.length) throw new Error("no segments");
    job.segmentsTotal = segments.length;

    // init map first (fMP4)
    const segFile = (i: number) => path.join(dir, `seg_${String(i).padStart(6, "0")}.part`);
    if (initUrl) {
      const res = await httpFetch(initUrl, headers, doh);
      if (res && res.ok) {
        fs.writeFileSync(segFile(0), Buffer.from(await res.arrayBuffer()));
        for (const s of segments) s.idx += 1;
      }
    }

    // parallel lanes
    const fetched = new Set<number>();
    let next = 0;
    const worker = async () => {
      for (;;) {
        if ((job.status as string) === "error" || (job.status as string) === "canceled") return;
        if (!diskRoomForJob()) {
          job.status = "error";
          job.message = "Server storage ran out mid-download — retry in a few minutes";
          return;
        }
        const i = next++;
        if (i >= segments.length) return;
        const segBytes = await fetchSegment(segments[i].url, segFile(segments[i].idx), headers, doh);
        if (segBytes > 0) {
          fetched.add(i);
          job.segmentsDone = fetched.size;
          job.bytes = (job.bytes || 0) + segBytes; // live byte counter (final remux size replaces it)
          tick();
        }
      }
    };
    await Promise.all(Array.from({ length: Math.min(SEG_PARALLEL, segments.length), }, worker));

    // straggler catch-up: rate-limited CDNs starve parallel lanes — re-fetch
    // EVERY missing chunk sequentially (the same one-connection pattern the
    // player itself uses)
    const missing = Array.from({ length: segments.length }, (_, i) => i).filter((i) => !fetched.has(i));
    for (const i of missing) {
      if ((job.status as string) === "error" || (job.status as string) === "canceled") break;
      for (let attempt = 0; attempt < 2 && !fetched.has(i); attempt++) {
        const segBytes = await fetchSegment(segments[i].url, segFile(segments[i].idx), headers, doh);
        if (segBytes > 0) {
          fetched.add(i);
          job.segmentsDone = fetched.size;
          job.bytes = (job.bytes || 0) + segBytes;
          tick();
        }
      }
    }
    if ((job.status as string) === "error") throw new Error(job.message || "download stalled");

    job.status = "remuxing";
    tick();
    const files = fs
      .readdirSync(dir)
      .filter((f) => f.endsWith(".part"))
      .sort()
      .map((f) => path.join(dir, f));
    if (!files.length) throw new Error("segments empty");

    if (diskFreeBytes() < 120 * 1024 * 1024) {
      throw new Error("Server storage is full — try a lower quality or external storage, and retry in a few minutes");
    }
    const bin = ffmpegPath();
    if (bin) {
      const ok = await remuxFfmpeg(files, bin, dest);
      if (ok && fs.existsSync(dest) && fs.statSync(dest).size > 0) {
        job.bytes = fs.statSync(dest).size;
        job.status = "done";
        // segments no longer needed
        for (const f of files) {
          try {
            fs.unlinkSync(f);
          } catch {
            /* ignore */
          }
        }
        clearInterval(watchdog);
        return;
      }
    }

    // pure-JS streaming fallback: transmux straight into the destination file
    const stream = transmuxMuxjsStream(files);
    if (stream) {
      const nodeStream = (await import("node:stream")).Readable.fromWeb(stream as unknown as import("node:stream/web").ReadableStream);
      await new Promise<void>((resolve, reject) => {
        const ws = fs.createWriteStream(dest);
        nodeStream.pipe(ws);
        ws.on("finish", resolve);
        ws.on("error", reject);
        nodeStream.on("error", reject);
      });
      const size = fs.existsSync(dest) ? fs.statSync(dest).size : 0;
      if (size > 0) {
        job.bytes = size;
        job.status = "done";
        for (const f of files) {
          try {
            fs.unlinkSync(f);
          } catch {
            /* ignore */
          }
        }
        clearInterval(watchdog);
        return;
      }
    }

    // last resort: concatenated TS (playable in VLC-class players)
    const raw = Buffer.concat(files.map((f) => fs.readFileSync(f)));
    if (raw.length > 0) {
      const tsDest = dest.replace(/\.mp4$/, ".ts");
      fs.writeFileSync(tsDest, raw);
      job.bytes = raw.length;
      (job as unknown as { tsOutput?: boolean }).tsOutput = true;
      job.status = "done";
      clearInterval(watchdog);
      return;
    }
    throw new Error("remux failed");
  } catch (e) {
    job.status = "error";
    job.message = friendlyError(e);
    clearInterval(watchdog);
  } finally {
    // errored jobs free their buffers FAST (a failed 400 MB job must not sit
    // on the disk while the user retries); done jobs keep their file for the
    // client hand-off window.
    const delay = job.status === "error" ? 15000 : 120000;
    setTimeout(() => {
      try {
        fs.rmSync(dir, { recursive: true, force: true });
      } catch {
        /* gone */
      }
    }, delay).unref?.();
  }
}

/** Where the finished file lives (mp4 or the last-resort ts). */
export function jobOutput(id: string): string | null {
  const job = jobs.get(id);
  if (!job || job.status !== "done") return null;
  const mp4 = outPath(id);
  if (fs.existsSync(mp4) && fs.statSync(mp4).size > 0) return mp4;
  const ts = outPath(id).replace(/\.mp4$/, ".ts");
  if (fs.existsSync(ts) && fs.statSync(ts).size > 0) return ts;
  return null;
}

export function jobFileName(job: DownloadJob): string {
  const ts = (job as unknown as { tsOutput?: boolean }).tsOutput;
  return `${job.params.name}${ts ? ".ts" : ".mp4"}`;
}
