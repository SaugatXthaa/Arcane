"use client";

import { create } from "zustand";
import { DEFAULT_SETTINGS, type Media, type Settings } from "./types";
import { loadSettings, saveSettings } from "./db";

// ---------------- settings ----------------
interface SettingsStore {
  settings: Settings;
  hydrated: boolean;
  hydrate: () => Promise<void>;
  update: (patch: Partial<Settings>) => Promise<void>;
}

export const useSettings = create<SettingsStore>((set, get) => ({
  settings: { ...DEFAULT_SETTINGS },
  hydrated: false,
  hydrate: async () => {
    const s = await loadSettings();
    set({ settings: s, hydrated: true });
    applyTheme(s.theme);
    applyHaptics(s.haptics);
  },
  update: async (patch) => {
    const next = { ...get().settings, ...patch };
    set({ settings: next });
    await saveSettings(next);
    if (patch.theme) applyTheme(patch.theme);
    if (patch.haptics !== undefined) applyHaptics(patch.haptics);
  },
}));

export function applyHaptics(on: boolean) {
  if (typeof window === "undefined") return;
  (window as unknown as { __animeHapticsOff?: boolean }).__animeHapticsOff = !on;
}

export function applyTheme(theme: Settings["theme"]) {
  if (typeof document === "undefined") return;
  // "system" inside the packaged shells resolves DARK: the Capacitor WebView
  // misreports prefers-color-scheme on many devices (and the Android force-
  // dark inversion then paints white screens with invisible text — the
  // reported "white screens in all tabs"). ARCANE's theme is black-first.
  const shell =
    typeof window !== "undefined" &&
    (window.location.origin.startsWith("capacitor://") ||
      window.location.origin.startsWith("ionic:") ||
      window.location.origin.startsWith("anime://"));
  const dark = theme === "dark" || (theme === "system" && (shell || window.matchMedia?.("(prefers-color-scheme: dark)").matches));
  document.documentElement.classList.toggle("dark", dark);
  // native form controls + scrollbars follow the theme too
  document.documentElement.style.colorScheme = dark ? "dark" : "light";
  try {
    localStorage.setItem("anime-theme-cache", dark ? "dark" : "light");
  } catch {
    /* private mode */
  }
}

// ---------------- UI (sidebar, miniplayer, toasts) ----------------
export interface MiniPlayerState {
  mediaId: number;
  ep: number;
  title: string;
  cover: string;
  url: string;
  type: "hls" | "mp4";
  position: number;
  duration: number;
  playing: boolean;
  muted: boolean;
}

interface UIStore {
  sidebarOpen: boolean; // full sidebar on desktop
  mobileNavOpen: boolean;
  mini: MiniPlayerState | null;
  toast: { msg: string; id: number } | null;
  toggleSidebar: () => void;
  setMobileNav: (v: boolean) => void;
  openMini: (s: MiniPlayerState) => void;
  closeMini: () => void;
  updateMini: (patch: Partial<MiniPlayerState>) => void;
  showToast: (msg: string) => void;
}

export const useUI = create<UIStore>((set) => ({
  sidebarOpen: false,
  mobileNavOpen: false,
  mini: null,
  toast: null,
  toggleSidebar: () => set((s) => ({ sidebarOpen: !s.sidebarOpen })),
  setMobileNav: (v) => set({ mobileNavOpen: v }),
  openMini: (s) => set({ mini: s }),
  closeMini: () => set({ mini: null }),
  updateMini: (patch) => set((s) => (s.mini ? { mini: { ...s.mini, ...patch } } : {})),
  showToast: (msg) => {
    set({ toast: { msg, id: Date.now() } });
    setTimeout(() => set((s) => (s.toast?.msg === msg ? { toast: null } : {})), 2600);
  },
}));

// ---------------- playback bridge (shared <video> between watch page and mini player) ----------------
export interface BridgeHls {
  destroy: () => void;
  currentLevel: number;
  levels: { height: number; index: number }[];
  subtitleTracks: { id: number; name: string }[];
  subtitleTrack: number;
  setSubtitleDisplay?: (v: boolean) => void;
}

export const playbackBridge = {
  videoEl: null as HTMLVideoElement | null,
  activeOwner: null as "watch" | "mini" | null,
  src: null as string | null,
  type: null as "hls" | "mp4" | null,
  hls: null as BridgeHls | null,
  resumed: false,
  volume: 1 as number,
  muted: false as boolean,
  getVideo(): HTMLVideoElement {
    if (!this.videoEl) {
      const v = document.createElement("video");
      v.playsInline = true;
      v.preload = "auto";
      v.className = "absolute inset-0 h-full w-full bg-black";
      this.videoEl = v;
      this.volume = 1;
      this.muted = false;
    }
    return this.videoEl;
  },
};
