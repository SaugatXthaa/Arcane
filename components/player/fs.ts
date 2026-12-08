/**
 * Fullscreen that actually works on BOTH players and ALL shells:
 * desktop web, Android Capacitor WebView and the iOS WKWebView shell.
 *
 * Two root causes of the "fullscreen does nothing / same box" reports:
 *
 *   1. `Element.requestFullscreen()` inside WKWebView / Android WebView either
 *      does not exist, returns a promise that NEVER SETTLES, or "succeeds"
 *      with the native custom-view takeover that hides ARCANE's own controls.
 *      → The old code awaited that promise forever and never fell back.
 *
 *   2. The CSS fallback painted the fullscreen state onto the player
 *      container with an imperative `classList.add("player-cssfs")`. React
 *      re-renders the container many times per second while a video plays
 *      (timeupdate → setTime), and EVERY re-render resets className to the
 *      JSX-computed value — wiping the imperative class off again within one
 *      frame. Fullscreen "turned on" and was instantly undone: the user saw
 *      the same small box.
 *
 * The fix for #2: fullscreen is PURE REACT STATE. This module only tracks the
 * flag, locks page scroll, fires the `arcane-fschange` event and toggles the
 * Android immersive mode. The players render the `player-cssfs` class from
 * their own `fullscreen` state, so re-renders preserve it.
 */

import { packagedShell } from "@/lib/shell";

let cssFsActive = false;
let restoreScrollY = 0;
let pendingTimer: ReturnType<typeof setTimeout> | null = null;

/** iOS full video takeover state — webkitEnterFullscreen hands the stream to
 *  the system AVPlayer which ROTATES TO LANDSCAPE (real fullscreen on iPhone,
 *  the one thing CSS fullscreen can never do inside a WKWebView). */
let iosNativeFs = false;

type ImmersivePlugin = { setImmersive: (o: { enabled: boolean }) => Promise<unknown> };

function immersive(): ImmersivePlugin | null {
  try {
    const cap = (window as unknown as { Capacitor?: { Plugins?: Record<string, unknown> } }).Capacitor;
    const p = cap?.Plugins?.AnimeNative;
    return p && typeof (p as ImmersivePlugin).setImmersive === "function" ? (p as ImmersivePlugin) : null;
  } catch {
    return null;
  }
}

function nativeImmersive(enabled: boolean): void {
  const p = immersive();
  if (!p) return;
  Promise.resolve(p.setImmersive({ enabled })).catch(() => {
    /* orientation lock is best-effort — CSS fullscreen still applies */
  });
}

/**
 * Belt-and-braces rotation: the WebView's own orientation lock API plus a
 * re-assertion of the native landscape request. The re-assert wins a race
 * where an incoming UI event (keyboard/layout) re-evaluates orientation and
 * snaps the shell back to portrait right after the first request landed.
 */
function assertLandscape(on: boolean): void {
  // NATIVE orientation lock (ScreenMode plugin — Android + iOS shells): the
  // WebView never rotates itself; screen.orientation.lock is ignored by
  // WKWebView and missing in the Android WebView. The plugin drives real
  // device rotation (SENSOR_LANDSCAPE both sides / requestGeometryUpdate on
  // iOS 16+, device-value trick on 14/15) and FULL_USER on exit.
  if (typeof window !== "undefined") {
    void import("@/plugins/screenMode").then((m) => {
      void (on ? m.lockLandscape() : m.unlockOrientation()).catch(() => { /* best effort */ });
    });
  }
  try {
    const so = screen.orientation as ScreenOrientation & { lock?: (o: string) => Promise<void>; unlock?: () => Promise<void> };
    if (on && typeof so?.lock === "function") {
      Promise.resolve(so.lock("landscape")).catch(() => { /* not supported here — native plugin covers it */ });
    } else if (!on && typeof so?.unlock === "function") {
      try { so.unlock(); } catch { /* ignore */ }
    }
  } catch { /* ignore */ }
  if (on) {
    // immediate + delayed re-assert (race killer)
    nativeImmersive(true);
    setTimeout(() => { if (cssFsActive) nativeImmersive(true); }, 350);
    setTimeout(() => { if (cssFsActive) nativeImmersive(true); }, 900);
  }
}

function dispatch(active: boolean): void {
  try {
    document.dispatchEvent(new CustomEvent("arcane-fschange", { detail: { active } }));
  } catch {
    /* events are belt-and-braces only */
  }
}

