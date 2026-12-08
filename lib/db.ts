import { openDB, type IDBPDatabase } from "idb";
import type { DownloadRecord, HistoryEntry, ListEntry, Settings } from "./types";
import { DEFAULT_SETTINGS } from "./types";

const DB_NAME = "anime-app";
// v4: downloadBlobs — video blobs for shells without the File System Access
// API (the iOS WKWebView shell has no OPFS; downloads saved there land in
// IndexedDB instead and play from object URLs).
const DB_VERSION = 4;

const EXPECTED_STORES = ["list", "history", "kv", "cache", "likes", "follows", "notifs", "downloads", "mangaLib", "mangaHistory", "downloadBlobs", "mangaChapters", "mangaStats"] as const;

let dbp: Promise<IDBPDatabase> | null = null;

function openSchema(): Promise<IDBPDatabase> {
  return openDB(DB_NAME, DB_VERSION, {
    upgrade(db) {
      // idempotent: runs for fresh installs AND for upgrades from any older version
      if (!db.objectStoreNames.contains("list")) {
        const s = db.createObjectStore("list", { keyPath: "mediaId" });
        s.createIndex("status", "status");
      }
      if (!db.objectStoreNames.contains("history")) {
        const s = db.createObjectStore("history", { keyPath: "key" });
        s.createIndex("watchedAt", "watchedAt");
      }
      if (!db.objectStoreNames.contains("kv")) {
        db.createObjectStore("kv");
      }
      if (!db.objectStoreNames.contains("cache")) {
        db.createObjectStore("cache");
      }
      if (!db.objectStoreNames.contains("likes")) {
        db.createObjectStore("likes");
      }
      if (!db.objectStoreNames.contains("follows")) {
        db.createObjectStore("follows");
      }
      if (!db.objectStoreNames.contains("notifs")) {
        db.createObjectStore("notifs");
      }
      if (!db.objectStoreNames.contains("downloads")) {
        const s = db.createObjectStore("downloads", { keyPath: "key" });
        s.createIndex("at", "at");
      }
      if (!db.objectStoreNames.contains("mangaLib")) {
        db.createObjectStore("mangaLib", { keyPath: "id" });
      }
      if (!db.objectStoreNames.contains("mangaHistory")) {
        db.createObjectStore("mangaHistory", { keyPath: "id" });
      }
      if (!db.objectStoreNames.contains("mangaChapters")) {
        db.createObjectStore("mangaChapters", { keyPath: "key" });
      }
      if (!db.objectStoreNames.contains("mangaStats")) {
        db.createObjectStore("mangaStats", { keyPath: "id" });
      }
      if (!db.objectStoreNames.contains("downloadBlobs")) {
        db.createObjectStore("downloadBlobs");
      }
    },
  });
}

function getDB(): Promise<IDBPDatabase> {
  if (!dbp) {
    dbp = openSchema().then(async (d) => {
      // self-heal: if a corrupted install is still missing stores, recreate the
      // database once instead of crashing on every call
      const missing = EXPECTED_STORES.some((s) => !d.objectStoreNames.contains(s));
      if (missing) {
        d.close();
        await new Promise<void>((resolve) => {
          const del = indexedDB.deleteDatabase(DB_NAME);
          del.onsuccess = del.onerror = del.onblocked = () => resolve();
        });
        return openSchema();
      }
      return d;
    });
  }
  return dbp;
}

export const TTL = { TINY: 5 * 60e3, SHORT: 30 * 60e3, MEDIUM: 2 * 60 * 60e3, LONG: 6 * 60 * 60e3, VERY_LONG: 7 * 24 * 60 * 60e3 };

// ---------- cache ----------
export async function cacheGet<T>(key: string): Promise<T | null> {
  try {
    const d = await (await getDB()).get("cache", key);
    if (!d) return null;
    if (d.exp < Date.now()) return null;
    return d.value as T;
  } catch {
    return null;
  }
}

/** Stale-aware read: returns the cached value even when its TTL has passed,
 *  as long as it is younger than `maxAge` — used for stale-while-revalidate
 *  so pages render INSTANTLY from the last good copy while a fresh fetch
 *  runs in the background. */
export async function cacheGetStale<T>(key: string, maxAge: number): Promise<T | null> {
  try {
    const d = await (await getDB()).get("cache", key);
    if (!d) return null;
    if (d.exp + maxAge < Date.now()) return null;
    return d.value as T;
  } catch {
    return null;
  }
}

