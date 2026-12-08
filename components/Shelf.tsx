"use client";

import { useRef, useState } from "react";
import { ChevronLeft, ChevronRight } from "lucide-react";
import type { Media } from "@/lib/types";
import AnimeCard from "./AnimeCard";

export function Shelf({ title, items, subtitle }: { title: string; items: Media[]; subtitle?: string }) {
  const scroller = useRef<HTMLDivElement>(null);
  const [hover, setHover] = useState(false);

  const scrollBy = (dir: 1 | -1) => {
    const el = scroller.current;
    if (!el) return;
    el.scrollBy({ left: dir * Math.max(el.clientWidth * 0.9, 300), behavior: "smooth" });
  };

  if (!items?.length) return null;

  return (
    <section className="relative mb-8" onMouseEnter={() => setHover(true)} onMouseLeave={() => setHover(false)}>
      <div className="mb-2 px-1">
        <h2 className="text-xl font-bold">{title}</h2>
        {subtitle && <p className="text-sm text-txt2">{subtitle}</p>}
      </div>
      <div className="relative">
        <div ref={scroller} className="no-scrollbar flex gap-4 overflow-x-auto scroll-smooth pb-1">
          {items.map((m) => (
            <div key={m.id} className="w-[240px] shrink-0 sm:w-[264px]">
              <AnimeCard media={m} />
            </div>
          ))}
        </div>
        {hover && (
          <>
            <button
              onClick={() => scrollBy(-1)}
              className="absolute left-0 top-1/2 z-10 flex h-9 w-9 -translate-y-1/2 items-center justify-center rounded-full bg-[#f8f8f8] text-txt shadow-md hover:bg-[#e5e5e5] dark:bg-[#272727] dark:text-txt dark:hover:bg-[#3d3d3d]"
              aria-label="Scroll left"
            >
              <ChevronLeft size={22} />
            </button>
            <button
              onClick={() => scrollBy(1)}
              className="absolute right-0 top-1/2 z-10 flex h-9 w-9 -translate-y-1/2 items-center justify-center rounded-full bg-[#f8f8f8] text-txt shadow-md hover:bg-[#e5e5e5] dark:bg-[#272727] dark:text-txt dark:hover:bg-[#3d3d3d]"
              aria-label="Scroll right"
            >
              <ChevronRight size={22} />
            </button>
          </>
        )}
      </div>
    </section>
  );
}

export function Grid({ items, className }: { items: Media[]; className?: string }) {
  return (
    <div className={`grid grid-cols-1 gap-x-4 gap-y-8 sm:grid-cols-2 lg:grid-cols-3 2xl:grid-cols-4 ${className || ""}`}>
      {items.map((m) => (
        <AnimeCard key={m.id} media={m} />
      ))}
    </div>
  );
}

export function CardSkeleton({ count = 8, horizontal }: { count?: number; horizontal?: boolean }) {
  return (
    <div className={horizontal ? "flex gap-4 overflow-hidden" : "grid grid-cols-1 gap-x-4 gap-y-8 sm:grid-cols-2 lg:grid-cols-3 2xl:grid-cols-4"}>
      {Array.from({ length: count }).map((_, i) => (
        <div key={i} className={horizontal ? "w-[240px] shrink-0" : ""}>
          <div className="skeleton aspect-video w-full rounded-xl" />
          <div className="mt-3 flex gap-3">
            <div className="skeleton h-9 w-9 rounded-full" />
            <div className="flex-1">
              <div className="skeleton h-4 w-11/12 rounded" />
              <div className="skeleton mt-2 h-3 w-2/3 rounded" />
              <div className="skeleton mt-1 h-3 w-1/2 rounded" />
            </div>
          </div>
        </div>
      ))}
    </div>
  );
}

