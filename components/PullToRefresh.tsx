"use client";

/**
 * YouTube-style pull-to-refresh.
 *
 * While the page is scrolled to the very top, a downward drag pulls in a
 * spinner (rubber-band feel); releasing past the threshold fires onRefresh.
 * Only active on touch devices; mouse wheel users refresh by reloading.
 */

import { useEffect, useRef, useState } from "react";

const THRESHOLD = 72;
const MAX_PULL = 110;

export default function PullToRefresh({ onRefresh }: { onRefresh: () => Promise<void> | void }) {
  const [pull, setPull] = useState(0);
  const [refreshing, setRefreshing] = useState(false);
  const startY = useRef<number | null>(null);
  const prevY = useRef<number | null>(null);
  const velRef = useRef(0);

  useEffect(() => {
    const onTouchStart = (e: TouchEvent) => {
      if (window.scrollY > 2) return;
      startY.current = e.touches[0].clientY;
      prevY.current = startY.current;
      velRef.current = 0;
    };

    const onTouchMove = (e: TouchEvent) => {
      if (startY.current === null) return;
      const y = e.touches[0].clientY;
      velRef.current = y - (prevY.current ?? y);
      prevY.current = y;
      if (window.scrollY > 2) return;
      const dy = y - startY.current;
      if (dy > 0) {
        // rubber band: resistance grows the further you pull
        const rubber = 1 - Math.min(dy, 260) / 520;
        setPull(Math.min(MAX_PULL, dy * rubber * 0.55));
        // keep the browser from also scrolling (only while pulling down)
        if (e.cancelable) e.preventDefault();
      } else {
        setPull(0);
      }
    };

    const onTouchEnd = () => {
      const dragged = pull;
      startY.current = null;
      prevY.current = null;
      if (dragged >= THRESHOLD * 0.75) {
        setRefreshing(true);
        setPull(THRESHOLD);
        Promise.resolve(onRefresh()).finally(() => {
          // spin at least a beat so the state is perceivable
          setTimeout(() => {
            setRefreshing(false);
            setPull(0);
          }, 450);
        });
      } else {
        setPull(0);
      }
    };

    window.addEventListener("touchstart", onTouchStart, { passive: true });
    window.addEventListener("touchmove", onTouchMove, { passive: false });
    window.addEventListener("touchend", onTouchEnd);
    window.addEventListener("touchcancel", onTouchEnd);
    return () => {
      window.removeEventListener("touchstart", onTouchStart);
      window.removeEventListener("touchmove", onTouchMove);
      window.removeEventListener("touchend", onTouchEnd);
      window.removeEventListener("touchcancel", onTouchEnd);
    };
  }, [onRefresh, pull]);

  if (pull <= 0 && !refreshing) return null;

  const ready = pull >= THRESHOLD * 0.75;
  return (
    <div
      aria-hidden
      style={{
        height: pull,
        transition: startY.current === null ? "height 180ms ease, opacity 180ms ease" : "none",
        opacity: pull > 6 ? 1 : 0,
      }}
      className="pointer-events-none flex items-start justify-center overflow-hidden"
    >
      <span
        className={`mt-2 flex h-9 w-9 items-center justify-center rounded-full bg-surface2 shadow ${refreshing ? "" : ""}`}
        style={{ transform: refreshing ? "rotate(360deg)" : `rotate(${(pull / MAX_PULL) * 240}deg)`, transition: refreshing ? "transform 420ms linear" : "none" }}
      >
        <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" className={refreshing ? "animate-spin text-txt" : ready ? "text-txt" : "text-txt2"}>
          <path d="M21 12a9 9 0 1 1-2.64-6.36" />
          <path d="M21 3v6h-6" className={refreshing ? "hidden" : ""} />
        </svg>
      </span>
    </div>
  );
}