export async function cacheSet(key: string, value: unknown, ttl: number): Promise<void> {
  try {
    // the cache store is out-of-line keyed: the KEY must be passed as the
    // third idb argument. Omitting it threw DataError on every write and the
    // try/catch swallowed it — the whole catalog cache silently never worked
    // (every page re-fetched AniList: the "content loading too slow" report).
    await (await getDB()).put("cache", { value, exp: Date.now() + ttl }, key);
  } catch {
    /* storage full or blocked */
  }
}

// ---------- settings ----------
export async function loadSettings(): Promise<Settings> {
  try {
    const s = (await (await getDB()).get("kv", "settings")) as (Record<string, unknown> & { theme?: Settings["theme"] }) | undefined;
    const merged = { ...DEFAULT_SETTINGS, ...(s || {}) } as Settings;
    // ONE-TIME theme migration: installs saved before the black-first
    // default carry theme:"system", whose light-scheme resolution flipped
    // every tab WHITE after hydration (the "white screens with visible text
    // in all tabs" report). Coerce those once; an explicit later choice in
    // Settings › Appearance is respected from then on.
    if (s && s.theme === "system" && !("migratedTheme" in s)) {
      merged.theme = "dark";
      const persist = { ...(s as object), theme: "dark" as const, migratedTheme: true };
      void (async () => {
        try {
          await (await getDB()).put("kv", persist, "settings");
        } catch {
          /* best effort */
        }
      })();
    }
    return merged;
  } catch {
    return { ...DEFAULT_SETTINGS };
  }
}

export async function saveSettings(s: Settings): Promise<void> {
  await (await getDB()).put("kv", s, "settings");
}

// ---------- my list ----------
export async function getList(): Promise<ListEntry[]> {
  return (await (await getDB()).getAll("list")) as ListEntry[];
}

export async function getListEntry(mediaId: number): Promise<ListEntry | undefined> {
  return (await (await getDB()).get("list", mediaId)) as ListEntry | undefined;
}

export async function putListEntry(e: ListEntry): Promise<void> {
  await (await getDB()).put("list", e);
}

export async function removeListEntry(mediaId: number): Promise<void> {
  await (await getDB()).delete("list", mediaId);
}

// ---------- history ----------
export async function upsertHistory(e: HistoryEntry): Promise<void> {
  await (await getDB()).put("history", e);
}

export async function getHistory(): Promise<HistoryEntry[]> {
  const all = (await (await getDB()).getAll("history")) as HistoryEntry[];
  return all.sort((a, b) => b.watchedAt - a.watchedAt);
}

export async function getHistoryEntry(mediaId: number, ep: number): Promise<HistoryEntry | undefined> {
  return (await (await getDB()).get("history", `${mediaId}:${ep}`)) as HistoryEntry | undefined;
}

export async function removeHistory(key: string): Promise<void> {
  await (await getDB()).delete("history", key);
}

export async function clearHistory(): Promise<void> {
  await (await getDB()).clear("history");
}

// ---------- likes ----------
export async function getLikeState(mediaId: number, ep: number): Promise<"like" | "dislike" | null> {
  const v = await (await getDB()).get("likes", `${mediaId}:${ep}`);
  return (v as "like" | "dislike" | null) || null;
}

export async function setLikeState(mediaId: number, ep: number, state: "like" | "dislike" | null): Promise<void> {
  const d = await getDB();
  if (state === null) await d.delete("likes", `${mediaId}:${ep}`);
  else await d.put("likes", state, `${mediaId}:${ep}`);
}

/** Count every liked episode — powers the You-tab "Liked episodes" row.
 *  Uses the same idb-wrapped getAll path as every other store read: the raw
 *  openCursor() transaction hung forever on cold page loads (the "You" tab
 *  never got its liked-episodes count and the whole shelf loader stalled). */
export async function countLikes(): Promise<number> {
  try {
    const all = (await (await getDB()).getAll("likes")) as unknown as string[];
    return all.filter((v) => v === "like").length;
  } catch {
    return 0;
  }
}

// ---------- follows (studio subscribe) ----------
export async function isFollowing(studio: string): Promise<boolean> {
  return !!(await (await getDB()).get("follows", studio));
}

export async function setFollowing(studio: string, on: boolean): Promise<void> {
  const d = await getDB();
  if (on) await d.put("follows", Date.now(), studio);
  else await d.delete("follows", studio);
}

// ---------- notifications seen ----------
export async function getNotifSeen(): Promise<Record<string, number>> {
  const v = await (await getDB()).get("kv", "notifSeen");
  return (v as Record<string, number>) || {};
}

export async function setNotifSeen(map: Record<string, number>): Promise<void> {
  await (await getDB()).put("kv", map, "notifSeen");
}

// ---------- generic kv (local comments etc.) ----------
export async function kvGet<T>(key: string): Promise<T | null> {
  try {
    return ((await (await getDB()).get("kv", key)) as T) || null;
  } catch {
    return null;
  }
}

