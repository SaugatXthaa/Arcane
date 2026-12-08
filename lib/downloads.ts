import type { Media, DownloadRecord, StreamSource } from "./types";
import { getDownload, putDownload, removeDownload, putDownloadBlob } from "./db";
import { useSettings } from "./stores";
import { streamsBase } from "./shell";
import { SITE_ORIGIN, resolveServers } from "./streams";
/**
 * Client download manager (job-based).
 *
 * The heavy work runs as a SERVER job (/api/download-job): playlist parse,
 * parallel segment fetch + straggler catch-up, ffmpeg/mux.js remux to MP4.
 * The platform gateway's ~120s request ceiling made the old single-request
 * download die mid-episode on slow CDNs — the job flow survives any length:
 *
 *   queued → POST /api/download-job {u,t,quality,h,name,doh} → jobId
 *   poll   → GET /api/download-job?id=… (progress: segmentsDone/Total, bytes)
 *   done   → internal: fetch /api/download-file?id=… into OPFS (offline
 *            playback inside ARCANE, even with no network)
 *            external: the Android native bridge hands the ready-file URL to
 *            the system DownloadManager (true background download with a
 *            system notification — no need to keep the app open); on web the
 *            browser's download pipeline saves it ("Save to Files").
 */

export interface DownloadTask {
  key: string;
  mediaId: number;
  ep: number;
  title: string;
  progress: number; // 0..100
  status: "queued" | "preparing" | "downloading" | "remuxing" | "saving" | "done" | "error" | "canceled";
  message?: string;
  bytesReceived?: number;
  bytesTotal?: number;
  jobId?: string;
  audio?: string; // audio lane the download was made with
  subs?: string; // preferred subtitle language for offline playback
  cover?: string;
  /** one automatic fresh-link retry already used (stall recovery) */
  retried?: boolean;
  // snapshot for relaunch re-resolution (persistent queue)
  idMal?: number | null;
  titleEnglish?: string | null;
  titleRomaji?: string;
  quality?: string;
  storage?: "internal" | "external";
  fileName?: string;
}

type Listener = (tasks: DownloadTask[]) => void;
const listeners = new Set<Listener>();
const tasks = new Map<string, DownloadTask>();

const STORE_KEY = "arcane.dlqueue.v2";
let saveTimer: ReturnType<typeof setTimeout> | null = null;

/** PERSISTENCE (fixes "queued → error → disappears"): every task change is
 *  snapshotted to localStorage; on relaunch unfinished tasks rehydrate as
 *  Queued and RESUME automatically with a freshly resolved stream link.
 *  Failed tasks stay visible with one-tap Retry + Dismiss. */
function persist() {
  if (typeof window === "undefined") return;
  if (saveTimer) return;
  saveTimer = setTimeout(() => {
    saveTimer = null;
    try {
      const rows = Array.from(tasks.values()).map((t) => ({
        key: t.key,
        mediaId: t.mediaId,
        ep: t.ep,
        title: t.title,
        progress: t.progress,
        status: t.status === "downloading" || t.status === "preparing" || t.status === "remuxing" || t.status === "saving" ? "queued" : t.status,
        bytesReceived: t.bytesReceived,
        bytesTotal: t.bytesTotal,
        audio: t.audio,
        subs: t.subs,
        cover: t.cover,
        idMal: t.idMal,
        titleEnglish: t.titleEnglish,
        titleRomaji: t.titleRomaji,
        quality: t.quality,
        storage: t.storage,
        fileName: t.fileName,
      }));
      localStorage.setItem(STORE_KEY, JSON.stringify(rows));
    } catch {
      /* storage full/private mode */
    }
  }, 250);
}

function rehydrate() {
  if (typeof window === "undefined") return;
  try {
    const raw = localStorage.getItem(STORE_KEY);
    if (!raw) return;
    const rows = JSON.parse(raw) as DownloadTask[];
    for (const r of rows) {
      if (!r || !r.key) continue;
      if (r.status === "done" || r.status === "canceled") {
        // finished transfers live in the records store — drop from the queue
        tasks.delete(r.key);
        continue;
      }
      // queued/error → keep; queued ones auto-resume below
      tasks.set(r.key, { ...r, progress: r.status === "error" ? r.progress : 0 });
      if (r.status !== "error") void resumeTask(r.key);
    }
    persist();
  } catch {
    /* corrupt snapshot */
  }
}

