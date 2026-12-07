"use client";

import { useEffect, useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import { MoreVertical, Plus, Star, Trash2 } from "lucide-react";
import { getList, putListEntry, removeListEntry } from "@/lib/db";
import { useSettings, useUI } from "@/lib/stores";
import { pushEntryChange } from "@/lib/sync";
import SaveToList, { STATUS_LABELS, statusPillClass } from "@/components/SaveToList";
import type { ListEntry, ListStatus } from "@/lib/types";

const TABS: { id: string; label: string }[] = [
  { id: "all", label: "All" },
  { id: "watching", label: "Watching" },
  { id: "plan", label: "Plan to watch" },
  { id: "completed", label: "Completed" },
  { id: "on_hold", label: "On hold" },
  { id: "dropped", label: "Dropped" },
];

function EntryCard({ entry, onChange }: { entry: ListEntry; onChange: () => void }) {
  const router = useRouter();
  const settings = useSettings((s) => s.settings);
  const showToast = useUI((s) => s.showToast);
  const [menuOpen, setMenuOpen] = useState(false);

  const nextEp = Math.min((entry.episodes || entry.progress + 1), entry.progress + 1);

  const update = async (patch: Partial<ListEntry>) => {
    const next = { ...entry, ...patch, updatedAt: Date.now() };
    await putListEntry(next);
    pushEntryChange(next, settings);
    onChange();
  };

  return (
    <div className="group min-w-0">
      <div className="relative">
        <button onClick={() => router.push(`/watch?v=${entry.mediaId}&ep=${nextEp}`)} className="block w-full">
          <div className="relative aspect-video overflow-hidden rounded-xl bg-surface2">
            {/* eslint-disable-next-line @next/next/no-img-element */}
            <img src={entry.cover} alt={entry.title} loading="lazy" className="absolute inset-0 h-full w-full object-cover" />
            <span className="absolute bottom-1 right-1 rounded bg-black/80 px-1 py-0.5 text-xs font-medium text-white">
              {entry.progress}/{entry.episodes || "?"} EP
            </span>
            <span className={`absolute left-1.5 top-1.5 rounded-full px-2 py-0.5 text-[11px] font-medium ${statusPillClass(entry.status)}`}>
              {STATUS_LABELS[entry.status]}
            </span>
          </div>
        </button>
        <span className="absolute bottom-0 left-0 right-0 h-1 bg-white/30">
          <span className="block h-full bg-brand" style={{ width: `${Math.min(100, (entry.progress / (entry.episodes || 9999)) * 100)}%` }} />
        </span>
      </div>
      <div className="mt-3 flex items-start gap-2">
        <div className="min-w-0 flex-1">
          <Link href={`/anime/${entry.mediaId}`}>
            <h3 className="line-clamp-2-fix text-base font-medium leading-snug">{entry.title}</h3>
          </Link>
          <div className="mt-1 flex items-center gap-2 text-sm text-txt2">
            {entry.score > 0 && (
              <span className="flex items-center gap-1">
                <Star size={13} fill="currentColor" /> {entry.score}
              </span>
            )}
            <span>Ep {entry.progress}</span>
          </div>
          <button
            onClick={() => update({ progress: entry.progress + 1 })}
            className="mt-2 flex items-center gap-1 rounded-full bg-surface px-3 py-1 text-xs font-medium hover:bg-surface2"
          >
            <Plus size={14} /> Watched next episode
          </button>
        </div>
        <div className="relative">
          <button onClick={() => setMenuOpen((o) => !o)} className="rounded-full p-1.5 hover:bg-surface2" aria-label="Entry actions">
            <MoreVertical size={18} />
          </button>
          {menuOpen && (
            <div className="pop-in absolute right-0 top-9 z-30 w-52 overflow-hidden rounded-xl bg-[#f8f8f8] py-2 shadow-[0_4px_32px_rgba(0,0,0,0.4)] dark:bg-[#282828]">
              {(Object.keys(STATUS_LABELS) as ListStatus[])
                .filter((s) => s !== entry.status)
                .map((s) => (
                  <button
                    key={s}
                    onClick={() => {
                      update({ status: s });
                      setMenuOpen(false);
                    }}
                    className="w-full px-4 py-2 text-left text-sm hover:bg-surface2"
                  >
                    Move to {STATUS_LABELS[s]}
                  </button>
                ))}
              <div className="border-t border-line px-4 py-2">
                <p className="text-xs text-txt2">Score</p>
                <div className="mt-1 flex gap-1">
                  {[0, 2, 4, 6, 8, 10].map((s) => (
                    <button
                      key={s}
                      onClick={() => {
                        update({ score: s });
                        setMenuOpen(false);
                      }}
                      className={`h-7 w-7 rounded-full text-xs ${entry.score === s ? "bg-brand text-white" : "bg-surface2 hover:bg-surface"}`}
                    >
                      {s}
                    </button>
                  ))}
                </div>
              </div>
              <button
                onClick={async () => {
                  await removeListEntry(entry.mediaId);
                  showToast("Removed from your list");
                  onChange();
                }}
                className="flex w-full items-center gap-2 border-t border-line px-4 py-2.5 text-left text-sm text-red-400 hover:bg-surface2"
              >
                <Trash2 size={15} /> Remove from list
              </button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}

export default function MyListPage() {
  const [entries, setEntries] = useState<ListEntry[]>([]);
  const [tab, setTab] = useState("all");

  const refresh = async () => {
    setEntries(await getList());
  };

  useEffect(() => {
    refresh();
  }, []);

  const counts = useMemo(() => {
    const c: Record<string, number> = { all: entries.length };
    for (const e of entries) c[e.status] = (c[e.status] || 0) + 1;
    return c;
  }, [entries]);

  const filtered = tab === "all" ? entries : entries.filter((e) => e.status === tab);
  const sorted = [...filtered].sort((a, b) => b.updatedAt - a.updatedAt);

  return (
    <div className="px-4 pt-6">
      <div className="mb-5 flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-3xl font-bold">My List</h1>
        <a href="/settings#data" className="rounded-full bg-surface px-4 py-2 text-sm font-medium hover:bg-surface2">
          Import / export
        </a>
      </div>
      <div className="no-scrollbar mb-6 flex gap-2 overflow-x-auto">
        {TABS.map((t) => (
          <button
            key={t.id}
            onClick={() => setTab(t.id)}
            className={`shrink-0 rounded-lg px-3 py-1.5 text-sm font-medium ${
              tab === t.id ? "bg-[#0f0f0f] text-white dark:bg-[#f1f1f1] dark:text-[#0f0f0f]" : "bg-chip hover:bg-surface2"
            }`}
          >
            {t.label} {counts[t.id] ? `(${counts[t.id]})` : ""}
          </button>
        ))}
      </div>
      {sorted.length === 0 ? (
        <div className="flex flex-col items-center gap-3 py-24 text-center">
          <p className="text-lg font-medium">Your list is empty</p>
          <p className="max-w-md text-sm text-txt2">
            Save anime with the “Save” button on any watch page. Your progress, statuses and scores stay on this device.
          </p>
          <Link href="/" className="mt-2 rounded-full bg-brand px-5 py-2 text-sm font-medium text-white">
            Find something to watch
          </Link>
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-x-4 gap-y-8 sm:grid-cols-2 lg:grid-cols-3 2xl:grid-cols-4">
          {sorted.map((e) => (
            <EntryCard key={e.mediaId} entry={e} onChange={refresh} />
          ))}
        </div>
      )}
    </div>
  );
}
