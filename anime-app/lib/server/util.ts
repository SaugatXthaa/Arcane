/**
 * Shared server utilities: disk + memory cache, UA, JSON fetch and title
 * similarity used by the provider lanes.
 */
import fs from "node:fs";
import path from "node:path";

const DATA_DIR = process.env.DATA_DIR || "/tmp/anime-data";
export const UA =
  "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36";

function ensureDataDir(): string {
  try {
    fs.mkdirSync(DATA_DIR, { recursive: true });
  } catch {
    /* read-only fs — memory cache still works */
  }
  return DATA_DIR;
}

/* ---------------- memory cache (bounded, TTL) ---------------- */
const mem = new Map<string, { value: unknown; expires: number }>();
function memSetInternal(key: string, value: unknown, ttlMs: number): void {
  if (mem.size >= 600) {
    for (const k of Array.from(mem.keys()).slice(0, 150)) mem.delete(k);
  }
  mem.set(key, { value, expires: Date.now() + ttlMs });
}

function memGetInternal<T>(key: string): T | null {
  const hit = mem.get(key);
  if (!hit) return null;
  if (Date.now() > hit.expires) {
    mem.delete(key);
    return null;
  }
  return hit.value as T;
}

/* ---------------- disk cache (DATA_DIR/cache) ---------------- */
const cacheDir = path.join(ensureDataDir(), "cache");
const cacheFile = (key: string): string => {
  const safe = key.replace(/[^a-zA-Z0-9_.:-]/g, "_").slice(0, 180);
  return path.join(cacheDir, `${safe}.json`);
};

export function cacheSet2<T>(key: string, value: T, ttlMs: number): void {
  memSet(key, value, Math.min(ttlMs, 600e3));
  try {
    fs.mkdirSync(cacheDir, { recursive: true });
    fs.writeFileSync(cacheFile(key), JSON.stringify({ expires: Date.now() + ttlMs, value }));
  } catch {
    /* disk full / read-only — memory copy already stored */
  }
}

export function cacheGet2<T>(key: string): T | null {
  const inMem = memGet<T>(key);
  if (inMem !== null) return inMem;
  let fromDisk: T | null = null;
  try {
    const raw = fs.readFileSync(cacheFile(key), "utf8");
    const parsed = JSON.parse(raw) as { expires: number; value: T };
    if (Date.now() > parsed.expires) {
      try {
        fs.unlinkSync(cacheFile(key));
      } catch {}
      return null;
    }
    fromDisk = parsed.value;
  } catch {
    return null;
  }
  if (fromDisk !== null) memSetInternal(key, fromDisk, 60e3);
  return fromDisk;
}

/** Plain exported wrappers (used by app/api/proxy). */
export function memGet<T>(key: string): T | null {
  return memGetInternal<T>(key);
}
export function memSet(key: string, value: unknown, ttlMs: number): void {
  memSetInternal(key, value, ttlMs);
}

/* ---------------- title similarity ---------------- */
const norm = (s: string): string =>
  (s || "").toLowerCase().replace(/[×x]/gi, "x").replace(/[^a-z0-9]+/g, "");

/** 0..1 — exact 1, prefix 0.9, contains 0.75, else 4-gram Dice overlap. */
export function similarity(a: string, b: string): number {
  const na = norm(a);
  const nb = norm(b);
  if (!na || !nb) return 0;
  if (na === nb) return 1;
  if (na.length >= 4 && nb.length >= 4 && (na.startsWith(nb) || nb.startsWith(na))) return 0.9;
  if (na.includes(nb) || nb.includes(na)) return 0.75;
  const ga = new Set(na.match(/.{1,4}/g) || []);
  const gb = new Set(nb.match(/.{1,4}/g) || []);
  let hits = 0;
  for (const g of gb) if (ga.has(g)) hits++;
  return (2 * hits) / (ga.size + gb.size || 1);
}

/** Simple JSON fetch with UA + timeout. Throws on HTTP errors. */
export async function fetchJson<T = unknown>(url: string, opts: { timeoutMs?: number; headers?: Record<string, string> } = {}): Promise<T> {
  const text = await fetchText(url, opts);
  return JSON.parse(text) as T;
}

async function fetchText(url: string, opts: { timeoutMs?: number; headers?: Record<string, string> } = {}): Promise<string> {
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), opts.timeoutMs ?? 12000);
  try {
    const res = await fetch(url, {
      headers: { "User-Agent": UA, ...(opts.headers || {}) },
      signal: ctrl.signal,
      cache: "no-store",
    });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    return await res.text();
  } finally {
    clearTimeout(t);
  }
}

/* ---------------- resolved server shape ---------------- */
export interface ResolvedServer {
  id: string;
  label: string;
  group: string;
  quality: string;
  url: string;
  type: "hls" | "mp4";
  /** Audio lane of this server: "sub" = Japanese + soft subs, "hardsub" =
   *  Japanese with burned-in subs, "dub" = English dub. */
  audio?: "sub" | "hardsub" | "dub";
  /** true once the server passed a fast playability probe (top candidates). */
  validated?: boolean;
  headers?: Record<string, string>;
  meta?: Record<string, string>;
  subtitles?: { label: string; url: string }[];
  intro?: { start: number; end: number } | null;
  outro?: { start: number; end: number } | null;
}
