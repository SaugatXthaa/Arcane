"use client";

import { useEffect, useRef, useState } from "react";
import { ListPlus, Check } from "lucide-react";
import type { Media, ListEntry, ListStatus } from "@/lib/types";
import { getListEntry, putListEntry, removeListEntry } from "@/lib/db";
import { pushEntryChange } from "@/lib/sync";
import { useSettings, useUI } from "@/lib/stores";
import { titleOf } from "@/lib/anilist";

export const STATUS_LABELS: Record<ListStatus, string> = {
  watching: "Watching",
  completed: "Completed",
  plan: "Plan to watch",
  on_hold: "On hold",
  dropped: "Dropped",
  rewatching: "Rewatching",
};

export function statusPillClass(s: ListStatus): string {
  const map: Record<ListStatus, string> = {
    watching: "bg-green-700/20 text-green-500",
    completed: "bg-blue-700/20 text-blue-400",
    plan: "bg-yellow-600/20 text-yellow-500",
    on_hold: "bg-orange-600/20 text-orange-400",
    dropped: "bg-red-700/20 text-red-400",
    rewatching: "bg-purple-700/20 text-purple-400",
  };
  return map[s];
}

export interface ListButtonHandle {
  entry: ListEntry | null;
  refresh: () => void;
}

/** YouTube-style "Save to list" pill with status dropdown. */
export default function SaveToList({ media, onChange, compact }: { media: Media; onChange?: (e: ListEntry | null) => void; compact?: boolean }) {
  const [entry, setEntry] = useState<ListEntry | null>(null);
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLDivElement>(null);
  const settings = useSettings((s) => s.settings);
  const showToast = useUI((s) => s.showToast);

  const refresh = async () => {
    setEntry((await getListEntry(media.id)) || null);
  };

  useEffect(() => {
    refresh();
    const onDoc = (e: MouseEvent) => {
      if (!ref.current?.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener("mousedown", onDoc);
    return () => document.removeEventListener("mousedown", onDoc);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [media.id]);

  const save = async (status: ListStatus | null) => {
    if (status === null) {
      await removeListEntry(media.id);
      setEntry(null);
      onChange?.(null);
      showToast("Removed from your list");
      return;
    }
    const now = Date.now();
    const next: ListEntry = entry
      ? { ...entry, status, updatedAt: now }
      : {
          mediaId: media.id,
          idMal: media.idMal,
          title: titleOf(media),
          cover: media.cover,
          episodes: media.episodes,
          status,
          progress: 0,
          score: 0,
          addedAt: now,
          updatedAt: now,
          source: "local",
        };
    await putListEntry(next);
    setEntry(next);
    onChange?.(next);
    pushEntryChange(next, settings);
    showToast(`Saved to “${STATUS_LABELS[status]}”`);
  };

  return (
    <div className="relative shrink-0" ref={ref}>
      <button
        onClick={() => setOpen((o) => !o)}
        className={`flex items-center gap-2 whitespace-nowrap rounded-full px-4 py-2 text-sm font-medium ${compact ? "px-3.5 py-2 text-[13px]" : ""} ${entry ? "bg-surface2 text-txt" : "bg-surface hover:bg-surface2"}`}
      >
        {entry ? <Check size={compact ? 16 : 18} /> : <ListPlus size={compact ? 16 : 18} />}
        {entry ? (compact ? STATUS_LABELS[entry.status] : STATUS_LABELS[entry.status]) : compact ? "Add to list" : "Save"}
      </button>
      {open && (
        <div className="pop-in absolute right-0 top-11 z-40 w-52 overflow-hidden rounded-xl bg-[#f8f8f8] py-2 shadow-[0_4px_32px_rgba(0,0,0,0.4)] dark:bg-[#282828]">
          <p className="px-4 py-1 text-xs uppercase tracking-wide text-txt2">Add to list</p>
          {(Object.keys(STATUS_LABELS) as ListStatus[]).map((s) => (
            <button
              key={s}
              onClick={() => {
                save(s);
                setOpen(false);
              }}
              className="flex w-full items-center justify-between px-4 py-2 text-sm hover:bg-surface2"
            >
              {STATUS_LABELS[s]}
              {entry?.status === s && <Check size={16} />}
            </button>
          ))}
          {entry && (
            <button
              onClick={() => {
                save(null);
                setOpen(false);
              }}
              className="w-full border-t border-line px-4 py-2 text-left text-sm text-txt2 hover:bg-surface2"
            >
              Remove from list
            </button>
          )}
        </div>
      )}
    </div>
  );
}
