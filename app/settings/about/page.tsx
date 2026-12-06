"use client";

import { useEffect, useState } from "react";
import { PageHeader } from "@/components/ui";
import { APP_NAME, APP_VERSION, APP_VERSION_CODE, OTA_MANIFEST_FALLBACK_URL } from "@/lib/version";

interface OtaManifest {
  latestVersion: string;
  latestVersionCode: number;
  apkUrl: string;
  ipaUrl: string;
  notes?: string;
}

/** Settings › About — version, update check, data sources, streaming. */
export default function AboutPage() {
  const [status, setStatus] = useState<string>("Tap to check for updates");
  const [checking, setChecking] = useState(false);
  const [downloadUrl, setDownloadUrl] = useState<string | null>(null);

  const check = async () => {
    setChecking(true);
    setStatus("Checking…");
    try {
      const res = await fetch("/ota-manifest.json", { cache: "no-store" });
      if (!res.ok) throw new Error("offline");
      const m = (await res.json()) as OtaManifest;
      if ((m.latestVersionCode || 0) > APP_VERSION_CODE) {
        setStatus(`Update available — ${m.latestVersion} (build ${m.latestVersionCode})`);
        setDownloadUrl(m.apkUrl);
      } else if ((m.latestVersionCode || 0) === APP_VERSION_CODE) {
        setStatus(`You're up to date — ${APP_VERSION} (build ${APP_VERSION_CODE})`);
      } else {
        setStatus(`This build is newer than ${m.latestVersion} — you're ahead`);
      }
    } catch {
      setStatus("Couldn't check (offline or unavailable)");
    } finally {
      setChecking(false);
    }
  };

  useEffect(() => {
    check();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title="About" />

      <div className="flex flex-col items-center py-6">
        <span className="flex h-16 w-16 items-center justify-center rounded-2xl bg-txt text-2xl font-black text-bg">A</span>
        <p className="mt-3 text-xl font-bold">{APP_NAME}</p>
        <p className="mt-1 max-w-sm text-center text-sm leading-relaxed text-txt2">
          A familiar, YouTube-style anime player with smooth watching, clean local tracking, and optional cloud sync — built to feel like home.
        </p>
      </div>

      <div className="overflow-hidden rounded-2xl">
        <p className="mb-2 mt-5 px-1 text-[13px] font-medium text-txt2">App updates</p>
        <div className="overflow-hidden rounded-2xl">
          <div className="divide-y divide-line bg-surface">
            <div className="px-4 py-3">
              <div className="flex items-center justify-between gap-4">
                <p className="text-[15px]">Update status</p>
                <p className="max-w-[60%] text-right text-xs leading-relaxed text-txt2">{status}</p>
              </div>
              <div className="mt-3 flex items-center gap-2">
                <button
                  onClick={check}
                  disabled={checking}
                  className="rounded-full bg-surface2 px-4 py-2 text-[13px] font-medium hover:bg-surface disabled:opacity-60"
                >
                  Check for updates
                </button>
                {downloadUrl && (
                  <a href={downloadUrl} className="rounded-full bg-txt px-4 py-2 text-[13px] font-medium text-bg hover:opacity-90">
                    Download update
                  </a>
                )}
              </div>
            </div>
          </div>
        </div>

        <p className="mb-2 mt-5 px-1 text-[13px] font-medium text-txt2">App info</p>
        <div className="overflow-hidden rounded-2xl">
          <div className="divide-y divide-line bg-surface">
            <div className="flex items-center justify-between gap-4 px-4 py-3">
              <p className="text-[15px]">App version</p>
              <p className="max-w-[60%] text-right text-xs leading-relaxed text-txt2">
                {APP_VERSION} (build {APP_VERSION_CODE})
              </p>
            </div>
            <div className="flex items-center justify-between gap-4 px-4 py-3">
              <p className="text-[15px]">Privacy policy</p>
              <p className="max-w-[60%] text-right text-xs leading-relaxed text-txt2">Your data stays on this device.</p>
            </div>
            <div className="flex items-center justify-between gap-4 px-4 py-3">
              <p className="text-[15px]">Terms of use</p>
              <p className="max-w-[60%] text-right text-xs leading-relaxed text-txt2">Use responsibly and respect content owners.</p>
            </div>
          </div>
        </div>

        <p className="mb-2 mt-5 px-1 text-[13px] font-medium text-txt2">Data sources</p>
        <div className="overflow-hidden rounded-2xl">
          <div className="divide-y divide-line bg-surface">
            <div className="flex items-center justify-between gap-4 px-4 py-3">
              <p className="text-[15px]">AniList</p>
              <p className="max-w-[60%] text-right text-xs leading-relaxed text-txt2">Catalog &amp; metadata via the public AniList GraphQL API</p>
            </div>
            <div className="flex items-center justify-between gap-4 px-4 py-3">
              <p className="text-[15px]">MyAnimeList</p>
              <p className="max-w-[60%] text-right text-xs leading-relaxed text-txt2">Catalog &amp; metadata via MAL / Jikan public endpoints</p>
            </div>
          </div>
        </div>

        <p className="mb-2 mt-5 px-1 text-[13px] font-medium text-txt2">Streaming</p>
        <div className="overflow-hidden rounded-2xl">
          <div className="divide-y divide-line bg-surface">
            <div className="flex items-center justify-between gap-4 px-4 py-3">
              <p className="text-[15px]">strm.cx</p>
              <p className="max-w-[60%] text-right text-xs leading-relaxed text-txt2">
                Built-in anime source — sub/dub tracks resolved per episode via the official strm.cx API
              </p>
            </div>
            <div className="flex items-center justify-between gap-4 px-4 py-3">
              <p className="text-[15px]">PhoeniX addon</p>
              <p className="max-w-[60%] text-right text-xs leading-relaxed text-txt2">
                Add your self-hosted ignatiusphoenix (PhoeniX) instance in Player settings for direct streams
              </p>
            </div>
            <div className="flex items-center justify-between gap-4 px-4 py-3">
              <p className="text-[15px]">Player</p>
              <p className="max-w-[60%] text-right text-xs leading-relaxed text-txt2">
                All direct streams play in {APP_NAME}&apos;s own player — no external players, no ads
              </p>
            </div>
          </div>
        </div>
        <div className="h-2" />
      </div>

      <div className="mt-6 rounded-2xl bg-surface p-4">
        <p className="text-sm font-semibold">Legal Disclaimer</p>
        <p className="mt-2 text-xs leading-relaxed text-txt2">
          {APP_NAME} works fully without an account. Your lists, progress, and settings stay on your device unless you connect an external
          service like AniList or MyAnimeList.
        </p>
      </div>
    </div>
  );
}
