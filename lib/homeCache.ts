/**
 * Home feed session cache.
 *
 * The YouTube behavior the user asked for: the home feed keeps the SAME
 * content while navigating between tabs — it only re-randomizes when the
 * app is fully refreshed (reload) or when the user pulls down to refresh.
 *
 * sessionStorage survives every route change inside the session (tab
 * switches included) and is wiped when the app process reloads — exactly
 * the two refresh moments we want. The pull-to-refresh handler clears the
 * cache and re-loads.
 */

import type { HomeData, AiringScheduleItem } from "./anilist";
import type { HistoryEntry } from "./types";

const KEY = "arcane:home:v1";

export interface HomeSnapshot {
  home: HomeData;
  feed: AiringScheduleItem[];
  continueEntries: HistoryEntry[];
  adult?: boolean;
  savedAt: number;
}

export function loadHomeSnapshot(): HomeSnapshot | null {
  if (typeof window === "undefined") return null;
  try {
    const raw = sessionStorage.getItem(KEY);
    if (!raw) return null;
    const snap = JSON.parse(raw) as HomeSnapshot;
    if (!snap || !snap.home || !Array.isArray(snap.feed)) return null;
    return snap;
  } catch {
    return null;
  }
}

export function saveHomeSnapshot(snap: Omit<HomeSnapshot, "savedAt">): void {
  if (typeof window === "undefined") return;
  try {
    sessionStorage.setItem(KEY, JSON.stringify({ ...snap, savedAt: Date.now() }));
  } catch {
    /* quota — ignore */
  }
}

export function clearHomeSnapshot(): void {
  if (typeof window === "undefined") return;
  try {
    sessionStorage.removeItem(KEY);
  } catch {
    /* ignore */
  }
}
