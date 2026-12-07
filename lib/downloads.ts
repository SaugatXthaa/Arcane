import type { Media, DownloadRecord, StreamSource } from "./types";
import { getDownload, putDownload, removeDownload } from "./db";
import { downloadUrl } from "./streams";
import { useSettings } from "./stores";
/**
 * Client download manager.
 *
 * - "internal"  → fetched into OPFS (offline playback inside ARCANE, even with
 *   no network) with live progress
 * - "external"  → handed to the platform: on Android the native bridge calls
 *   the system DownloadManager (true background download with a system
 *   notification — no need to keep the app open); on iOS/web the file is
 *   saved via the browser's download pipeline ("Save to Files").
 *
 * A small queue (2 concurrent internal fetches) keeps everything responsive;
 * the server-side engine does the heavy lifting (parallel segment fetch +
 * transmux) so there are no artificial speed limits.
 */

export interface DownloadTask {
  key: string;
  mediaId: number;
  ep: number;
  title: string;
  progress: number; // 0..100
  status: "queued" | "preparing" | "downloading" | "done" | "error" | "canceled";
  message?: string;
  bytesReceived?: number;
  bytesTotal?: number;
  audio?: string; // preferred audio language for the source lane
  subs?: string; // preferred subtitle language for offline playback
  cover?: string;
}

type Listener = (tasks: DownloadTask[]) => void;
const listeners = new Set<Listener>();
const tasks = new Map<string, DownloadTask>();

function emit() {
  const snapshot = Array.from(tasks.values());
  for (const l of listeners) l(snapshot);
}

export function subscribeDownloads(l: Listener): () => void {
  listeners.add(l);
  l(Array.from(tasks.values()));
  return () => listeners.delete(l);
}

/* ---------------- queue ---------------- */

/** Concurrent internal downloads — settings-driven (2x speed = 4 lanes). */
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

function taskFor(mediaId: number, ep: number, title: string): DownloadTask {
  const key = `${mediaId}:${ep}`;
  const t = tasks.get(key) || { key, mediaId, ep, title, progress: 0, status: "queued" };
  t.title = title;
  tasks.set(key, t);
  return t;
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
  const t = tasks.get(`${mediaId}:${ep}`);
  return !!t && (t.status === "queued" || t.status === "preparing" || t.status === "downloading");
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

export async function startDownload(opts: StartDownloadOpts): Promise<void> {
  const { media, ep, source, quality, storage, fileName, audio, subs } = opts;
  const t = taskFor(media.id, ep, fileName);
  t.status = "queued";
  t.message = undefined;
  t.audio = audio;
  t.subs = subs;
  t.cover = media.cover;
  emit();

  const run = async () => {
    const url = downloadUrl(source, { name: safeName(fileName.replace(/\.mp4$/, "")), quality });
    try {
      if (storage === "external") {
        // native background download (Android shell) or browser save
        const bridge = nativeBridge();
        if (bridge) {
          const headersJson = JSON.stringify(source.headers || {});
          bridge.download(url, headersJson, `${safeName(fileName.replace(/\.mp4$/, ""))}.mp4`);
          t.status = "downloading";
          t.message = "Handed to system download";
          t.progress = 100;
          emit();
        } else {
          const a = document.createElement("a");
          a.href = url;
          a.download = `${safeName(fileName.replace(/\.mp4$/, ""))}.mp4`;
          document.body.appendChild(a);
          a.click();
          a.remove();
          t.status = "downloading";
          t.message = "Saving via browser";
          t.progress = 100;
          emit();
        }
        await putDownload({
          key: `${media.id}:${ep}`,
          mediaId: media.id,
          idMal: media.idMal ?? null,
          title: media.title.english || media.title.romaji,
          cover: media.cover,
          ep,
          quality,
          storage: "external",
          url,
          size: null,
          at: Date.now(),
          fileName: `${safeName(fileName.replace(/\.mp4$/, ""))}.mp4`,
          dlUrl: url,
          status: "done",
          kind: source.type,
          audio: audio || undefined,
          subs: subs || undefined,
        });
        return;
      }

      // internal storage: fetch with progress into OPFS (full speed — the
      // server-side engine pipes bytes unthrottled, no rate limit)
      t.status = "preparing";
      t.message = "Preparing";
      t.bytesReceived = 0;
      t.bytesTotal = 0;
      emit();
      const res = await fetch(url);
      if (!res.ok) throw new Error(`Download failed (${res.status})`);
      const total = Number(res.headers.get("content-length") || 0);
      t.status = "downloading";
      t.bytesTotal = total;
      emit();
      const root = await navigator.storage.getDirectory();
      const fh = await root.getFileHandle(`${media.id}-${ep}.mp4`, { create: true });
      const w = await fh.createWritable();
      const reader = res.body?.getReader();
      let received = 0;
      if (reader) {
        for (;;) {
          const { done, value } = await reader.read();
          if (done) break;
          if (value) {
            await w.write(value);
            received += value.byteLength;
            t.bytesReceived = received;
            t.bytesTotal = total || received; // unknown length → count up live
            if (total > 0) t.progress = Math.min(99, Math.round((received / total) * 100));
            emit();
          }
        }
      }
      await w.close();
      t.progress = 100;
      t.bytesReceived = received;
      t.bytesTotal = total || received;
      t.status = "done";
      t.message = undefined;
      emit();
      await putDownload({
        key: `${media.id}:${ep}`,
        mediaId: media.id,
        idMal: media.idMal ?? null,
        title: media.title.english || media.title.romaji,
        cover: media.cover,
        ep,
        quality,
        storage: "internal",
        url: `opfs://${media.id}-${ep}.mp4`,
        size: received || null,
        at: Date.now(),
        fileName: `${safeName(fileName.replace(/\.mp4$/, ""))}.mp4`,
        dlUrl: url,
        status: "done",
        kind: source.type,
        audio: audio || undefined,
        subs: subs || undefined,
      });
    } catch (err) {
      t.status = "error";
      t.message = (err as Error).message || "Download failed";
      emit();
    }
  };

  queue.push(run);
  pump();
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
 *  the sub/dub lane; the subtitle preference rides the record for offline
 *  playback. `from..to` batches 1, +5 or the whole season. "both" queues the
 *  dub AND sub lanes for every episode that carries both languages. */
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
  const t = tasks.get(`${mediaId}:${ep}`);
  if (t) {
    t.status = "canceled";
    emit();
  }
}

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
