"use client";

import { useEffect, useRef, useState } from "react";
import { ChevronLeft, ChevronRight } from "lucide-react";

export interface Chip {
  id: string;
  label: string;
}

export default function ChipBar({ chips, active, onSelect, sticky = true }: { chips: Chip[]; active: string; onSelect: (id: string) => void; sticky?: boolean }) {
  const scroller = useRef<HTMLDivElement>(null);
  const [atStart, setAtStart] = useState(true);
  const [atEnd, setAtEnd] = useState(false);

  const update = () => {
    const el = scroller.current;
    if (!el) return;
    setAtStart(el.scrollLeft <= 2);
    setAtEnd(el.scrollLeft + el.clientWidth >= el.scrollWidth - 2);
  };

  useEffect(() => {
    update();
    const el = scroller.current;
    el?.addEventListener("scroll", update, { passive: true });
    window.addEventListener("resize", update);
    return () => {
      el?.removeEventListener("scroll", update);
      window.removeEventListener("resize", update);
    };
  }, [chips]);

  return (
    <div className={`chipbar relative -mx-1 transition-transform duration-300 ${sticky ? "sticky top-14 z-30 bg-bg" : ""}`}>
      {!atStart && (
        <button
          onClick={() => scroller.current?.scrollBy({ left: -300, behavior: "smooth" })}
          className="absolute left-0 top-1/2 z-10 flex h-8 w-8 -translate-y-1/2 items-center justify-center rounded-full bg-[#f8f8f8] shadow-md dark:bg-[#272727]"
          aria-label="Scroll chips left"
        >
          <ChevronLeft size={18} />
        </button>
      )}
      <div ref={scroller} className="no-scrollbar flex gap-3 overflow-x-auto px-1 py-3">
        {chips.map((c) => {
          const isActive = c.id === active;
          return (
            <button
              key={c.id}
              onClick={() => onSelect(c.id)}
              className={`shrink-0 whitespace-nowrap rounded-lg px-3 py-1.5 text-sm font-medium transition-colors ${
                isActive ? "bg-[#0f0f0f] text-white dark:bg-[#f1f1f1] dark:text-[#0f0f0f]" : "bg-chip hover:bg-surface2"
              }`}
            >
              {c.label}
            </button>
          );
        })}
      </div>
      {!atEnd && (
        <button
          onClick={() => scroller.current?.scrollBy({ left: 300, behavior: "smooth" })}
          className="absolute right-0 top-1/2 z-10 flex h-8 w-8 -translate-y-1/2 items-center justify-center rounded-full bg-[#f8f8f8] shadow-md dark:bg-[#272727]"
          aria-label="Scroll chips right"
        >
          <ChevronRight size={18} />
        </button>
      )}
    </div>
  );
}
