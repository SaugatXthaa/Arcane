"use client";

import { useEffect, useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import { getScheduleDay, titleOf, stripHtml } from "@/lib/anilist";
import type { AiringScheduleItem } from "@/lib/anilist";
import { compactNumber } from "@/lib/format";

const DAYS = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];

function startOfDayUTC(d: Date): number {
  const u = new Date(d);
  u.setUTCHours(0, 0, 0, 0);
  return Math.floor(u.getTime() / 1000);
}

export default function SchedulePage() {
  const router = useRouter();
  const [today, setToday] = useState<Date | null>(null);
  const [dayOffset, setDayOffset] = useState(0);
  const [items, setItems] = useState<AiringScheduleItem[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setToday(new Date());
  }, []);

  const target = useMemo(() => (today ? new Date(today.getTime() + dayOffset * 86400e3) : null), [dayOffset, today]);

  useEffect(() => {
    if (!target) return;
    setItems(null);
    setError(null);
    const from = startOfDayUTC(target);
    const to = from + 86399;
    getScheduleDay(from, to)
      .then(setItems)
      .catch((e) => setError(e.message || "Failed to load schedule"));
  }, [target]);

  const header = target ? target.toLocaleDateString(undefined, { weekday: "long", month: "long", day: "numeric" }) : "";

  return (
    <div className="px-4 pt-6">
      <h1 className="mb-5 text-3xl font-bold">Airing schedule</h1>
      <div className="no-scrollbar mb-6 flex gap-2 overflow-x-auto">
        {DAYS.map((d, i) => {
          const isActive = today ? ((today.getDay() + dayOffset) % 7) === i : false;
          return (
            <button
              key={d}
              onClick={() => today && setDayOffset((i - today.getDay() + 7) % 7)}
              className={`shrink-0 rounded-lg px-4 py-2 text-sm font-medium ${isActive ? "bg-[#0f0f0f] text-white dark:bg-[#f1f1f1] dark:text-[#0f0f0f]" : "bg-chip hover:bg-surface2"}`}
            >
              {d}
              {today && i === today.getDay() && <span className="ml-1.5 text-xs opacity-70">today</span>}
            </button>
          );
        })}
      </div>

      <p className="mb-4 text-sm text-txt2">{header}</p>

      {error && <p className="py-8 text-center text-sm text-red-400">{error}</p>}
      {!items && !error && (
        <div className="flex flex-col gap-4">
          {Array.from({ length: 6 }).map((_, i) => (
            <div key={i} className="flex gap-4">
              <div className="skeleton aspect-video w-[180px] rounded-xl" />
              <div className="flex-1">
                <div className="skeleton h-5 w-2/3 rounded" />
                <div className="skeleton mt-2 h-4 w-1/3 rounded" />
              </div>
            </div>
          ))}
        </div>
      )}

      {items && (
        <div className="flex flex-col gap-5">
          {items.length === 0 && <p className="py-16 text-center text-txt2">Nothing scheduled for this day.</p>}
          {items.map((s, idx) => (
            <div key={`${s.media.id}-${s.episode}-${idx}`} className="flex items-center gap-4">
              <div className="w-16 shrink-0 text-center">
                <p className="text-sm font-medium">
                  {new Date(s.airingAt * 1000).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })}
                </p>
                <p className="text-xs text-txt2">{s.timeUntilAiring > 0 ? "upcoming" : "aired"}</p>
              </div>
              <button
                onClick={() => router.push(`/watch?v=${s.media.id}&ep=1`)}
                className="relative aspect-video w-[168px] shrink-0 overflow-hidden rounded-xl bg-surface2"
              >
                {/* eslint-disable-next-line @next/next/no-img-element */}
                <img src={s.media.cover} alt="" loading="lazy" className="absolute inset-0 h-full w-full object-cover" />
                <span className="absolute bottom-1 right-1 rounded bg-black/80 px-1 py-0.5 text-xs font-medium text-white">EP {s.episode}</span>
              </button>
              <ScheduleInfo item={s} />
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

function ScheduleInfo({ item }: { item: AiringScheduleItem }) {
  const router = useRouter();
  return (
    <div className="min-w-0 flex-1">
      <button onClick={() => router.push(`/watch?v=${item.media.id}&ep=${Math.max(1, item.episode - 1)}`)} className="block text-left">
        <h3 className="line-clamp-2-fix font-medium leading-snug">{titleOf(item.media)}</h3>
      </button>
      <p className="mt-1 text-sm text-txt2">
        {compactNumber(item.media.popularity)} views • {item.media.studio || "Unknown Studio"}
      </p>
      <p className="line-clamp-1 mt-1 text-sm text-txt2">{stripHtml(item.media.description).slice(0, 90)}…</p>
    </div>
  );
}
