"use client";

import { useEffect, useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import { Clock, Search, X } from "lucide-react";
import { clearHistory, getHistory, removeHistory } from "@/lib/db";
import { useSettings, useUI } from "@/lib/stores";
import { dateAgoLabel } from "@/lib/format";
import type { HistoryEntry } from "@/lib/types";

export default function HistoryPage() {
  const router = useRouter();
  const [entries, setEntries] = useState<HistoryEntry[]>([]);
  const [q, setQ] = useState("");
  const settings = useSettings((s) => s.settings);
  const update = useSettings((s) => s.update);
  const showToast = useUI((s) => s.showToast);

  const refresh = async () => {
    setEntries(await getHistory());
  };

  useEffect(() => {
    refresh();
  }, []);

  const groups = useMemo(() => {
    const filtered = entries.filter((e) => e.title.toLowerCase().includes(q.toLowerCase()));
    const byDate = new Map<string, HistoryEntry[]>();
    for (const e of filtered) {
      const label = dateAgoLabel(e.watchedAt);
      if (!byDate.has(label)) byDate.set(label, []);
      byDate.get(label)!.push(e);
    }
    return Array.from(byDate.entries());
  }, [entries, q]);

  return (
    <div className="mx-auto max-w-[1000px] px-4 pt-6">
      <div className="mb-6 flex items-center justify-between">
        <h1 className="text-3xl font-bold">Watch history</h1>
        <div className="flex items-center gap-3">
          <button
            onClick={async () => {
              await update({ pauseHistory: !settings.pauseHistory });
              showToast(settings.pauseHistory ? "Watch history paused" : "Watch history on");
            }}
            className="flex items-center gap-2 rounded-full bg-surface px-4 py-2 text-sm font-medium hover:bg-surface2"
          >
            {settings.pauseHistory ? <X size={16} /> : <Clock size={16} />}
            {settings.pauseHistory ? "Paused" : "Pause history"}
          </button>
          <button
            onClick={async () => {
              await clearHistory();
              refresh();
              showToast("Watch history cleared");
            }}
            className="rounded-full bg-surface px-4 py-2 text-sm font-medium hover:bg-surface2"
          >
            Clear all watch history
          </button>
        </div>
      </div>

      <div className="mb-6 flex h-11 items-center gap-3 rounded-full border border-line px-4">
        <Search size={18} className="text-txt2" />
        <input
          value={q}
          onChange={(e) => setQ(e.target.value)}
          placeholder="Search watch history"
          className="h-full flex-1 bg-transparent text-base outline-none"
        />
      </div>

      {groups.length === 0 ? (
        <div className="flex flex-col items-center gap-3 py-24 text-center">
          <p className="text-lg font-medium">No watch history yet</p>
          <p className="max-w-md text-sm text-txt2">Episodes you play will appear here so you can pick up where you left off.</p>
        </div>
      ) : (
        groups.map(([label, list]) => (
          <section key={label} className="mb-8">
            <h2 className="mb-3 text-lg font-bold">{label}</h2>
            <div className="flex flex-col divide-y divide-line">
              {list.map((h) => (
                <div key={h.key} className="flex items-center gap-4 py-3">
                  <button
                    onClick={() => router.push(`/watch?v=${h.mediaId}&ep=${h.ep}`)}
                    className="relative aspect-video w-[160px] shrink-0 overflow-hidden rounded-lg bg-surface2 sm:w-[246px]"
                  >
                    {/* eslint-disable-next-line @next/next/no-img-element */}
                    <img src={h.cover} alt="" loading="lazy" className="absolute inset-0 h-full w-full object-cover" />
                    <span className="absolute bottom-1 right-1 rounded bg-black/80 px-1 text-xs text-white">EP {h.ep}</span>
                  </button>
                  <div className="min-w-0 flex-1">
                    <button onClick={() => router.push(`/watch?v=${h.mediaId}&ep=${h.ep}`)} className="block text-left">
                      <p className="line-clamp-2-fix font-medium leading-snug">{h.title}</p>
                    </button>
                    <p className="mt-1 text-sm text-txt2">Episode {h.ep}</p>
                    <div className="mt-2 h-1 w-40 overflow-hidden rounded bg-black/20 dark:bg-white/20">
                      <div className="h-full bg-brand" style={{ width: `${Math.min(100, (h.position / (h.duration || 1)) * 100)}%` }} />
                    </div>
                    <p className="mt-1 text-xs text-txt2">
                      {Math.round((h.duration - h.position) / 60)} min left • watched {new Date(h.watchedAt).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" })}
                    </p>
                  </div>
                  <div className="relative">
                    <button
                      onClick={async () => {
                        await removeHistory(h.key);
                        refresh();
                      }}
                      className="rounded-full p-2 hover:bg-surface2"
                      aria-label="Remove from watch history"
                    >
                      <X size={18} />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          </section>
        ))
      )}
    </div>
  );
}
