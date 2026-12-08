"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { getScheduleDay, titleOf, stripHtml } from "@/lib/anilist";
import type { AiringScheduleItem } from "@/lib/anilist";
import { compactNumber } from "@/lib/format";

/* The schedule is anchored to the DEVICE's local calendar — never UTC.
   AniList hands us absolute Unix instants; grouping them by local midnight
   is what makes "Wednesday 9" actually start with the 2 AM / 3 AM entries
   of that Wednesday and keep Tuesday's late-evening shows on Tuesday. */

function localMidnight(d: Date): Date {
  const u = new Date(d.getFullYear(), d.getMonth(), d.getDate());
  return u;
}

function dayKey(d: Date): string {
  // stable per-local-calendar-day key (label uses local getters, no UTC drift)
  return `${d.getFullYear()}-${d.getMonth() + 1}-${d.getDate()}`;
}

function addDays(d: Date, n: number): Date {
  const u = new Date(d.getFullYear(), d.getMonth(), d.getDate() + n);
  return u;
}

export default function SchedulePage() {
  const router = useRouter();
  const [today, setToday] = useState<Date | null>(null);
  const [selected, setSelected] = useState<Date | null>(null);
  const [items, setItems] = useState<AiringScheduleItem[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [now, setNow] = useState(() => Date.now());
  const stripRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const t = new Date();
    setToday(t);
    setSelected(t);
    // flip "upcoming" → "aired" live as each airing time passes
    const iv = setInterval(() => setNow(Date.now()), 30_000);
    return () => clearInterval(iv);
  }, []);

  const target = selected;

  // scroll the selected chip into view when the selection changes
  useEffect(() => {
    if (!target || !today) return;
    const strip = stripRef.current;
    if (!strip) return;
    const chip = strip.querySelector<HTMLElement>(`[data-day="${dayKey(target)}"]`);
    if (chip) chip.scrollIntoView({ behavior: "smooth", inline: "center", block: "nearest" });
  }, [target, today]);

  useEffect(() => {
    if (!target) return;
    setItems(null);
    setError(null);
    // LOCAL day window: [local midnight, next local midnight)
    const from = Math.floor(localMidnight(target).getTime() / 1000);
    const to = Math.floor(addDays(target, 1).getTime() / 1000);
    getScheduleDay(from, to)
      .then(setItems)
      .catch((e) => setError(e.message || "Failed to load schedule"));
  }, [target]);

  // 15-date strip: seven days back through seven days ahead — past days show
  // everything as aired, future days as upcoming, exact date and time.
  const stripDays = useMemo(() => {
    if (!today) return [];
    return Array.from({ length: 15 }, (_, i) => addDays(today, i - 7));
  }, [today]);

  const header = target
    ? target.toLocaleDateString(undefined, { weekday: "long", month: "long", day: "numeric" })
    : "";

  return (
    <div className="px-4 pt-6">
      <h1 className="mb-5 text-3xl font-bold">Airing schedule</h1>

      <div ref={stripRef} className="no-scrollbar mb-5 flex gap-2 overflow-x-auto pb-1">
        {stripDays.map((d) => {
          const isToday = today ? dayKey(d) === dayKey(today) : false;
          const isActive = target ? dayKey(d) === dayKey(target) : false;
          return (
            <button
              key={dayKey(d)}
              data-day={dayKey(d)}
              onClick={() => {
                setSelected(d);
                window.scrollTo({ top: 0 });
              }}
              className={`flex shrink-0 flex-col items-center rounded-xl px-4 py-2 ${isActive ? "bg-[#0f0f0f] text-white dark:bg-[#f1f1f1] dark:text-[#0f0f0f]" : "bg-chip hover:bg-surface2"}`}
            >
              <span className="text-sm font-medium">
                {d.toLocaleDateString(undefined, { weekday: "short" })}
                {isToday && <span className="ml-1.5 text-xs opacity-70">today</span>}
              </span>
              <span className="text-xs opacity-70">
                {d.toLocaleDateString(undefined, { month: "short", day: "numeric" })}
              </span>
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
          {items.map((s, idx) => {
            // Aired is decided by the REAL airing instant vs now — never by a
            // cached timeUntilAiring value. Past days therefore always read
            // "aired", and "upcoming" flips to "aired" while you watch.
            const aired = s.airingAt * 1000 <= now;
            return (
              <div key={`${s.media.id}-${s.episode}-${idx}`} className="flex items-center gap-4">
                <div className="w-16 shrink-0 text-center">
                  <p className="text-sm font-medium">
                    {new Date(s.airingAt * 1000).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })}
                  </p>
                  <p className={`text-xs font-medium ${aired ? "text-emerald-400" : "text-txt2"}`}>
                    {aired ? "aired" : "upcoming"}
                  </p>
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
            );
          })}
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
