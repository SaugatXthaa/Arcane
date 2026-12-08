"use client";

/**
 * MangaReader — native page-curl manga reader bridge (Tachimanga parity).
 *
 * iOS: UIPageViewController(.pageCurl) full-screen modal.
 * Android: Jetpack Compose PageCurl full-screen Activity.
 *
 * Accepts pages as https://, file://, content://, data:image/...;base64,…
 * URIs and returns the final reading progress when the reader closes.
 */
import { registerPlugin } from "@capacitor/core";

export interface OpenReaderOptions {
  /** Page sources — https://…, file://…, content://… or data:image/...;base64,… */
  pages: string[];
  startIndex?: number;
  /** Japanese manga default: swipe left→right advances to the NEXT page. */
  isRTL?: boolean;
  title?: string;
  /** Initial auto-turn interval in seconds (3 / 5 / 8 / 12). Omit = off. */
  autoTurnIntervalSec?: number;
  /** Volume buttons turn pages (default true). */
  volumePageTurn?: boolean;
  /** Left/right 30% tap zones curl pages, center 40% toggles the HUD (default true). */
  tapZones?: boolean;
}

export interface MangaReaderResult {
  lastPageIndex: number;
  isRTL: boolean;
}

export interface MangaReaderPlugin {
  open(options: OpenReaderOptions): Promise<MangaReaderResult>;
}

const MangaReader = registerPlugin<MangaReaderPlugin>("MangaReader", {
  // Web fallback: the web build keeps the in-page scroll reader, so a call
  // here would be a bug — surface it instead of silently no-oping.
  web: {
    open: async () => {
      throw new Error("MangaReader native plugin unavailable on web");
    },
  },
});

export default MangaReader;
