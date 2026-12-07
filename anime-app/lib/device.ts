/**
 * Real device-storage stats for the Downloads screen.
 *
 *  · Android (packaged APK): Capacitor DeviceStorage plugin → android.os.StatFs
 *    on /data — the phone's ACTUAL total/free space plus the bytes ARCANE's own
 *    app-private download dir uses. navigator.storage.estimate() inside the
 *    WebView reports a WebKit policy quota (~15% of disk), which is exactly
 *    the invented "9.60 GB available" the screen used to show.
 *  · iOS (packaged shell): the WKWebView shell binary is fixed at v3.9.1 and
 *    has no plugin bridge, so JS cannot read the real volume stats — WebKit
 *    would answer with the same policy quota. Until the next Xcode-built
 *    binary (DeviceStoragePlugin.swift ships in the project for that build),
 *    this returns the app sandbox usage + the app quota and `realDevice`
 *    stays FALSE so the UI labels the numbers honestly instead of claiming
 *    they are the device's capacity.
 *  · Desktop web: navigator.storage.estimate() (Chromium quota is disk-based).
 */

export interface DeviceStorage {
  /** bytes used by ARCANE's downloads (real app dir on Android) */
  used: number;
  /** bytes still available on the device / origin quota */
  free: number;
  /** total capacity (Android / native iOS only; 0 elsewhere) */
  total: number;
  /** TRUE only when the numbers come from the OS (StatFs / iOS volume) */
  realDevice: boolean;
  source: "android-statfs" | "ios-volume" | "storage-estimate";
}

type DeviceStoragePlugin = {
  getStats: (opts?: Record<string, never>) => Promise<{
    totalBytes: number;
    freeBytes: number;
    appUsedBytes: number;
    source: string;
  }>;
};

function nativePlugin(): DeviceStoragePlugin | null {
  try {
    const cap = (window as unknown as { Capacitor?: { Plugins?: Record<string, unknown> } }).Capacitor;
    const p = cap?.Plugins?.DeviceStorage;
    return p ? (p as DeviceStoragePlugin) : null;
  } catch {
    return null;
  }
}

export async function getDeviceStorage(fallbackUsed = 0): Promise<DeviceStorage> {
  const plugin = nativePlugin();
  if (plugin) {
    try {
      const s = await plugin.getStats();
      return {
        used: s.appUsedBytes || fallbackUsed,
        free: s.freeBytes || 0,
        total: s.totalBytes || 0,
        realDevice: s.freeBytes > 0,
        source: s.source === "ios-volume" ? "ios-volume" : "android-statfs",
      };
    } catch {
      /* fall through to the estimate path */
    }
  }
  try {
    const e = await navigator.storage.estimate();
    return {
      used: e.usage || fallbackUsed,
      free: e.quota || 0,
      total: 0,
      realDevice: false,
      source: "storage-estimate",
    };
  } catch {
    return { used: fallbackUsed, free: 0, total: 0, realDevice: false, source: "storage-estimate" };
  }
}
