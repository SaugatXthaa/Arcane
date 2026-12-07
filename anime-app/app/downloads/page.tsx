"use client";

import { useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { PageHeader } from "@/components/ui";
import { getDownloads, removeDownload } from "@/lib/db";
import { getDeviceStorage } from "@/lib/device";
import { subscribeDownloads, cancelDownload, deleteDownloadRecord, dismissDownloadTask, type DownloadTask } from "@/lib/downloads";
import { useUI } from "@/lib/stores";
import { Trash2, Play, Settings2, HardDrive, Download as DownloadIcon, CheckCircle2, AlertCircle } from "lucide-react";
import type { DownloadRecord } from "@/lib/types";

function mb(n?: number | null): string {
  if (typeof n !== "number" || n <= 0) return "";
  if (n >= 1073741824) return `${(n / 1073741824).toFixed(2)} GB`;
  if (n >= 1048576) return `${(n / 1048576).toFixed(1)} MB`;
  return `${(n / 1024).toFixed(0)} KB`;
}

/**
 * Downloads — everything saved on this device:
 *  · active transfers with live glass progress + storage size
 *  · finished episodes grouped per series, playable offline
 */
export default function DownloadsPage() {
  const showToast = useUI((s) => s.showToast);
  const [tasks, setTasks] = useState<DownloadTask[]>([]);
  const [records, setRecords] = useState<DownloadRecord[]>([]);
  const [usage, setUsage] = useState<{ used: number; free: number; total: number; realDevice: boolean } | null>(null);

  useEffect(() => subscribeDownloads(setTasks), []);
  useEffect(() => {
    const load = () => {
      getDownloads().then((d) => setRecords([...d].sort((a, b) => b.at - a.at)));
      // real device storage (Android: StatFs via the native plugin; iOS/web:
      // storage estimate) — no more invented "9.60 GB" WebView quota
      getDownloads().then((d) => {
        const used = d.reduce((n, r) => n + (r.size || 0), 0);
        getDeviceStorage(used).then(setUsage).catch(() => {});
      });
    };
    load();
    const t = setInterval(load, 4000);
    return () => clearInterval(t);
  }, []);

  const activeTasks = tasks.filter((t) => t.status === "queued" || t.status === "preparing" || t.status === "downloading");
  const doneTasks = tasks.filter((t) => t.status === "done");
  const errorTasks = tasks.filter((t) => t.status === "error");
  const remuxTasks = tasks.filter((t) => t.status === "remuxing");

  // group finished records per series (Download All shows every series here)
  const series = useMemo(() => {
    const map = new Map<number, { title: string; cover: string; eps: DownloadRecord[] }>();
    for (const r of records) {
      const s = map.get(r.mediaId) || { title: r.title, cover: r.cover, eps: [] };
      s.eps.push(r);
      map.set(r.mediaId, s);
    }
    return [...map.values()].sort((a, b) => b.eps[0].at - a.eps[0].at);
  }, [records]);

  const totalSize = records.reduce((n, r) => n + (r.size || 0), 0);

  return (
    <div className="mx-auto max-w-[900px] px-3 pb-10 sm:px-4">
      <PageHeader title="Downloads" />

      {/* storage summary */}
      <div className="mb-3 mt-1 rounded-2xl bg-surface p-4">
        <div className="flex items-center gap-2">
          <HardDrive size={18} className="text-txt2" />
          <p className="flex-1 text-sm font-medium">
            {records.length} downloaded {records.length === 1 ? "episode" : "episodes"}
            {totalSize > 0 ? ` • ${mb(totalSize)} on device` : ""}
          </p>
          <Link href="/settings/downloads" className="rounded-full p-2 hover:bg-surface2" aria-label="Download settings">
            <Settings2 size={18} className="text-txt2" />
          </Link>
        </div>
        {usage && (
          <div className="mt-3">
            <div className="h-2 w-full overflow-hidden rounded-full bg-surface2">
              <div className="h-full rounded-full bg-txt" style={{ width: `${Math.min(100, (usage.used / Math.max(1, usage.used + usage.free)) * 100)}%` }} />
            </div>
            <p className="mt-1.5 text-xs text-txt2">
              {usage.realDevice
                ? `${mb(usage.used)} used • ${mb(usage.free)} of ${mb(usage.total)} available on this device`
                : `${mb(usage.used)} used • ${mb(usage.free)} available to ARCANE`}
            </p>
            {!usage.realDevice && (
              <p className="mt-1 text-[11px] leading-relaxed text-txt2">
                Exact device capacity is not exposed by this shell — the figure above is ARCANE's own app storage budget.
              </p>
            )}
          </div>
        )}
      </div>

      {/* active downloads */}
      {activeTasks.length > 0 && (
        <>
          <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Downloading now</p>
          <div className="flex flex-col gap-2">
            {activeTasks.map((t) => {
              const size =
                t.bytesTotal && t.bytesTotal > 0 && t.bytesReceived != null
                  ? `${mb(t.bytesReceived)} / ${mb(t.bytesTotal)}`
                  : t.bytesReceived
                    ? mb(t.bytesReceived)
                    : "";
              const pct = t.status === "preparing" ? 3 : t.progress;
              return (
                <div key={t.key} className="flex items-center gap-3 rounded-2xl bg-surface p-3">
                  {t.cover ? (
                    // eslint-disable-next-line @next/next/no-img-element
                    <img src={t.cover} alt="" className="h-14 w-20 shrink-0 rounded-lg object-cover" />
                  ) : (
                    <div className="h-14 w-20 shrink-0 rounded-lg bg-surface2" />
                  )}
                  <div className="min-w-0 flex-1">
                    <div className="flex items-baseline justify-between gap-2">
                      <p className="truncate text-[14px] font-semibold">
                        {t.title} <span className="text-txt2">• EP{t.ep}</span>
                      </p>
                      <span className="shrink-0 text-[13px] font-semibold">{pct}%</span>
                    </div>
                    <p className="mt-0.5 text-[11px] text-txt2">
                      {t.status === "queued" ? "Queued" : t.status === "preparing" ? "Preparing" : "Downloading"}
                      {size ? ` • ${size}` : ""}
                      {t.audio ? ` • ${t.audio}` : ""}
                    </p>
                    <div className="mt-2 h-[4px] w-full overflow-hidden rounded bg-txt/20">
                      <div className="h-full rounded bg-txt transition-[width] duration-300" style={{ width: `${Math.max(2, pct)}%` }} />
                    </div>
                  </div>
                  <button
                    onClick={() => {
                      cancelDownload(t.mediaId, t.ep);
                      showToast("Download canceled");
                    }}
                    className="shrink-0 rounded-full p-2 text-txt2 hover:bg-surface2 hover:text-txt"
                    aria-label="Cancel download"
                  >
                    <Trash2 size={16} />
                  </button>
                </div>
              );
            })}
          </div>
        </>
      )}

      {/* just-finished this session */}
      {remuxTasks.length > 0 && (
        <p className="mt-5 flex items-center gap-1.5 px-1 text-[13px] text-txt2">
          <CheckCircle2 size={14} /> Converting to MP4…
        </p>
      )}
      {doneTasks.length > 0 && (
        <p className="mt-5 flex items-center gap-1.5 px-1 text-[13px] text-txt2">
          <CheckCircle2 size={14} /> {doneTasks.length} just finished — saving…
        </p>
      )}
      {errorTasks.length > 0 && (
        <div className="mt-3 flex flex-col gap-1.5 px-1">
          {errorTasks.map((t) => (
            <div key={t.key} className="flex items-center gap-2 text-[13px] text-red-500">
              <AlertCircle size={14} className="shrink-0" />
              <span className="min-w-0 flex-1 truncate">
                {t.title} • EP{t.ep} failed{t.message && t.message !== "Download failed" ? ` — ${t.message}` : ""}
              </span>
              <button
                onClick={() => {
                  dismissDownloadTask(t.key);
                  showToast("Removed from the download list");
                }}
                className="shrink-0 rounded-full px-2 py-1 text-[12px] text-txt2 hover:bg-surface2 hover:text-txt"
              >
                Dismiss
              </button>
            </div>
          ))}
        </div>
      )}

      {/* library grouped per series */}
      <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Downloaded series</p>
      {series.length === 0 ? (
        <div className="flex flex-col items-center gap-3 rounded-2xl bg-surface px-4 py-10 text-center">
          <DownloadIcon size={28} className="text-txt2" />
          <p className="text-sm font-medium">Nothing downloaded yet</p>
          <p className="max-w-sm text-xs leading-relaxed text-txt2">
            Open any episode and press Download — finished episodes appear here and play offline, even without a connection.
          </p>
        </div>
      ) : (
        <div className="flex flex-col gap-3">
          {series.map((s) => (
            <div key={s.eps[0].mediaId} className="overflow-hidden rounded-2xl bg-surface">
              <div className="flex items-center gap-3 p-3">
                {s.cover ? (
                  // eslint-disable-next-line @next/next/no-img-element
                  <img src={s.cover} alt="" className="h-16 w-24 shrink-0 rounded-lg object-cover" />
                ) : (
                  <div className="h-16 w-24 shrink-0 rounded-lg bg-surface2" />
                )}
                <div className="min-w-0 flex-1">
                  <Link href={`/anime?id=${s.eps[0].mediaId}`} className="block truncate text-[15px] font-semibold hover:underline">
                    {s.title}
                  </Link>
                  <p className="mt-0.5 text-xs text-txt2">
                    {s.eps.length} {s.eps.length === 1 ? "episode" : "episodes"} • {mb(s.eps.reduce((n, r) => n + (r.size || 0), 0))}
                  </p>
                </div>
                <button
                  onClick={async () => {
                    for (const r of s.eps) await deleteDownloadRecord(r.key);
                    setRecords((prev) => prev.filter((r) => r.mediaId !== s.eps[0].mediaId));
                    showToast("Series downloads removed");
                  }}
                  className="shrink-0 rounded-full p-2 text-txt2 hover:bg-surface2 hover:text-txt"
                  aria-label="Remove series downloads"
                >
                  <Trash2 size={16} />
                </button>
              </div>
              <div className="border-t border-line px-3 py-2">
                <div className="no-scrollbar flex gap-2 overflow-x-auto pb-1">
                  {[...s.eps]
                    .sort((a, b) => a.ep - b.ep)
                    .map((r) => (
                      <div key={r.key} className="flex w-[210px] shrink-0 flex-col gap-1.5 rounded-xl p-2">
                        <div className="flex items-center justify-between gap-2">
                          <p className="truncate text-[13px] font-medium">
                            EP{r.ep}
                            {r.quality && r.quality !== "auto" ? ` • ${r.quality}` : ""}
                          </p>
                          <div className="flex shrink-0 items-center gap-0.5">
                            <Link
                              href={`/watch?v=${r.mediaId}&ep=${r.ep}`}
                              className="rounded-full p-1.5 text-txt2 hover:bg-surface2 hover:text-txt"
                              aria-label={`Play episode ${r.ep} offline`}
                            >
                              <Play size={14} />
                            </Link>
                            <button
                              onClick={async () => {
                                await removeDownload(r.key);
                                setRecords((prev) => prev.filter((x) => x.key !== r.key));
                              }}
                              className="rounded-full p-1.5 text-txt2 hover:bg-surface2 hover:text-txt"
                              aria-label={`Delete episode ${r.ep}`}
                            >
                              <Trash2 size={14} />
                            </button>
                          </div>
                        </div>
                        <p className="text-[11px] text-txt2">
                          {r.size ? mb(r.size) : "size unknown"}
                          {r.storage === "internal" ? " • offline copy" : " • saved file"}
                        </p>
                      </div>
                    ))}
                </div>
              </div>
            </div>
          ))}
        </div>
      )}

      <div className="mt-6">
        <Link href="/" className="block w-full rounded-full bg-surface px-4 py-3 text-center text-sm font-medium text-txt transition hover:bg-surface2">
          Find something to download
        </Link>
      </div>
    </div>
  );
}
