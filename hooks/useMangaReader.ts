"use client";

/**
 * useMangaReader — launch helper for the native page-curl manga reader.
 *
 * resolveMangaPageSources() turns anything the reader can hold (direct
 * https:// URLs, file:// cache paths from @capacitor/filesystem downloads,
 * Blobs / ArrayBuffers pulled out of IndexedDB) into the URI forms the
 * native loaders decode natively:
 *   • http(s):// and file://   → passed through untouched
 *   • Blob / ArrayBuffer       → file:// cache file when @capacitor/filesystem
 *                                is available (memory-safe for big pages),
 *                                otherwise data:image/…;base64,…
 */
import { useCallback, useMemo, useRef } from "react";
import { Capacitor } from "@capacitor/core";
import MangaReader, { type MangaReaderResult, type OpenReaderOptions } from "@/plugins/mangaReader";

type Source = string | Blob | ArrayBuffer;

const FILE_CACHE_LIMIT = 256 * 1024; // switch Blob→file:// above this size
const CACHE_DIR = "manga-reader-cache";

let fsModule: typeof import("@capacitor/filesystem") | null = null;
async function filesystem(): Promise<typeof import("@capacitor/filesystem") | null> {
  if (!Capacitor.isNativePlatform()) return null;
  if (!fsModule) {
    try {
      fsModule = await import("@capacitor/filesystem");
    } catch {
      return null;
    }
  }
  return fsModule;
}

function toDataUri(buf: ArrayBuffer, mime = "image/jpeg"): string {
  const bytes = new Uint8Array(buf);
  let bin = "";
  const CH = 0x8000;
  for (let i = 0; i < bytes.length; i += CH) {
    bin += String.fromCharCode.apply(null, Array.from(bytes.subarray(i, i + CH)) as unknown as number[]);
  }
  return `data:${mime};base64,${btoa(bin)}`;
}

function sniffMime(blob: Blob): string {
  if (blob.type && blob.type.startsWith("image/")) return blob.type;
  return "image/jpeg";
}

async function blobToUri(blob: Blob, index: number): Promise<string> {
  const mime = sniffMime(blob);
  // Prefer a file:// cache file: keeps the JS→native bridge payload tiny
  // (a long chapter of data-URIs can cross the 1 MB Binder limit on Android).
  const fs = await filesystem();
  if (fs && blob.size > FILE_CACHE_LIMIT) {
    try {
      const buf = await blob.arrayBuffer();
      const bytes = new Uint8Array(buf);
      let bin = "";
      const CH = 0x8000;
      for (let i = 0; i < bytes.length; i += CH) {
        bin += String.fromCharCode.apply(null, Array.from(bytes.subarray(i, i + CH)) as unknown as number[]);
      }
      const name = `page_${Date.now()}_${index}.${mime.includes("png") ? "png" : mime.includes("webp") ? "webp" : "jpg"}`;
      const dir = fs.Directory.Cache;
      try {
        await fs.Filesystem.mkdir({ path: CACHE_DIR, directory: dir, recursive: true });
      } catch {
        /* exists */
      }
      const written = await fs.Filesystem.writeFile({
        path: `${CACHE_DIR}/${name}`,
        directory: dir,
        data: bin,
        // no Encoding → base64 binary write
      });
      if (written.uri) {
        // Android returns content:// URIs from Filesystem — the native Coil
        // loader decodes both file:// and content:// directly.
        return written.uri;
      }
    } catch {
      /* fall through to data URI */
    }
  }
  const buf = await blob.arrayBuffer();
  return toDataUri(buf, mime);
}

/** Normalize any accepted source into a native-decodable URI string. */
export async function resolveMangaPageSources(items: Source[]): Promise<string[]> {
  const out: string[] = [];
  for (let i = 0; i < items.length; i++) {
    const item = items[i];
    if (typeof item === "string") {
      if (item.startsWith("blob:")) {
        try {
          const res = await fetch(item);
          out.push(await blobToUri(await res.blob(), i));
        } catch {
          out.push(item);
        }
      } else {
        // https://, file://, content://, data: — native loaders handle all
        out.push(item);
      }
      continue;
    }
    if (item instanceof Blob) {
      out.push(await blobToUri(item, i));
      continue;
    }
    if (item instanceof ArrayBuffer) {
      out.push(toDataUri(item));
    }
  }
  return out;
}

export interface OpenMangaReaderArgs {
  pages: Array<string | Blob | ArrayBuffer>;
  startIndex?: number;
  isRTL?: boolean;
  title?: string;
  autoTurnIntervalSec?: number;
  volumePageTurn?: boolean;
  tapZones?: boolean;
}

/**
 * Launch the native page-curl reader. Resolves when the user closes it,
 * carrying back the deepest page reached and the final reading direction.
 */
export async function openMangaReader(args: OpenMangaReaderArgs): Promise<MangaReaderResult> {
  const pages = await resolveMangaPageSources(args.pages);
  const opts: OpenReaderOptions = {
    pages,
    startIndex: args.startIndex ?? 0,
    isRTL: args.isRTL ?? true,
    title: args.title ?? "",
    autoTurnIntervalSec: args.autoTurnIntervalSec,
    volumePageTurn: args.volumePageTurn ?? true,
    tapZones: args.tapZones ?? true,
  };
  return MangaReader.open(opts);
}

/** True inside the packaged Android Capacitor shell (native reader available).
 *  NOTE: the iOS shell is a plain WKWebView (`anime://` scheme, no Capacitor
 *  bridge) — its reader is the in-page CurlReader, so `anime://` must NOT
 *  count as native here. */
export function nativeReaderAvailable(): boolean {
  if (typeof window === "undefined") return false;
  if (Capacitor.isNativePlatform()) return true;
  const origin = window.location.origin;
  return origin.startsWith("capacitor://") || origin.startsWith("ionic://");
}

/** React hook: openMangaReader + availability flag for the reader page. */
export function useMangaReader() {
  const busy = useRef(false);
  const available = useMemo(() => nativeReaderAvailable(), []);
  const open = useCallback(async (args: OpenMangaReaderArgs): Promise<MangaReaderResult | null> => {
    if (!nativeReaderAvailable() || busy.current) return null;
    busy.current = true;
    try {
      return await openMangaReader(args);
    } catch {
      // Native failure falls back to the in-page web reader (return null).
      return null;
    } finally {
      busy.current = false;
    }
  }, []);
  return { open, available };
}
