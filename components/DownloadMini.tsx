"use client";

import { useEffect, useState } from "react";
import { X } from "lucide-react";
import { subscribeDownloads, cancelDownload, type DownloadTask } from "@/lib/downloads";

/**
 * Floating dark-glass mini-bar showing the live download progress with the
 * storage size (YTKACE glass-download parity): thumbnail, title, percent,
 * "Downloading • received / total MB", thin progress line, cancel button.
 * Stages read like ytkace's progress card: Preparing → Downloading → Merging
 * → Finalizing. Sits above the glass tab bar on mobile, bottom-left on desktop.
 */
const STAGE_LABEL: Record<DownloadTask["status"], string> = {
  queued: "Queued",
  preparing: "Preparing download",
  downloading: "Downloading",
  remuxing: "Merging",
  saving: "Finalizing",
  done: "Done",
  error: "Failed",
  canceled: "Canceled",
};

export default function DownloadMini() {
  const [tasks, setTasks] = useState<DownloadTask[]>([]);
  const [dismissed, setDismissed] = useState<Set<string>>(new Set());

  useEffect(() => subscribeDownloads(setTasks), []);

  const active = tasks.find((t) => (t.status === "downloading" || t.status === "remuxing" || t.status === "preparing" || t.status === "saving" || t.status === "queued") && !dismissed.has(t.key));
  if (!active || typeof window === "undefined") return null;

  const mb = (n?: number) => (typeof n === "number" && n > 0 ? `${(n / 1048576).toFixed(1)} MB` : "");
  const size =
    active.bytesTotal && active.bytesTotal > 0 && active.bytesReceived != null
      ? `${mb(active.bytesReceived)} / ${mb(active.bytesTotal)}`
      : active.bytesReceived
        ? mb(active.bytesReceived)
        : "";

  const pct = active.status === "preparing" ? 3 : active.status === "saving" ? Math.max(96, active.progress) : active.progress;

  return (
    <div className="fixed bottom-[76px] left-1/2 z-40 w-[min(94vw,520px)] -translate-x-1/2 md:bottom-6 md:left-6 md:translate-x-0">
      <div className="glass-mini flex items-center gap-3 p-2.5">
        {active.cover ? (
          // eslint-disable-next-line @next/next/no-img-element
          <img src={active.cover} alt="" className="h-11 w-16 shrink-0 rounded-lg object-cover" />
        ) : (
          <div className="h-11 w-16 shrink-0 rounded-lg bg-surface2" />
        )}
        <div className="min-w-0 flex-1">
          <div className="flex items-baseline justify-between gap-2">
            <p className="truncate text-[13px] font-semibold text-txt">{active.title}</p>
            <span className="shrink-0 text-[13px] font-semibold text-txt">{pct}%</span>
          </div>
          <p className="mt-0.5 truncate text-[11px] text-txt/70">
            {STAGE_LABEL[active.status]}
            {size ? ` • ${size}` : ""}
            {active.audio && active.audio !== "sub" ? ` • ${active.audio}` : ""}
          </p>
          <div className="mt-1.5 h-[3px] w-full rounded bg-txt/25">
            <div className="h-full rounded bg-txt transition-[width] duration-300" style={{ width: `${Math.max(2, pct)}%` }} />
          </div>
        </div>
        <button
          onClick={() => {
            cancelDownload(active.mediaId, active.ep);
            setDismissed((s) => new Set(s).add(active.key));
          }}
          className="shrink-0 rounded-full p-1.5 text-txt/70 hover:bg-white/10 hover:text-txt"
          aria-label="Cancel download"
        >
          <X size={16} />
        </button>
      </div>
    </div>
  );
}
