/**
 * Real device-storage stats for the Downloads screen.
 *
 *  · Android (packaged APK): Capacitor DeviceStorage plugin → android.os.StatFs
 *    on /data — the phone's ACTUAL total/free space plus the bytes ARCANE's own
 *    app-private download dir uses. navigator.storage.estimate() inside the
 *    WebView reports an invented ~10 GB quota, which is exactly the random
 *    "9.60 GB available" the screen used to show.
 *  · iOS / web: navigator.storage.estimate() (WKWebView's quota tracks the
 *    real remaining disk space on modern iOS).
 */

export interface DeviceStorage {
  /** bytes used by ARCANE's downloads (real app dir on Android) */
  used: number;
  /** bytes still available on the device / origin quota */
  free: number;
  /** total capacity (Android only; 0 elsewhere) */
  total: number;
  source: "android-statfs" | "storage-estimate";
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
        source: "android-statfs",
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
      source: "storage-estimate",
    };
  } catch {
    return { used: fallbackUsed, free: 0, total: 0, source: "storage-estimate" };
  }
}
