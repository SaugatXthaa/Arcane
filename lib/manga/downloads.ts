"use client";

/**
 * Manga chapter download manager — multi-select, parallel, resumable.
 *
 * Every chapter becomes a client job: pages resolve server-side, then each
 * page image streams through the /api/manga-img relay into a data URL. The
 * queue persists (kv store), so interrupted jobs resume on the next launch
 * and N chapters download simultaneously (settings.mangaDownloadParallel).
 * Completed chapters land in the mangaChapters store and read fully offline.
 */

import { getMangaDownloadedChapter, putMangaDownloadedChapter, kvGet, kvPut } from "@/lib/db";
import { fetchPages } from "./client";
import type { MangaChapterRow } from "./client";

const QUEUE_KEY = "manga-dl-queue-v1";

export interface MangaDownloadTask {
  key: string; // `${sourceId}:${mangaId}:${chapterId}`
  sourceId: string;
  mangaId: string;
  mangaTitle: string;
  cover: string;
  chapterId: string;
  chapter: string;
  title?: string;
  progress: number; // 0..100 (pages downloaded)
  pagesDone: number;
  pagesTotal: number;
  status: "queued" | "downloading" | "done" | "error" | "canceled";
  message?: string;
  downloadedBytes: number;
  startedAt: number;
}

type Listener = (tasks: MangaDownloadTask[]) => void;
const listeners = new Set<Listener>();
const tasks = new Map<string, MangaDownloadTask>();

// single-instance guard (dev/HMR can double-load the module): the queue state
// lives on window so every importer sees the same map
const g = typeof window !== "undefined" ? (window as unknown as { __arcaneMangaDL?: { tasks: Map<string, MangaDownloadTask>; listeners: Set<Listener> } }) : undefined;
if (g?.__arcaneMangaDL) {
  // rebind to the existing state
  const prev = g.__arcaneMangaDL;
  for (const [k, v] of prev.tasks) tasks.set(k, v);
  for (const l of prev.listeners) listeners.add(l);
}
if (typeof window !== "undefined") {
  (window as unknown as { __arcaneMangaDL?: unknown }).__arcaneMangaDL = { tasks, listeners };
}
const running = new Set<string>();
let hydrated = false;
let pumping = false;

function emit() {
  const snapshot = Array.from(tasks.values());
  for (const l of listeners) l(snapshot);
}

export function subscribeMangaDownloads(l: Listener): () => void {
  listeners.add(l);
  l(Array.from(tasks.values()));
  return () => {
    listeners.delete(l);
  };
}

async function persistQueue() {
  const arr = Array.from(tasks.values()).filter((t) => t.status !== "done");
  await kvPut(QUEUE_KEY, JSON.stringify(arr));
}

export async function hydrateMangaQueue(): Promise<void> {
  if (hydrated) return;
  hydrated = true;
  try {
    const raw = await kvGet<string>(QUEUE_KEY);
    if (raw) {
      const arr = JSON.parse(raw) as MangaDownloadTask[];
      for (const t of arr) {
        if (t.status === "downloading" || t.status === "queued") {
          tasks.set(t.key, { ...t, status: "queued", progress: t.progress });
        } else if (t.status === "error") {
          tasks.set(t.key, t);
        }
      }
      emit();
      void pump();
    }
  } catch {
    /* corrupt queue — start clean */
  }
}

export function isMangaQueued(sourceId: string, mangaId: string, chapterId: string): boolean {
  return tasks.has(`${sourceId}:${mangaId}:${chapterId}`);
}

export function activeMangaCount(): number {
  let n = 0;
  for (const t of tasks.values()) if (t.status === "queued" || t.status === "downloading") n++;
  return n;
}

export function queueMangaChapters(
  source: string,
  manga: { id: string; title: string; cover: string },
  chapters: MangaChapterRow[],
  parallel: number,
): void {
  for (const c of chapters) {
    const key = `${source}:${manga.id}:${c.id}`;
    if (tasks.has(key)) continue;
    tasks.set(key, {
      key,
      sourceId: source,
      mangaId: manga.id,
      mangaTitle: manga.title,
      cover: manga.cover,
      chapterId: c.id,
      chapter: c.chapter,
      title: c.title,
      progress: 0,
      pagesDone: 0,
      pagesTotal: 0,
      status: "queued",
      downloadedBytes: 0,
      startedAt: Date.now(),
    });
  }
  emit();
  void persistQueue();
  void pump(parallel);
}