function emit() {
  const snapshot = Array.from(tasks.values());
  for (const l of listeners) l(snapshot);
  persist();
}

export function subscribeDownloads(l: Listener): () => void {
  listeners.add(l);
  l(Array.from(tasks.values()));
  return () => listeners.delete(l);
}

/* ---------------- native bridge (Android shell) ---------------- */

interface AnimeNativeBridge {
  download(url: string, headersJson: string, filename: string): void;
}

export function nativeBridge(): AnimeNativeBridge | null {
  if (typeof window === "undefined") return null;
  const w = window as unknown as { AnimeNative?: AnimeNativeBridge & { download: (o: unknown) => void }; AndroidNative?: AnimeNativeBridge; Capacitor?: { Plugins?: { AnimeNative?: { download: (o: Record<string, unknown>) => void } } } };
  if (w.AnimeNative?.download) {
    return { download: (url, headersJson, filename) => w.AnimeNative!.download({ url, filename, headersJson }) };
  }
  if (w.AndroidNative?.download) return w.AndroidNative;
  const cap = w.Capacitor?.Plugins?.AnimeNative;
  if (cap?.download) {
    return { download: (url, headersJson, filename) => cap.download({ url, filename, headers: JSON.parse(headersJson || "{}") }) };
  }
  return null;
}