/**
 * iOS WKWebView rotation fallback.
 *
 * The shell's compiled binary cannot call the iOS 16 requestGeometryUpdate
 * API until a macOS rebuild, and WKWebView ignores screen.orientation.lock —
 * so when the device is held portrait the CSS fullscreen would stay portrait.
 * While the old shell is installed we paint TRUE LANDSCAPE by rotating the
 * pinned player container 90° across the whole screen (the exact trick
 * YouTube's mobile web player uses on iOS). The user sees — and touches — a
 * real landscape fullscreen player; when the device is physically rotated to
 * landscape the rotation class drops automatically and the container fills
 * the (now landscape) viewport without any transform.
 */
let rotResizeHandler: (() => void) | null = null;

function deviceIsPortrait(): boolean {
  try {
    return window.innerHeight > window.innerWidth;
  } catch {
    return false;
  }
}

function syncRotationClass(): void {
  try {
    // ANY shell can refuse the orientation lock (rotation-lock on, OEM
    // WebViews) — whenever CSS fullscreen is up and the window is still
    // portrait, paint true landscape. A physically rotated device drops the
    // class automatically and fills naturally.
    const need = cssFsActive && deviceIsPortrait();
    document.documentElement.classList.toggle("player-cssfs-rot", need);
  } catch {
    /* ignore */
  }
}

function startRotationTracking(): void {
  if (rotResizeHandler) return;
  rotResizeHandler = () => syncRotationClass();
  window.addEventListener("resize", rotResizeHandler);
  window.addEventListener("orientationchange", rotResizeHandler);
}

function stopRotationTracking(): void {
  if (!rotResizeHandler) return;
  window.removeEventListener("resize", rotResizeHandler);
  window.removeEventListener("orientationchange", rotResizeHandler);
  rotResizeHandler = null;
  try {
    document.documentElement.classList.remove("player-cssfs-rot");
  } catch { /* ignore */ }
}

function lockCss(onFail?: () => void): void {
  try {
    if (!cssFsActive) {
      cssFsActive = true;
      restoreScrollY = window.scrollY || 0;
      document.documentElement.classList.add("has-cssfs-player");
      document.body.style.overflow = "hidden";
      assertLandscape(true);
      syncRotationClass();
      startRotationTracking();
      dispatch(true);
    }
  } catch {
    onFail?.();
  }
}

function unlockCss(): void {
  if (!cssFsActive) return;
  cssFsActive = false;
  document.documentElement.classList.remove("has-cssfs-player");
  document.body.style.overflow = "";
  window.scrollTo({ top: restoreScrollY });
  assertLandscape(false);
  nativeImmersive(false);
  stopRotationTracking();
  dispatch(false);
}

export function isFullscreenActive(_container?: HTMLElement | null): boolean {
  if (typeof document !== "undefined" && document.fullscreenElement) return true;
  if (iosNativeFs) return true;
  return cssFsActive;
}

function isIos(): boolean {
  if (typeof navigator === "undefined") return false;
  const ua = navigator.userAgent || "";
  return /iPad|iPhone|iPod/.test(ua) || (/Macintosh/.test(ua) && (navigator.maxTouchPoints || 0) > 1);
}

/** Leave fullscreen on page unmount so the next screen never inherits it. */
export function ensureExited(): void {
  if (document.fullscreenElement) {
    document.exitFullscreen?.().catch(() => {});
  }
  unlockCss();
  stopRotationTracking();
}

/** Attempt the iOS system-player fullscreen for `video`. Returns true when
 *  the AVPlayer takeover was entered (landscape rotation handled by iOS). */
export function enterIosVideoFullscreen(video: HTMLVideoElement | null): boolean {
  if (!isIos() || !video) return false;
  const v = video as HTMLVideoElement & { webkitEnterFullscreen?: () => void; webkitSupportsFullscreen?: boolean };
  if (typeof v.webkitEnterFullscreen !== "function") return false;
  if (v.webkitSupportsFullscreen === false) return false;
  try {
    v.webkitEnterFullscreen();
    iosNativeFs = true;
    lockCss(); // CSS backup underneath for when the player exits
    return true;
  } catch {
    return false;
  }
}

/** Leave the iOS system-player fullscreen if that is what is active. */
export function exitIosVideoFullscreen(video: HTMLVideoElement | null): void {
  if (!iosNativeFs || !video) return;
  const v = video as HTMLVideoElement & { webkitExitFullscreen?: () => void };
  try {
    v.webkitExitFullscreen?.();
  } catch {
    /* the user already swiped the player away */
  }
  iosNativeFs = false;
  unlockCss();
}