export async function kvPut(key: string, value: unknown): Promise<void> {
  await (await getDB()).put("kv", value, key);
}

// ---------- downloads ----------
export async function getDownloads(): Promise<DownloadRecord[]> {
  const all = (await (await getDB()).getAll("downloads")) as DownloadRecord[];
  return all.sort((a, b) => b.at - a.at);
}

export async function getDownload(mediaId: number, ep: number): Promise<DownloadRecord | undefined> {
  const db = await getDB();
  const primary = (await db.get("downloads", `${mediaId}:${ep}`)) as DownloadRecord | undefined;
  if (primary) return primary;
  // dub-lane-only downloads ("Both" audio) live under the suffixed key
  return (await db.get("downloads", `${mediaId}:${ep}:dub`)) as DownloadRecord | undefined;
}

export async function putDownload(r: DownloadRecord): Promise<void> {
  await (await getDB()).put("downloads", r);
}

export async function removeDownload(key: string): Promise<void> {
  await (await getDB()).delete("downloads", key);
  await (await getDB()).delete("downloadBlobs", key);
}

// ---------- download blobs (offline playback without OPFS — iOS shell) ----------
export async function putDownloadBlob(key: string, blob: Blob): Promise<void> {
  await (await getDB()).put("downloadBlobs", blob, key);
}

export async function getDownloadBlob(key: string): Promise<Blob | undefined> {
  try {
    return (await (await getDB()).get("downloadBlobs", key)) as Blob | undefined;
  } catch {
    return undefined;
  }
}

// ---------- search history ----------
export async function getSearchHistory(): Promise<string[]> {
  return ((await (await getDB()).get("kv", "searchHistory")) as string[]) || [];
}

export async function addSearchHistory(q: string): Promise<void> {
  const cur = await getSearchHistory();
  const next = [q, ...cur.filter((x) => x.toLowerCase() !== q.toLowerCase())].slice(0, 20);
  await (await getDB()).put("kv", next, "searchHistory");
}

export async function removeSearchHistory(q: string): Promise<void> {
  const cur = await getSearchHistory();
  await (await getDB()).put("kv", cur.filter((x) => x !== q), "searchHistory");
}

export async function clearSearchHistory(): Promise<void> {
  await (await getDB()).put("kv", [] as string[], "searchHistory");
}

// ---------- export / import ----------
export interface Backup {
  version: 1;
  exportedAt: number;
  list: ListEntry[];
  history: HistoryEntry[];
  likes: [string, "like" | "dislike"][];
  follows: [string, number][];
  settings: Partial<Settings>;
}

export async function exportBackup(): Promise<Backup> {
  const d = await getDB();
  const list = await d.getAll("list");
  const history = await d.getAll("history");
  const likeKeys = await d.getAllKeys("likes");
  const likes = (await Promise.all(likeKeys.map(async (k) => [k, await d.get("likes", k)] as [string, "like" | "dislike"])));
  const followKeys = await d.getAllKeys("follows");
  const follows = (await Promise.all(followKeys.map(async (k) => [k, await d.get("follows", k)] as [string, number])));
  const settings = await d.get("kv", "settings");
  return { version: 1, exportedAt: Date.now(), list, history, likes, follows, settings: settings || {} };
}

export async function importBackup(b: Backup): Promise<{ list: number; history: number }> {
  const d = await getDB();
  let list = 0;
  let history = 0;
  if (Array.isArray(b.list)) for (const e of b.list) { await d.put("list", e); list++; }
  if (Array.isArray(b.history)) for (const e of b.history) { await d.put("history", e); history++; }
  if (Array.isArray(b.likes)) for (const [k, v] of b.likes) await d.put("likes", v, k);
  if (Array.isArray(b.follows)) for (const [k, v] of b.follows) await d.put("follows", v, k);
  if (b.settings) {
    const cur = await loadSettings();
    await saveSettings({ ...cur, ...b.settings });
  }
  return { list, history };
}

export async function clearList(): Promise<void> {
  await (await getDB()).clear("list");
}

export async function resetAll(): Promise<void> {
  const d = await getDB();
  await Promise.all([d.clear("list"), d.clear("history"), d.clear("likes"), d.clear("follows"), d.clear("cache"), d.clear("notifs"), d.clear("downloads"), d.clear("downloadBlobs"), d.clear("kv")]);
}

export async function storageEstimate(): Promise<{ usage: number; quota: number }> {
  try {
    const e = await navigator.storage.estimate();
    return { usage: e.usage || 0, quota: e.quota || 0 };
  } catch {
    return { usage: 0, quota: 0 };
  }
}

// ---------- manga (MangaDex) library + reading history ----------

