/**
 * ScreenMode — native orientation lock + system Picture-in-Picture.
 *
 * The player's fullscreen used to be CSS-only, so "fullscreen" never rotated
 * the device (the reported "fullscreen stays portrait" bug). This bridge
 * locks the device orientation natively on both shells:
 *  - Android: SCREEN_ORIENTATION_SENSOR_LANDSCAPE (both sides), PIP via
 *    enterPictureInPictureMode (true system PIP — the activity minimizes and
 *    the WebView keeps rendering the video)
 *  - iOS: requestGeometryUpdate (16+) / device-value trick (14/15); PIP via
 *    webkitSetPresentationMode on the playing <video> element
 *
 * Every call is a best-effort no-op on plain web (screen.orientation.lock
 * when the browser supports it, document PiP API when available).
 */

interface ScreenModeNative {
  landscape(): Promise<void>;
  portrait(): Promise<void>;
  unlock(): Promise<void>;
  pipSupported(): Promise<{ supported: boolean }>;
  enterPip(): Promise<void>;
  setAutoPip(opts: { on: boolean }): Promise<void>;
}

interface VideoWithPip extends HTMLVideoElement {
  webkitSetPresentationMode?: (mode: "inline" | "picture-in-picture" | "fullscreen") => void;
  webkitEnterFullscreen?: () => void;
}

function native(): ScreenModeNative | null {
  if (typeof window === "undefined") return null;
  try {
    const p = (window as unknown as { Capacitor?: { Plugins?: { ScreenMode?: ScreenModeNative } } }).Capacitor?.Plugins?.ScreenMode;
    return p && typeof p.landscape === "function" ? p : null;
  } catch {
    return null;
  }
}

/** Rotation lock worked natively? (drives the player's toast-free UX) */
export async function lockLandscape(): Promise<boolean> {
  const n = native();
  if (n) {
    try {
      await n.landscape();
      return true;
    } catch {
      /* fall through */
    }
  }
  try {
    const so = screen.orientation as ScreenOrientation & { lock?: (o: string) => Promise<void> };
    if (so?.lock) {
      await so.lock("landscape");
      return true;
    }
  } catch {
    /* unsupported */
  }
  return false;
}

export async function lockPortrait(): Promise<boolean> {
  const n = native();
  if (n) {
    try {
      await n.portrait();
      return true;
    } catch {
      /* fall through */
    }
  }
  try {
    const so = screen.orientation as ScreenOrientation & { lock?: (o: string) => Promise<void> };
    if (so?.lock) {
      await so.lock("portrait");
      return true;
    }
  } catch {
    /* unsupported */
  }
  return false;
}

export async function unlockOrientation(): Promise<void> {
  const n = native();
  if (n) {
    try {
      await n.unlock();
      return;
    } catch {
      /* fall through */
    }
  }
  try {
    const so = screen.orientation as ScreenOrientation & { unlock?: () => void };
    so?.unlock?.();
  } catch {
    /* unsupported */
  }
}

export function isPackagedShell(): boolean {
  if (typeof window === "undefined") return false;
  const o = window.location.origin;
  return o.startsWith("capacitor://") || o.startsWith("ionic:") || o.startsWith("anime://");
}

/** System PiP available on this device? (Android 8+ via the plugin, iOS via
 *  the presentation-mode API, web via the document PiP API) */
export async function pipSupported(): Promise<boolean> {
  if (typeof document !== "undefined" && "pictureInPictureEnabled" in document && (document as Document & { pictureInPictureEnabled?: boolean }).pictureInPictureEnabled) {
    return true;
  }
  try {
    const v = document.querySelector("video") as VideoWithPip | null;
    if (v && typeof v.webkitSetPresentationMode === "function") return true;
  } catch {
    /* none */
  }
  const n = native();
  if (n) {
    try {
      const r = await n.pipSupported();
      return !!r?.supported;
    } catch {
    }
  }
  return false;
}

/** Enter Picture-in-Picture. Returns true when the floating window started. */
export async function enterPip(): Promise<boolean> {
  // 1) web path (also fires inside some Android WebViews)
  try {
    const v = document.querySelector("video") as VideoWithPip | null;
    if (v && "requestPictureInPicture" in v) {
      await (v as HTMLVideoElement).requestPictureInPicture();
      return true;
    }
  } catch {
    /* fall through */
  }
  // 2) iOS WKWebView: the video presentation-mode API
  try {
    const v = document.querySelector("video") as VideoWithPip | null;
    if (v && typeof v.webkitSetPresentationMode === "function") {
      v.webkitSetPresentationMode("picture-in-picture");
      return true;
    }
  } catch {
    /* fall through */
  }
  // 3) Android: native system PIP around the whole activity
  const n = native();
  if (n) {
    try {
      await n.enterPip();
      return true;
    } catch {
      /* fall through */
    }
  }
  // 4) last resort on iOS: the native fullscreen player (auto-rotates,
  //    carries its own PiP button)
  try {
    const v = document.querySelector("video") as VideoWithPip | null;
    if (v && typeof v.webkitEnterFullscreen === "function") {
      v.webkitEnterFullscreen();
      return true;
    }
  } catch {
    /* done */
  }
  return false;
}

/** Auto-PIP on app-leave while playing (YouTube parity). */
export async function setAutoPip(on: boolean): Promise<void> {
  const n = native();
  if (n) {
    try {
      await n.setAutoPip({ on });
    } catch {
      /* older Android — ignored */
    }
  }
}
