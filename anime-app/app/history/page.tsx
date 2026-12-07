"use client";

/**
 * Watch history — same-to-same layout as the YouTube app's You/Account page
 * from the screen recording:
 *
 *   [identity card: avatar · name · handle · View-channel pill]
 *   History >                       (header with chevron)
 *   [horizontal row of 16:9 thumbnails with EP badge + red progress bar]
 *   Playlists                       (header)
 *   [square-tile rows: Liked episodes / Watch later / Downloads · count · …]
 *   Full watch history list grouped by day (Today / Yesterday / …)
 *   [search + pause/clear controls]
 */

import { useEffect, useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import { ChevronRight, Clock, MoreVertical, Search, X } from "lucide-react";
import { clearHistory, countLikes, getDownloads, getHistory, getList, removeHistory } from "@/lib/db";
import { useSettings, useUI } from "@/lib/stores";
import { dateAgoLabel } from "@/lib/format";
import { AVATAR_SET, avatarBackground, avatarEmoji } from "@/lib/i18n";
import type { HistoryEntry, ListEntry } from "@/lib/types";

export default function HistoryPage() {
  const router = useRouter();
  const [entries, setEntries] = useState<HistoryEntry[]>([]);
  const [lists, setLists] = useState<ListEntry[]>([]);
  const [downloads, setDownloads] = useState<{ total: number; cover: string | null }>({ total: 0, cover: null });
  const [likeCount, setLikeCount] = useState(0);
  const [q, setQ] = useState("");
  const settings = useSettings((s) => s.settings);
  const update = useSettings((s) => s.update);
  const showToast = useUI((s) => s.showToast);

  const refresh = async () => {
    const [h, l, d, likes] = await Promise.all([getHistory(), getList(), getDownloads(), countLikes()]);
    setEntries(h);
    setLists(l);
    setDownloads({ total: d.length, cover: d.length ? d[d.length - 1].cover || null : null });
    setLikeCount(likes);
  };

  useEffect(() => {
    refresh();
    // coming back from the player / switching tabs refreshes the list —
    // the very first read after a cold open can race the DB open
    const onShow = () => refresh();
    window.addEventListener("focus", onShow);
    document.addEventListener("visibilitychange", onShow);
    return () => {
      window.removeEventListener("focus", onShow);
      document.removeEventListener("visibilitychange", onShow);
    };
  }, []);

  const filtered = useMemo(() => entries.filter((e) => e.title.toLowerCase().includes(q.toLowerCase())), [entries, q]);

  const groups = useMemo(() => {
    const byDate = new Map<string, HistoryEntry[]>();
    for (const e of filtered) {
      const label = dateAgoLabel(e.watchedAt);
      if (!byDate.has(label)) byDate.set(label, []);
      byDate.get(label)!.push(e);
    }
    return Array.from(byDate.entries());
  }, [filtered]);

  const planned = lists.filter((l) => l.status === "plan").length;

  return (
    <div className="mx-auto max-w-[1000px] px-3 pb-16 sm:px-4">
      {/* identity card — YouTube account header */}
      <div className="flex items-center gap-4 rounded-2xl bg-surface p-4">
        <span
          className="flex h-14 w-14 shrink-0 items-center justify-center rounded-full text-2xl"
          style={{ background: avatarBackground(settings.profileAvatar) }}
          aria-label="avatar"
        >
          {avatarEmoji(settings.profileAvatar || AVATAR_SET[0])}
        </span>
        <div className="min-w-0 flex-1">
          <p className="truncate text-[17px] font-semibold">{settings.profileName || "Guest"}</p>
          <p className="truncate text-xs text-txt2">@{(settings.profileName || "guest").toLowerCase().replace(/\s+/g, "")} · {(settings.anilistUserName || settings.malUserName) ? `connected: ${settings.anilistUserName || settings.malUserName}` : "local account"}</p>
        </div>
        <Link href="/profile" className="shrink-0 rounded-full bg-bg px-4 py-2 text-[13px] font-medium">
          View channel
        </Link>
      </div>

      {/* History header + horizontal thumbnail row — exactly the recording */}
      {filtered.length > 0 && (
        <section className="mt-6">
          <div className="mb-1 flex items-center justify-between">
            <h2 className="text-[17px] font-bold">History</h2>
            <button onClick={() => showToast("Showing all watch history below")} className="flex items-center gap-0.5 text-sm text-txt2">
              <ChevronRight size={18} />
            </button>
          </div>
          <div className="no-scrollbar -mx-3 flex gap-3 overflow-x-auto px-3 pb-2 sm:mx-0 sm:px-0">
            {filtered.slice(0, 12).map((h) => (
              <button
                key={h.key}
                onClick={() => router.push(`/watch?v=${h.mediaId}&ep=${h.ep}`)}
                className="w-[150px] shrink-0 text-left sm:w-[168px]"
              >
                <div className="relative aspect-video w-full overflow-hidden rounded-xl bg-surface2">
                  {/* eslint-disable-next-line @next/next/no-img-element */}
                  <img src={h.cover} alt="" loading="lazy" className="absolute inset-0 h-full w-full object-cover" />
                  <span className="absolute bottom-1.5 right-1.5 rounded bg-black/80 px-1.5 py-0.5 text-[11px] font-medium text-white">EP {h.ep}</span>
                  {/* red watched progress — YouTube history row parity */}
                  <div className="absolute bottom-0 left-0 right-0 h-[3px] bg-white/25">
                    <div className="h-full bg-red-600" style={{ width: `${Math.min(100, (h.position / (h.duration || 1)) * 100)}%` }} />
                  </div>
                </div>
                <p className="mt-1.5 line-clamp-2 text-[13px] font-medium leading-snug">{h.title}</p>
                <p className="mt-0.5 text-[11px] text-txt2">{dateAgoLabel(h.watchedAt)}</p>
              </button>
            ))}
          </div>
        </section>
      )}

      {/* Playlists rows — Liked / Watch later / Downloads (Library parity) */}
      <section className="mt-5">
        <h2 className="mb-1 text-[17px] font-bold">Playlists</h2>
        <div className="overflow-hidden rounded-2xl bg-surface">
          <PlaylistRow
            label="Liked episodes"
            count={likeCount}
            icon={<span className="text-lg">❤️</span>}
            onClick={() => router.push("/my-list")}
          />
          <PlaylistRow
            label="Watch later"
            count={planned}
            icon={<span className="text-lg">🕒</span>}
            onClick={() => router.push("/my-list")}
          />
          <PlaylistRow
            label="Downloads"
            count={downloads.total}
            icon={downloads.cover ? (
              // eslint-disable-next-line @next/next/no-img-element
              <img src={downloads.cover} alt="" className="h-9 w-9 rounded object-cover" />
            ) : (
              <span className="text-lg">⬇️</span>
            )}
            onClick={() => router.push("/downloads")}
          />
        </div>
      </section>

      {/* full history — grouped list with search + controls */}
      <div className="mt-8 mb-4 flex items-center justify-between">
        <h2 className="text-[17px] font-bold">All watch history</h2>
        <div className="flex items-center gap-2">
          <button
            onClick={async () => {
              await update({ pauseHistory: !settings.pauseHistory });
              showToast(settings.pauseHistory ? "Watch history paused" : "Watch history on");
            }}
            className="flex items-center gap-1.5 rounded-full bg-surface px-3.5 py-2 text-[13px] font-medium hover:bg-surface2"
          >
            {settings.pauseHistory ? <X size={15} /> : <Clock size={15} />}
            {settings.pauseHistory ? "Paused" : "Pause"}
          </button>
          <button
            onClick={async () => {
              await clearHistory();
              refresh();
              showToast("Watch history cleared");
            }}
            className="rounded-full bg-surface px-3.5 py-2 text-[13px] font-medium hover:bg-surface2"
          >
            Clear all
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
        <div className="flex flex-col items-center gap-3 py-20 text-center">
          <p className="text-lg font-medium">No watch history yet</p>
          <p className="max-w-md text-sm text-txt2">Episodes you play will appear here so you can pick up where you left off.</p>
        </div>
      ) : (
        groups.map(([label, list]) => (
          <section key={label} className="mb-8">
            <h3 className="mb-3 text-[15px] font-bold">{label}</h3>
            <div className="flex flex-col divide-y divide-line">
              {list.map((h) => (
                <div key={h.key} className="flex items-center gap-4 py-3">
                  <button
                    onClick={() => router.push(`/watch?v=${h.mediaId}&ep=${h.ep}`)}
                    className="relative aspect-video w-[140px] shrink-0 overflow-hidden rounded-lg bg-surface2 sm:w-[210px]"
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
                      <div className="h-full bg-red-600" style={{ width: `${Math.min(100, (h.position / (h.duration || 1)) * 100)}%` }} />
                    </div>
                    <p className="mt-1 text-xs text-txt2">
                      {Math.round((h.duration - h.position) / 60)} min left • watched {new Date(h.watchedAt).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" })}
                    </p>
                  </div>
                  <button
                    onClick={async () => {
                      await removeHistory(h.key);
                      refresh();
                    }}
                    className="rounded-full p-2 hover:bg-surface2"
                    aria-label="Remove from watch history"
                  >
                    <MoreVertical size={18} />
                  </button>
                </div>
              ))}
            </div>
          </section>
        ))
      )}
    </div>
  );
}

function PlaylistRow({ label, count, icon, onClick }: { label: string; count: number; icon: React.ReactNode; onClick: () => void }) {
  return (
    <button onClick={onClick} className="flex w-full items-center gap-3 border-b border-line px-4 py-3 text-left last:border-b-0 hover:bg-surface2">
      <span className="flex h-9 w-9 shrink-0 items-center justify-center overflow-hidden rounded-lg bg-surface2">{icon}</span>
      <span className="min-w-0 flex-1">
        <span className="block truncate text-[15px] font-medium">{label}</span>
        <span className="block text-xs text-txt2">{count > 0 ? `${count} ${count === 1 ? "item" : "items"} · Private` : "Empty · Private"}</span>
      </span>
      <ChevronRight size={16} className="text-txt2" />
    </button>
  );
}