export function cancelMangaDownload(key: string): void {
  const t = tasks.get(key);
  if (!t) return;
  tasks.set(key, { ...t, status: "canceled", message: "Canceled" });
  running.delete(key);
  emit();
  void persistQueue();
}

export function dismissMangaTask(key: string): void {
  tasks.delete(key);
  emit();
  void persistQueue();
}

export function clearFinishedMangaTasks(): void {
  for (const [k, t] of tasks.entries()) {
    if (t.status === "done" || t.status === "canceled" || t.status === "error") tasks.delete(k);
  }
  emit();
  void persistQueue();
}

async function pump(parallel = 3): Promise<void> {
  if (pumping) return;
  pumping = true;
  try {
    const limit = Math.max(1, Math.min(6, parallel));
    while (true) {
      const next = Array.from(tasks.values())
        .filter((t) => t.status === "queued" && !running.has(t.key))
        .sort((a, b) => a.startedAt - b.startedAt);
      if (!next.length) break;
      const batch = next.slice(0, Math.max(0, limit - running.size));
      if (!batch.length) {
        await new Promise((r) => setTimeout(r, 400));
        continue;
      }
      await Promise.all(batch.map((t) => runTask(t.key)));
      await persistQueue();
    }
  } finally {
    pumping = false;
  }
}

async function runTask(key: string): Promise<void> {
  const t = tasks.get(key);
  if (!t || t.status !== "queued") return;
  running.add(key);
  tasks.set(key, { ...t, status: "downloading" });
  emit();
  try {
    // 1. resolve the page list
    const pages = await fetchPages(t.sourceId, t.chapterId, false);
    if (!pages.length) throw new Error("no pages resolved");
    // 2. fetch every page through the relay → data URL
    const dataUrls: string[] = [];
    let bytes = 0;
    const PAGE_PARALLEL = 4;
    let done = 0;
    const results = new Array<string>(pages.length);
    let cursor = 0;
    const worker = async () => {
      while (cursor < pages.length) {
        const idx = cursor++;
        if (tasks.get(key)?.status === "canceled") throw new Error("canceled");
        const url = pages[idx];
        const dataUrl = await pageToDataUrl(url);
        results[idx] = dataUrl;
        bytes += dataUrl.length;
        done++;
        tasks.set(key, {
          ...t,
          status: "downloading",
          pagesTotal: pages.length,
          pagesDone: done,
          downloadedBytes: bytes,
          progress: Math.round((done / pages.length) * 100),
        });
        if (done % 3 === 0) emit();
      }
    };
    await Promise.all(Array.from({ length: Math.min(PAGE_PARALLEL, pages.length) }, worker));
    for (const r of results) dataUrls.push(r);

    // 3. persist
    const existing = await getMangaDownloadedChapter(key);
    await putMangaDownloadedChapter({
      key,
      sourceId: t.sourceId,
      mangaId: t.mangaId,
      mangaTitle: t.mangaTitle,
      cover: t.cover,
      chapterId: t.chapterId,
      chapter: t.chapter,
      title: t.title,
      pages: dataUrls,
      pageRefs: pages,
      size: bytes,
      downloadedAt: Date.now(),
    });
    void existing;
    tasks.set(key, { ...tasks.get(key)!, status: "done", progress: 100, pagesTotal: pages.length, pagesDone: pages.length });
    emit();
  } catch (e) {
    const canceled = (e as Error).message === "canceled";
    tasks.set(key, {
      ...tasks.get(key)!,
      status: canceled ? "canceled" : "error",
      message: canceled ? "Canceled" : (e as Error).message || "download failed",
    });
    emit();
  } finally {
    running.delete(key);
  }
}

async function pageToDataUrl(url: string): Promise<string> {
  const abs = url.startsWith("http") ? url : `${location.origin}${url}`;
  const res = await fetch(abs, { cache: "force-cache" });
  if (!res.ok) throw new Error(`page fetch ${res.status}`);
  const blob = await res.blob();
  return await new Promise<string>((resolve, reject) => {
    const fr = new FileReader();
    fr.onload = () => resolve(String(fr.result));
    fr.onerror = () => reject(new Error("blob read failed"));
    fr.readAsDataURL(blob);
  });
}