function safeName(s: string): string {
  return s.replace(/[\\/:*?"<>|]/g, "_").slice(0, 110);
}

/* ---------------- public API ---------------- */

export function isDownloadActive(mediaId: number, ep: number): boolean {
  for (const t of tasks.values()) {
    if (t.mediaId === mediaId && t.ep === ep) {
      if (t.status === "queued" || t.status === "preparing" || t.status === "downloading" || t.status === "remuxing") return true;
    }
  }
  return false;
}

export interface StartDownloadOpts {
  media: Pick<Media, "id" | "idMal" | "title" | "cover" | "episodes"> & { title: { romaji: string; english: string | null } };
  ep: number;
  source: StreamSource;
  quality: string;
  storage: "internal" | "external";
  fileName: string;
  audio?: string;
  subs?: string;
}

function b64u(s: string): string {
  const bytes = new TextEncoder().encode(s);
  let bin = "";
  bytes.forEach((b) => (bin += String.fromCharCode(b)));
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

/** Browser-safe base64url decode (no Buffer on the client). */
function b64uDecode(s: string): string {
  const norm = s.replace(/-/g, "+").replace(/_/g, "/");
  const pad = norm.length % 4 ? norm + "=".repeat(4 - (norm.length % 4)) : norm;
  const bin = atob(pad);
  const bytes = Uint8Array.from(bin, (c) => c.charCodeAt(0));
  return new TextDecoder().decode(bytes);
}

function antiBlockDoh(): boolean {
  try {
    return !!useSettings.getState().settings.antiBlockDns;
  } catch {
    return false;
  }
}

export async function startDownload(opts: StartDownloadOpts): Promise<void> {
  const { media, ep, quality, storage, fileName, audio, subs } = opts;
  // mutable: the stall-recovery retry swaps in a freshly resolved source
  let source = opts.source;
  const t = taskFor(media.id, ep, fileName, audio);
  // snapshot for relaunch re-resolution
  t.idMal = media.idMal ?? null;
  t.titleEnglish = media.title.english;
  t.titleRomaji = media.title.romaji;
  t.quality = quality;
  t.storage = storage;
  t.fileName = fileName;
  t.status = "queued";
  t.message = undefined;
  t.progress = 0;
  t.retried = false;
  t.audio = audio;
  t.subs = subs;
  t.cover = media.cover;
  emit();

  const run = async (): Promise<void> => {
    try {
      // canceled while still sitting in the client queue → drop silently
      if ((t.status as string) === "canceled") {
        tasks.delete(t.key);
        persist();
        emit();
        return;
      }
      t.status = "preparing";
      t.message = "Preparing";
      emit();

      // UNWRAP proxy-wrapped URLs: the resolver hands every foreign stream to
      // the player as /api/proxy?u=<b64>&h=<b64-headers> (same-origin
      // playback). Downloading through the wrapper would double-hop every
      // byte through our own server — submit the UPSTREAM URL + its exact
      // headers to the job engine instead (it applies the TLS-fingerprint
      // cascade itself for WAF-guarded CDNs).
      let targetUrl = source.url;
      let targetHeaders = source.headers || {};
      try {
        if (targetUrl.includes("/api/proxy?")) {
          const q = new URL(targetUrl, typeof window !== "undefined" ? window.location.origin : SITE_ORIGIN).searchParams;
          const up = q.get("u");
          if (up) {
            targetUrl = b64uDecode(up) || targetUrl;
            const hp = q.get("h");
            if (hp) {
              try {
                targetHeaders = JSON.parse(b64uDecode(hp)) as Record<string, string>;
              } catch {
                /* keep source headers */
              }
            }
          }
        }
      } catch {
        /* fall back to the wrapped URL as-is */
      }

      // start the server job — 503 means the server's memory gate was
      // momentarily closed (resolving/warming in parallel). That is a RETRY,
      // not a failure: back off and try again before giving up.
      const body: Record<string, string> = {
        u: b64u(targetUrl),
        t: source.type,
        quality: quality || "auto",
        name: safeName(fileName.replace(/\.(mp4|ts)$/, "")),
      };
      if (Object.keys(targetHeaders).length) body.h = b64u(JSON.stringify(targetHeaders));
      if (antiBlockDoh()) body.doh = "1";
      const postJob = async (): Promise<Response> => {
        const payload = JSON.stringify(body);
        let lastRes: Response | null = null;
        for (let attempt = 0; attempt < 4; attempt++) {
          if (attempt > 0) await new Promise((r) => setTimeout(r, attempt * 5000));
          const res = await fetch(`${streamsBase()}/api/download-job`, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: payload,
          });
          if (res.status !== 503) return res;
          lastRes = res;
          if (t.status === "canceled") return res;
          t.status = "queued";
          t.message = "Server busy — retrying";
          emit();
        }
        return lastRes!;
      };
      const res = await postJob();
      if (!res.ok) throw new Error(`Download failed (${res.status})`);
      const { id } = (await res.json()) as { id: string };
      t.jobId = id;
      t.status = "downloading";
      t.message = undefined;
      emit();

      // poll until done — transient status-poll failures (network blip, 502,
      // proxy hiccup) are TOLERATED while the server job keeps running; only
      // a sustained failure surface errors to the user
      let pollFails = 0;
      for (;;) {
        await new Promise((r) => setTimeout(r, 1200));
        if ((t.status as string) === "canceled") {
          // tell the server to stop pulling segments for the abandoned job
          try {
            await fetch(`${streamsBase()}/api/download-job`, {
              method: "POST",
              headers: { "Content-Type": "application/json" },
              body: JSON.stringify({ cancel: id }),
            });
          } catch {
            /* best effort */
          }
          tasks.delete(t.key);
          persist();
          emit();
          return;
        }
        let st: Response;
        try {
          st = await fetch(`${streamsBase()}/api/download-job?id=${id}`);
        } catch {
          if (++pollFails > 10) throw new Error("Connection lost — check your network and tap retry");
          continue;
        }
        if (!st.ok) {
          if (++pollFails > 10) throw new Error(`Download failed (${st.status})`);
          continue;
        }
        pollFails = 0;
        let j: { status: string; message?: string; segmentsDone: number; segmentsTotal: number; bytes: number };
        try {
          j = (await st.json()) as { status: string; message?: string; segmentsDone: number; segmentsTotal: number; bytes: number };
        } catch {
          continue; // truncated poll response — keep polling
        }
        if (j.status === "error") {
          // STALLED UPSTREAM (expired stream token / rate-limited CDN): the
          // server job can't mint a fresh token itself — re-resolve the
          // episode and retry ONCE with a brand-new link.
          const stall = /token expired|stopped serving/i.test(j.message || "");
          if (stall && !t.retried) {
            t.retried = true;
            t.message = "Link expired — refreshing";
            emit();
            // CDNs throttle by IP+window (~300 segments); a fresh token on a
            // cooled-down window succeeds. Wait one throttle period, then
            // re-resolve and restart ONCE.
            await new Promise((r) => setTimeout(r, 20000));
            try {
              const { resolveServers } = await import("./streams");
              const fresh = await resolveServers(media, ep, useSettings.getState().settings, true);
              const pick =
                fresh.servers.find((s) => s.audio === (audio as "sub" | "hardsub" | "dub")) || fresh.servers[0];
              if (pick) {
                source = pick.source;
                return run();
              }
            } catch {
              /* fall through to the normal error */
            }
          }
          throw new Error(friendlyJobError(j.message || "Download failed"));
        }
        if (j.status === "done") {
          t.bytesTotal = j.bytes || t.bytesTotal;
          break;
        }
        if (j.status === "remuxing") {
          t.status = "remuxing";
          t.message = "Converting to MP4";
          t.progress = 95;
        } else {
          t.status = "downloading";
          if (j.segmentsTotal > 0) t.progress = Math.min(94, Math.round((j.segmentsDone / j.segmentsTotal) * 94));
        }
        emit();
      }

      const fileUrl = `${streamsBase()}/api/download-file?id=${id}`;
      const finalName = safeName(fileName.replace(/\.(mp4|ts)$/, ""));

      const recordKey = laneKey(media.id, ep, audio);
      const storageKey = `${media.id}-${ep}${laneOf(audio) === "dub" ? "-dub" : ""}`;

      if (storage === "external") {
        const bridge = nativeBridge();
        if (bridge) {
          // hand the READY file to the system DownloadManager (background,
          // notification, no app open needed — Movies/ARCANE)
          bridge.download(fileUrl, "{}", `${finalName}.mp4`);
          t.status = "done";
          t.message = "Saved by system download";
          t.progress = 100;
          emit();
        } else {
          const a = document.createElement("a");
          a.href = fileUrl;
          a.download = `${finalName}.mp4`;
          document.body.appendChild(a);
          a.click();
          a.remove();
          t.status = "done";
          t.message = "Saving via browser";
          t.progress = 100;
          emit();
        }
        await putDownload({
          key: recordKey,
          mediaId: media.id,
          idMal: media.idMal ?? null,
          title: media.title.english || media.title.romaji,
          cover: media.cover,
          ep,
          quality,
          storage: "external",
          url: fileUrl,
          size: t.bytesTotal || null,
          at: Date.now(),
          fileName: `${finalName}.mp4`,
          dlUrl: fileUrl,
          status: "done",
          kind: source.type,
          audio: audio || undefined,
          subs: subs || undefined,
        });
        tasks.delete(t.key); // finished — lives in the library now
        persist();
        emit();
        return;
      }

      // internal storage: fetch the finished MP4 with byte progress into OPFS
      // (Chromium/Android). Shells WITHOUT the File System Access API — the
      // iOS WKWebView shell, private-mode browsers — threw right here and
      // every download ended "failed". Those now stream into IndexedDB and
      // play offline from an object URL.
      t.status = "saving";
      t.message = "Finalizing";
      t.bytesReceived = 0;
      t.progress = Math.max(t.progress, 95);
      emit();
      const fres = await fetch(fileUrl);
      if (!fres.ok) throw new Error(`Download failed (${fres.status})`);
      const total = Number(fres.headers.get("content-length") || t.bytesTotal || 0);
      t.bytesTotal = total;
      emit();

      const recordBase = {
        key: recordKey,
        mediaId: media.id,
        idMal: media.idMal ?? null,
        title: media.title.english || media.title.romaji,
        cover: media.cover,
        ep,
        quality,
        storage: "internal" as const,
        size: null as number | null,
        at: Date.now(),
        fileName: `${finalName}.mp4`,
        dlUrl: fileUrl,
        status: "done" as const,
        kind: source.type,
        audio: audio || undefined,
        subs: subs || undefined,
      };

      let opfsOk = false;
      let received = 0;
      // Probe OPFS FIRST — if the handle can't even be created there is no
      // point consuming the network stream; a fresh fetch can feed IDB.
      let opfsWriter: FileSystemWritableFileStream | null = null;
      try {
        if (typeof navigator.storage?.getDirectory !== "function") throw new Error("opfs-unavailable");
        const root = await navigator.storage.getDirectory();
        const fh = await root.getFileHandle(`${storageKey}.mp4`, { create: true });
        opfsWriter = await fh.createWritable();
      } catch {
        opfsWriter = null;
      }

      const readInto = async (res: Response, sink: (chunk: Uint8Array) => Promise<void>): Promise<number> => {
        const reader = res.body?.getReader();
        if (!reader) throw new Error("no-stream");
        let n = 0;
        for (;;) {
          const { done, value } = await reader.read();
          if (done) break;
          if (value) {
            await sink(value);
            n += value.byteLength;
            t.bytesReceived = n;
            t.bytesTotal = total || n;
            if (total > 0) t.progress = Math.min(99, Math.round((n / total) * 100));
            emit();
          }
        }
        return n;
      };

      if (opfsWriter) {
        try {
          received = await readInto(fres, async (chunk) => {
            await opfsWriter!.write(chunk as Uint8Array<ArrayBuffer>);
          });
          await opfsWriter.close();
          opfsWriter = null;
          opfsOk = true;
        } catch {
          // OPFS died MID-STREAM (quota, eviction): the response body is
          // consumed — re-fetch the finished file from the server job and
          // finish the save through IndexedDB below.
          opfsOk = false;
          try {
            await opfsWriter?.abort?.();
          } catch {
            /* already closed */
          }
          opfsWriter = null;
        }
      }

      if (opfsOk) {
        t.progress = 100;
        t.bytesReceived = received;
        t.bytesTotal = total || received;
        t.status = "done";
        t.message = undefined;
        emit();
        await putDownload({
          ...recordBase,
          url: `opfs://${storageKey}.mp4`,
          size: received || null,
        });
        tasks.delete(t.key); // finished — lives in the library now
        persist();
        emit();
      } else {
        // IndexedDB fallback: accumulate the MP4 as a Blob (iOS shell path)
        const idbRes = opfsWriter === null && received === 0 && !opfsOk && fres.body && !fres.bodyUsed ? fres : await fetch(fileUrl);
        if (!idbRes.ok) throw new Error(`Download failed (${idbRes.status})`);
        const chunks: Uint8Array[] = [];
        received = await readInto(idbRes, async (chunk) => {
          chunks.push(chunk);
        });
        const blob = new Blob(chunks as BlobPart[], { type: "video/mp4" });
        await putDownloadBlob(recordKey, blob);
        t.progress = 100;
        t.bytesReceived = received;
        t.bytesTotal = total || received;
        t.status = "done";
        t.message = undefined;
        emit();
        await putDownload({
          ...recordBase,
          url: `idb://${storageKey}.mp4`,
          size: received || null,
        });
        tasks.delete(t.key); // finished — lives in the library now
        persist();
        emit();
      }
    } catch (err) {
      if ((t.status as string) === "canceled") {
        tasks.delete(t.key);
        persist();
        emit();
        return;
      }
      t.status = "error";
      t.message = (err as Error).message || "Download failed";
      emit();
    }
  };

  queue.push(run);
  pump();
}

/** Audio lane of a task/record — "both" collapses to "sub" (the season
 *  batcher queues explicit lanes per episode). */
function laneOf(audio?: string): string {
  const a = (audio || "sub").toLowerCase();
  return a.startsWith("both") ? "sub" : a || "sub";
}

/** Stable key for one (episode, audio-lane) download. sub/hardsub keep the
 *  legacy `${mediaId}:${ep}` key (all existing lookups keep working); the
 *  dub lane gets its own key so "Both" downloads NEVER reset each other
 *  mid-flight and each lane gets its own record + blob + OPFS file. */
function laneKey(mediaId: number, ep: number, audio?: string): string {
  const lane = laneOf(audio);
  return lane === "dub" ? `${mediaId}:${ep}:dub` : `${mediaId}:${ep}`;
}

function taskFor(mediaId: number, ep: number, title: string, audio?: string): DownloadTask {
  const key = laneKey(mediaId, ep, audio);
  const t = tasks.get(key) || { key, mediaId, ep, title, progress: 0, status: "queued" };
  t.title = title;
  tasks.set(key, t);
  return t;
}

/* ---------------- queue (client-side lanes only) ---------------- */

/** Concurrent download pipelines — settings-driven. */
function maxParallel(): number {
  try {
    const n = useSettings.getState().settings.dlParallel;
    return Number.isFinite(n) && n >= 1 ? Math.min(6, n) : 4;
  } catch {
    return 4;
  }
}

const queue: Array<() => Promise<void>> = [];
let running = 0;

function pump() {
  const cap = maxParallel();
  while (running < cap && queue.length) {
    const job = queue.shift();
    if (!job) return;
    running++;
    job()
      .catch(() => {})
      .finally(() => {
        running--;
        pump();
      });
  }
}

function friendlyJobError(msg: string): string {
  if (/busy/i.test(msg)) return "Server is busy — tap retry in a minute";
  if (/token expired|stopped serving|expired/i.test(msg)) return "Stream link expired — tap retry for a fresh link";
  if (/playlist|variant/i.test(msg)) return "Stream unreachable right now — tap retry";
  return msg;
}

const qualityNumOf = (q: string) => Number(String(q).replace(/\D/g, "")) || 0;

/** Pick the best source for (quality, audio lane) from a resolved list —
 *  falls back to the highest quality the episode actually carries. */
export function pickDownloadSource(list: StreamSource[], quality: string, audio?: string): StreamSource | null {
  const cands = list.filter((s) => s.type === "mp4" || s.type === "hls");
  const wantBoth = (audio || "").toLowerCase().startsWith("both");
  const lang = wantBoth ? "sub" : audio || "sub";
  const matching = cands.filter((c) => srcMatchesAudio(c, lang));
  const pool = matching.length ? matching : cands;
  if (!pool.length) return null;
  let chosen = !quality || quality === "auto" || quality === "best" ? pool[0] : pool.find((c) => c.quality === quality);
  if (!chosen) chosen = [...pool].sort((a, b) => qualityNumOf(b.quality) - qualityNumOf(a.quality))[0];
  return chosen;
}

/** Re-resolve a FRESH stream link for this task and re-pick by quality/lane. */
async function retryWithFreshSource(t: DownloadTask, opts: { quality: string; audio?: string }): Promise<StreamSource | null> {
  try {
    const media = {
      id: t.mediaId,
      idMal: t.idMal ?? null,
      title: { romaji: t.titleRomaji || t.title, english: t.titleEnglish ?? null },
      cover: t.cover || "",
      episodes: undefined as unknown as number,
    };
    const settings = useSettings.getState().settings;
    const fresh = await resolveServers(media, t.ep, settings, true);
    return pickDownloadSource(fresh.servers.map((s) => s.source), opts.quality, opts.audio);
  } catch {
    return null;
  }
}

/** Relaunch-resume: re-resolve a fresh source and run the stored task. */
async function resumeTask(key: string): Promise<void> {
  const t = tasks.get(key);
  if (!t || !t.storage || !t.fileName) return;
  queue.push(async () => {
    if (t.status !== "queued") return;
    const fresh = await retryWithFreshSource(t, { quality: t.quality || "auto", audio: t.audio });
    if (!fresh) {
      t.status = "error";
      t.message = "Could not refresh the stream link — tap retry";
      emit();
      return;
    }
    await rerunTask(t, fresh);
  });
  pump();
}

/** Manual Retry from the Failed list: fresh link, same options. */
export async function retryDownload(key: string): Promise<void> {
  const t = tasks.get(key);
  if (!t) return;
  t.status = "queued";
  t.message = undefined;
  t.progress = 0;
  t.retried = false;
  emit();
  await resumeTask(key);
}

/** Run a stored task with a fresh source (shared by resume + retry). */
async function rerunTask(t: DownloadTask, source: StreamSource): Promise<void> {
  await startDownload({
    media: {
      id: t.mediaId,
      idMal: t.idMal ?? null,
      title: { romaji: t.titleRomaji || t.title, english: t.titleEnglish ?? null },
      cover: t.cover || "",
      episodes: undefined as unknown as number,
    },
    ep: t.ep,
    source,
    quality: t.quality || "auto",
    storage: (t.storage as "internal" | "external") || "internal",
    fileName: t.fileName || `${t.title} - EP${t.ep}.mp4`,
    audio: t.audio,
    subs: t.subs,
  });
}

/** Audio-lane matcher: explicit `audio` tag first, label second. "sub" and
 *  "hardsub" fall back across the sub-family; "dub" (legacy "english") is
 *  exact. */
export function srcMatchesAudio(c: StreamSource, lang: string): boolean {
  const want = String(lang || "sub").toLowerCase();
  if (want.startsWith("d") || want.startsWith("e")) {
    if (c.audio) return c.audio === "dub";
    const hay = `${c.label || ""}`.toLowerCase();
    return /\bdub(s|bed)?\b|\benglish\b|\beng\b/.test(hay);
  }
  if (c.audio) return c.audio === want || (want === "hardsub" && c.audio === "sub") || (want === "sub" && c.audio === "hardsub");
  const hay = `${c.label || ""}`.toLowerCase();
  const isDub = /\bdub(s|bed)?\b|\benglish\b|\beng\b/.test(hay);
  return !isDub;
}

/** Download every episode: pick the chosen quality per episode, falling back
 *  to the highest quality each episode actually has. Audio preference picks
 *  the sub/hardsub/dub lane; the subtitle preference rides the record for
 *  offline playback. `from..to` batches 1, +5 or the whole season. "both"
 *  queues the dub AND sub lanes for every episode that carries both. */
export async function downloadAllEpisodes(
  media: StartDownloadOpts["media"],
  total: number,
  quality: string,
  storage: "internal" | "external",
  resolveFor: (ep: number) => Promise<{ sources: StreamSource[] }>,
  onProgress?: (done: number, totalEps: number, currentEp: number) => void,
  opts?: { from?: number; to?: number; audio?: string; subs?: string }
): Promise<void> {
  const qualityNum = (q: string) => Number(String(q).replace(/\D/g, "")) || 0;
  const from = Math.max(1, opts?.from ?? 1);
  const to = Math.min(total, opts?.to ?? total);
  let done = 0;
  const count = Math.max(0, to - from + 1);
  const wantBoth = (opts?.audio || "").toLowerCase().startsWith("both");
  const pickFor = (lang: string, list: StreamSource[]): StreamSource | null => {
    const matching = list.filter((c) => srcMatchesAudio(c, lang));
    const pool = matching.length ? matching : list;
    if (!pool.length) return null;
    let chosen = quality === "auto" ? pool[0] : pool.find((c) => c.quality === quality);
    if (!chosen) chosen = [...pool].sort((a, b) => qualityNum(b.quality) - qualityNum(a.quality))[0];
    return chosen;
  };
  for (let ep = from; ep <= to; ep++) {
    try {
      const { sources } = await resolveFor(ep);
      const cands = sources.filter((s) => s.type === "mp4" || s.type === "hls");
      if (!cands.length) {
        done++;
        onProgress?.(done, count, ep);
        continue;
      }
      if (wantBoth) {
        // multi-lane: queue the dub AND the sub when the episode carries them
        const dub = pickFor("dub", cands);
        const sub = pickFor("sub", cands);
        const seen = new Set<string>();
        const suffix = (lang: string) => (lang === "dub" ? " - Dub" : " - Sub");
        for (const [lang, src] of [["dub", dub], ["sub", sub]] as const) {
          if (!src || seen.has(src.url)) continue;
          seen.add(src.url);
          const fileName = `${(media.title.english || media.title.romaji).replace(/[\\/:*?"<>|]/g, "")} - EP${ep}${seen.size > 1 || (dub && sub) ? suffix(lang) : ""}.mp4`;
          await startDownload({ media, ep, source: src, quality: src.quality, storage, fileName, audio: lang, subs: opts?.subs });
        }
      } else {
        const chosen = pickFor(opts?.audio || "sub", cands);
        if (!chosen) {
          done++;
          onProgress?.(done, count, ep);
          continue;
        }
        const fileName = `${(media.title.english || media.title.romaji).replace(/[\\/:*?"<>|]/g, "")} - EP${ep}.mp4`;
        await startDownload({ media, ep, source: chosen, quality: chosen.quality, storage, fileName, audio: opts?.audio, subs: opts?.subs });
      }
    } catch {
      /* keep going through the list */
    }
    done++;
    onProgress?.(done, count, ep);
  }
}

export function cancelDownload(mediaId: number, ep: number): void {
  // every audio lane of this episode, whatever key scheme it carries
  let touched = false;
  for (const t of tasks.values()) {
    if (t.mediaId === mediaId && t.ep === ep) {
      t.status = "canceled";
      touched = true;
    }
  }
  if (touched) emit();
}

/** Drop a finished/failed task card from the Downloads screen (session view). */
export function dismissDownloadTask(key: string): void {
  tasks.delete(key);
  emit();
}

export const dismissDownload = dismissDownloadTask;

export async function deleteDownloadRecord(key: string): Promise<void> {
  await removeDownload(key);
}

export async function hasDownload(mediaId: number, ep: number): Promise<DownloadRecord | undefined> {
  return getDownload(mediaId, ep);
}

export function useDlWifiOnly(): boolean {
  try {
    return useSettings.getState().settings.dlWifiOnly;
  } catch {
    return false;
  }
}

// boot: restore unfinished downloads (they resume with fresh links)
rehydrate();
