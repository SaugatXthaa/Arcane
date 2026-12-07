/**
 * Fullscreen that actually works on BOTH players and BOTH mobile shells.
 *
 * `Element.requestFullscreen()` is a no-op inside the Android WebView and is
 * not implemented for arbitrary elements in iOS WKWebView — that is why the
 * fullscreen button "did nothing" before. Strategy:
 *   1. native Fullscreen API when available (desktop web);
 *   2. CSS-native fullscreen fallback: the player container is pinned
 *      position:fixed inset:0 above everything, body scroll is locked and
 *      the device is rotated to landscape (best-effort orientation lock);
 *      on iOS the video element also gets webkitEnterFullscreen() offered
 *      via a long-press? — no, kept simple: CSS fullscreen is used.
 */

let restoreScrollY = 0;

export function isFullscreenActive(container: HTMLElement | null): boolean {
  if (!container) return !!document.fullscreenElement;
  if (document.fullscreenElement) return true;
  return container.classList.contains("player-cssfs");
}

export function enterFullscreen(container: HTMLElement | null, onFail?: () => void): void {
  if (!container) return;
  // 1) try the native Fullscreen API (desktop browsers, some WebViews)
  try {
    const anyRfs = container.requestFullscreen?.();
    if (anyRfs && typeof anyRfs.then === "function") {
      anyRfs
        .then(() => {
          try { (screen.orientation as ScreenOrientation & { lock?: (o: string) => Promise<void> }).lock?.("landscape"); } catch { /* not lockable */ }
        })
        .catch(() => cssFullscreen(container, onFail));
      return;
    }
  } catch {
    /* fall through to CSS mode */
  }
  // no API at all (Android WebView / iOS WKWebView)
  if (document.fullscreenElement === null && typeof container.requestFullscreen !== "function") {
    cssFullscreen(container, onFail);
    return;
  }
  // API exists but rejected/unsupported → CSS fallback
  cssFullscreen(container, onFail);
}

function cssFullscreen(container: HTMLElement, onFail?: () => void): void {
  try {
    container.classList.add("player-cssfs");
    document.documentElement.classList.add("has-cssfs-player");
    restoreScrollY = window.scrollY || 0;
    document.body.style.overflow = "hidden";
    try { (screen.orientation as ScreenOrientation & { lock?: (o: string) => Promise<void> }).lock?.("landscape"); } catch { /* best effort */ }
  } catch {
    onFail?.();
  }
}

export function exitFullscreen(container: HTMLElement | null): void {
  if (document.fullscreenElement) {
    document.exitFullscreen?.().catch(() => {});
    try { (screen.orientation as ScreenOrientation & { lock?: (o: string) => Promise<void> }).unlock?.(); } catch { /* best effort */ }
    return;
  }
  if (container?.classList.contains("player-cssfs")) {
    container.classList.remove("player-cssfs");
    document.documentElement.classList.remove("has-cssfs-player");
    document.body.style.overflow = "";
    try { (screen.orientation as ScreenOrientation & { lock?: (o: string) => Promise<void> }).unlock?.(); } catch { /* best effort */ }
    window.scrollTo({ top: restoreScrollY });
  }
}

/** Toggle helper returning the new fullscreen state. */
export function toggleFullscreen(container: HTMLElement | null, onFail?: () => void): boolean {
  if (isFullscreenActive(container)) {
    exitFullscreen(container);
    return false;
  }
  enterFullscreen(container, onFail);
  return true;
}
