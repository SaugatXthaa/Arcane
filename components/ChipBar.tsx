"use client";

import { useEffect, useRef, useState } from "react";

export interface Chip {
  id: string;
  label: string;
}

/**
 * Genre / topic chip bar — YouTube parity:
 *  · pure finger drag, both directions, NO arrow buttons (removed: they
 *    sat over the chips and half the drags died on them)
 *  · the scroller claims pan-x touch-action so vertical page gestures never
 *    steal a horizontal drag, and overscroll containment keeps the pull-to-
 *    refresh from firing mid-slide
 *  · the active chip auto-scrolls into view (YouTube behavior)
 *  · the bar fully fades away when the feed scrolls down and slides back on
 *    the first upward scroll
 */
export default function ChipBar({ chips, active, onSelect, sticky = true }: { chips: Chip[]; active: string; onSelect: (id: string) => void; sticky?: boolean }) {
  const scroller = useRef<HTMLDivElement>(null);
  const [gone, setGone] = useState(false);
  const lastY = useRef(0);

  useEffect(() => {
    const onScroll = () => {
      const y = window.scrollY;
      const down = y - lastY.current > 6;
      const up = lastY.current - y > 4;
      if (down && y > 90) setGone(true);
      else if (up || y <= 90) setGone(false);
      lastY.current = y;
    };
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  }, []);

  // keep the active chip visible (centered like YouTube) whenever it changes
  useEffect(() => {
    const el = scroller.current;
    if (!el) return;
    const target = el.querySelector<HTMLElement>(`[data-chip="${CSS.escape(active)}"]`);
    if (!target) return;
    const left = target.offsetLeft - (el.clientWidth - target.offsetWidth) / 2;
    el.scrollTo({ left: Math.max(0, left), behavior: "smooth" });
  }, [active]);

  return (
    <div
      className={`chipbar relative -mx-1 transition-[opacity,transform] duration-200 ease-out ${sticky && !gone ? "glass-bar sticky top-14 z-30" : sticky ? "sticky top-14 z-30" : ""} ${gone ? "pointer-events-none -translate-y-3 opacity-0" : "translate-y-0 opacity-100"}`}
    >
      <div
        ref={scroller}
        className="no-scrollbar flex gap-3 overflow-x-auto px-1 py-3 pb-3"
        style={{ touchAction: "pan-x", overscrollBehaviorX: "contain", WebkitOverflowScrolling: "touch" }}
      >
        {chips.map((c) => {
          const isActive = c.id === active;
          return (
            <button
              key={c.id}
              data-chip={c.id}
              onClick={() => onSelect(c.id)}
              className={`shrink-0 whitespace-nowrap rounded-lg px-3 py-1.5 text-sm font-medium transition-colors ${
                isActive ? "glass-chip-active text-[#0f0f0f] dark:text-white" : "glass-chip text-txt hover:bg-surface2"
              }`}
            >
              {c.label}
            </button>
          );
        })}
      </div>
    </div>
  );
}
