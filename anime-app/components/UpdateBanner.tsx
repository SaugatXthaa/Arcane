"use client";

import { useEffect, useState } from "react";
import { APP_VERSION, APP_VERSION_CODE, OTA_MANIFEST_FALLBACK_URL } from "@/lib/version";
import { Download, X } from "lucide-react";

interface OtaManifest {
  latestVersion: string;
  latestVersionCode: number;
  apkUrl: string;
  ipaUrl: string;
  notes?: string;
}

/**
 * In-app OTA update banner — shown ONLY when the running build is older than
 * the latest released build. Users on the newest version never see it.
 */
export default function UpdateBanner() {
  const [manifest, setManifest] = useState<OtaManifest | null>(null);
  const [dismissed, setDismissed] = useState(false);

  useEffect(() => {
    let alive = true;
    const urls = ["/ota-manifest.json", OTA_MANIFEST_FALLBACK_URL];
    (async () => {
      for (const u of urls) {
        try {
          const res = await fetch(u, { cache: "no-store" });
          if (!res.ok) continue;
          const m = (await res.json()) as OtaManifest;
          if (!alive) return;
          if ((m.latestVersionCode || 0) > APP_VERSION_CODE) {
            setManifest(m);
            return;
          }
          return; // up to date — no banner
        } catch {
          /* try next */
        }
      }
    })();
    return () => {
      alive = false;
    };
  }, []);

  if (!manifest || dismissed) return null;

  return (
    <div className="mb-1 flex items-center gap-3 rounded-2xl border border-line bg-surface px-3 py-2.5">
      <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-brand/15 text-brand">
        <Download size={18} />
      </span>
      <div className="min-w-0 flex-1">
        <p className="truncate text-[14px] font-medium">
          ARCANE {manifest.latestVersion} available
        </p>
        <p className="truncate text-xs text-txt2">
          You are on {APP_VERSION} (build {APP_VERSION_CODE}) — update for the latest features
        </p>
      </div>
      <div className="flex shrink-0 items-center gap-1.5">
        <a
          href={manifest.apkUrl}
          className="rounded-full bg-txt px-3.5 py-1.5 text-[13px] font-medium text-bg hover:opacity-90"
        >
          APK
        </a>
        <a
          href={manifest.ipaUrl}
          className="hidden rounded-full bg-surface2 px-3.5 py-1.5 text-[13px] font-medium hover:bg-surface sm:block"
        >
          IPA
        </a>
        <button onClick={() => setDismissed(true)} className="rounded-full p-1.5 hover:bg-surface2" aria-label="Dismiss update">
          <X size={16} />
        </button>
      </div>
    </div>
  );
}