/** Subscribe to the iOS presentation-mode flips of `video` so exits made by
 *  the system player (swipe down / Done) stay in sync with our state. */
export function subscribeIosPresentation(video: HTMLVideoElement | null, cb: (fullscreen: boolean) => void): () => void {
  if (!video || !isIos()) return () => {};
  const onMode = () => {
    const v = video as HTMLVideoElement & { webkitPresentationMode?: string };
    const fs = v.webkitPresentationMode === "fullscreen";
    iosNativeFs = fs;
    cb(fs);
  };
  video.addEventListener("webkitpresentationmodechanged", onMode);
  return () => video.removeEventListener("webkitpresentationmodechanged", onMode);
}

export function enterFullscreen(_container?: HTMLElement | null, onFail?: () => void): void {
  if (cssFsActive) return;
  if (pendingTimer) {
    clearTimeout(pendingTimer);
    pendingTimer = null;
  }

  // Packaged shells: deterministic CSS fullscreen + native immersive.
  // requestFullscreen is NEVER called there — the WebView "custom view"
  // takeover hides ARCANE's controls and half of the shells ignore it.
  if (packagedShell()) {
    lockCss(onFail);
    return;
  }

  // Desktop/mobile web: real Fullscreen API with a guaranteed CSS fallback.
  if (document.fullscreenEnabled && typeof _container?.requestFullscreen === "function") {
    let settled = false;
    try {
      const p = _container.requestFullscreen() as unknown as Promise<void> | undefined;
      if (p && typeof p.then === "function") {
        p.then(() => {
          settled = true;
          if (pendingTimer) {
            clearTimeout(pendingTimer);
            pendingTimer = null;
          }
          dispatch(true);
          try {
            (screen.orientation as ScreenOrientation & { lock?: (o: string) => Promise<void> }).lock?.("landscape");
          } catch {
            /* not lockable */
          }
        }).catch(() => {
          settled = true;
          if (pendingTimer) {
            clearTimeout(pendingTimer);
            pendingTimer = null;
          }
          if (!cssFsActive) lockCss(onFail);
        });
      }
    } catch {
      /* fall through to the CSS path */
    }
    // if the promise never settles (WKWebView quirk), go CSS anyway
    pendingTimer = setTimeout(() => {
      pendingTimer = null;
      if (!settled && !cssFsActive && !document.fullscreenElement) lockCss(onFail);
    }, 350);
    return;
  }

  lockCss(onFail);
}

export function exitFullscreen(_container?: HTMLElement | null): void {
  if (pendingTimer) {
    clearTimeout(pendingTimer);
    pendingTimer = null;
  }
  if (iosNativeFs) {
    // the players pass the video via ensureIosExited / their own handlers;
    // here we just clear our flags (the system player manages its own exit)
    iosNativeFs = false;
    unlockCss();
    dispatch(false);
    return;
  }
  if (document.fullscreenElement) {
    document.exitFullscreen?.().catch(() => {});
    try {
      (screen.orientation as ScreenOrientation & { unlock?: () => Promise<void> }).unlock?.();
    } catch {
      /* best effort */
    }
    dispatch(false);
    return;
  }
  unlockCss();
}

/** Toggle helper returning the new fullscreen state. */
export function toggleFullscreen(container?: HTMLElement | null, onFail?: () => void): boolean {
  if (isFullscreenActive(container)) {
    exitFullscreen(container);
    return false;
  }
  enterFullscreen(container, onFail);
  return true;
}

/**
 * React-side sync: subscribe to fullscreen changes that happen OUTSIDE the
 * toggle (Esc key on desktop, native exits). Returns an unsubscribe fn.
 */
export function subscribeFullscreen(cb: (active: boolean) => void): () => void {
  const onFsChange = () => {
    if (document.fullscreenElement) cb(true);
    else if (!cssFsActive) cb(false);
  };
  const onArcane = (e: Event) => {
    cb(!!(e as CustomEvent<{ active: boolean }>).detail?.active);
  };
  document.addEventListener("fullscreenchange", onFsChange);
  document.addEventListener("arcane-fschange", onArcane);
  return () => {
    document.removeEventListener("fullscreenchange", onFsChange);
    document.removeEventListener("arcane-fschange", onArcane);
  };
}