export interface MangaLibEntry {
  id: string; // MangaDex manga uuid, or a source-local id for other engines
  title: string;
  cover: string; // uploads.mangadex.org cover url
  addedAt: number;
  al?: number; // AniList id when linked
  sourceId?: string; // multi-source engine origin (mangadex:all, madara:…, …)
}

export interface MangaHistoryEntry {
  id: string; // manga uuid, or a source-local id for other engines
  title: string;
  cover: string;
  chapterId: string;
  chapterNumber: string;
  page: number; // page index the reader stopped on
  total: number;
  updatedAt: number;
  sourceId?: string; // multi-source engine origin
}

export async function getMangaLibrary(): Promise<MangaLibEntry[]> {
  const all = await (await getDB()).getAll("mangaLib");
  return (all as MangaLibEntry[]).sort((a, b) => b.addedAt - a.addedAt);
}

export async function getMangaLibEntry(id: string): Promise<MangaLibEntry | undefined> {
  return (await getDB()).get("mangaLib", id) as Promise<MangaLibEntry | undefined>;
}

export async function putMangaLibEntry(e: MangaLibEntry): Promise<void> {
  await (await getDB()).put("mangaLib", e);
}

export async function removeMangaLibEntry(id: string): Promise<void> {
  await (await getDB()).delete("mangaLib", id);
}

export async function putMangaHistory(e: MangaHistoryEntry): Promise<void> {
  await (await getDB()).put("mangaHistory", e);
}

export async function getMangaHistory(): Promise<MangaHistoryEntry[]> {
  const all = await (await getDB()).getAll("mangaHistory");
  return (all as MangaHistoryEntry[]).sort((a, b) => b.updatedAt - a.updatedAt);
}

export async function getMangaHistoryEntry(id: string): Promise<MangaHistoryEntry | undefined> {
  return (await getDB()).get("mangaHistory", id) as Promise<MangaHistoryEntry | undefined>;
}

export async function removeMangaHistory(id: string): Promise<void> {
  await (await getDB()).delete("mangaHistory", id);
}

// ---------- manga offline downloads (multi-source engine) ----------

export interface MangaDownloadedChapter {
  key: string; // `${sourceId}:${mangaId}:${chapterId}`
  sourceId: string;
  mangaId: string;
  mangaTitle: string;
  cover: string;
  chapterId: string;
  chapter: string;
  title?: string;
  pages: string[]; // data-URL pages, playable offline
  pageRefs: string[]; // original source urls (for re-fetch)
  size: number; // bytes of the data urls
  downloadedAt: number;
}

export async function putMangaDownloadedChapter(e: MangaDownloadedChapter): Promise<void> {
  await (await getDB()).put("mangaChapters", e);
}

export async function getMangaDownloadedChapter(key: string): Promise<MangaDownloadedChapter | undefined> {
  return (await getDB()).get("mangaChapters", key) as Promise<MangaDownloadedChapter | undefined>;
}

export async function getMangaDownloadedChapters(): Promise<MangaDownloadedChapter[]> {
  const all = await (await getDB()).getAll("mangaChapters");
  return (all as MangaDownloadedChapter[]).sort((a, b) => b.downloadedAt - a.downloadedAt);
}

export async function getMangaDownloadsFor(mangaId: string): Promise<MangaDownloadedChapter[]> {
  const all = await getMangaDownloadedChapters();
  return all.filter((c) => c.mangaId === mangaId);
}

export async function removeMangaDownloadedChapter(key: string): Promise<void> {
  await (await getDB()).delete("mangaChapters", key);
}

export async function removeMangaDownloadsFor(mangaId: string): Promise<void> {
  const all = await getMangaDownloadedChapters();
  const db_ = await getDB();
  for (const c of all.filter((c) => c.mangaId === mangaId)) await db_.delete("mangaChapters", c.key);
}

// ---------- reading statistics (Yomou parity) ----------

export interface MangaStatEntry {
  id: string; // mangaId
  sourceId: string;
  title: string;
  cover: string;
  chaptersRead: number; // distinct chapters completed
  secondsRead: number; // accumulated reading time
  lastReadAt: number;
}

export async function putMangaStat(e: MangaStatEntry): Promise<void> {
  await (await getDB()).put("mangaStats", e);
}

export async function getMangaStats(): Promise<MangaStatEntry[]> {
  const all = await (await getDB()).getAll("mangaStats");
  return (all as MangaStatEntry[]).sort((a, b) => b.lastReadAt - a.lastReadAt);
}

export async function getMangaStat(id: string): Promise<MangaStatEntry | undefined> {
  return (await getDB()).get("mangaStats", id) as Promise<MangaStatEntry | undefined>;
}
