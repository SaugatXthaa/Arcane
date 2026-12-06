"use client";

import { useEffect, useState } from "react";
import { PageHeader, SettingsRow, Toggle } from "@/components/ui";
import { useSettings } from "@/lib/stores";
import { getDeviceStorage, type DeviceStorage } from "@/lib/device";
import { getDownloads } from "@/lib/db";

function human(bytes: number): string {
  if (!bytes || bytes <= 0) return "0 MB";
  if (bytes >= 1073741824) return `${(bytes / 1073741824).toFixed(2)} GB`;
  if (bytes >= 1048576) return `${(bytes / 1048576).toFixed(1)} MB`;
  return `${(bytes / 1024).toFixed(0)} KB`;
}

export default function DownloadSettingsPage() {
  const { settings, update } = useSettings();
  // REAL device storage: the native StatFs plugin on Android (the WebView's
  // storage estimate reports an invented quota — exactly the "random
  // storage" bug); estimate() only as a fallback elsewhere.
  const [usage, setUsage] = useState<DeviceStorage | null>(null);

  useEffect(() => {
    let alive = true;
    (async () => {
      let used = 0;
      try {
        const records = await getDownloads();
        used = records.reduce((n, r) => n + (r.size || 0), 0);
      } catch {
        /* downloads list unavailable — estimate without app usage */
      }
      getDeviceStorage(used)
        .then((s) => alive && setUsage(s))
        .catch(() => {});
    })();
    return () => {
      alive = false;
    };
  }, []);

  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title="Download settings" />
      <div className="mb-3 px-1">
        <p className="text-[13px] font-medium">Default download quality</p>
        <div className="mt-2 flex gap-2">
          {(["1080p", "720p", "480p"] as const).map((q) => (
            <button
              key={q}
              onClick={() => update({ dlDefaultQuality: q })}
              className={`rounded-full px-4 py-2 text-sm font-medium ${settings.dlDefaultQuality === q ? "bg-txt text-bg" : "bg-surface hover:bg-surface2"}`}
            >
              {q}
            </button>
          ))}
        </div>
        <p className="mt-2 text-xs text-txt2">Used as the initial pick in the download sheet. Missing qualities fall back to the highest available per episode.</p>
      </div>
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow
          first
          last
          title="Download over Wi-Fi only"
          summary="Wait for Wi-Fi before downloading episodes on metered connections"
          right={<Toggle checked={settings.dlWifiOnly} onChange={(v) => update({ dlWifiOnly: v })} label="Download over Wi-Fi only" />}
        />
      </div>

      <div className="mt-6 rounded-2xl bg-surface p-4">
        <p className="text-sm font-medium">Device storage</p>
        {usage ? (
          <>
            <p className="mt-1 text-xs text-txt2">
              {usage.source === "android-statfs"
                ? `${human(usage.free)} of ${human(usage.total)} free on this device`
                : `${human(usage.free)} available`}
            </p>
            <div className="mt-3 h-2 w-full overflow-hidden rounded-full bg-surface2">
              <div
                className="h-full rounded-full bg-txt"
                style={{ width: `${Math.min(100, (usage.used / Math.max(1, usage.used + usage.free)) * 100)}%` }}
              />
            </div>
            <p className="mt-2 text-xs text-txt2">
              {human(usage.used)} used by ARCANE • {human(usage.free)} free
              {usage.total > 0 ? ` of ${human(usage.total)}` : ""}
            </p>
          </>
        ) : (
          <p className="mt-1 text-xs text-txt2">Reading storage…</p>
        )}
      </div>

      <p className="mt-4 px-1 text-xs leading-relaxed text-txt2">
        Downloads are saved through your browser (external storage). MP4 sources can be saved directly; HLS streams depend on what your
        configured server exposes.
      </p>
    </div>
  );
}
