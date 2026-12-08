"use client";

/**
 * ClassicReader — the secondary reader (Yomou parity): paged (LTR/RTL),
 * vertical scroll and webtoon long-strip, with zoom, crop, gap, fit modes,
 * volume-key paging and tap zones. The 3D CurlReader stays the default.
 */

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { ChevronLeft, ChevronRight, X } from "lucide-react";

export type ClassicMode = "paged" | "vertical" | "webtoon";

export interface ClassicReaderProps {
  pages: string[];
  startIndex: number;
  mode: ClassicMode;
  isRTL: boolean;
  title: string;
  gap: number;
  crop: number;
  fit: "width" | "screen" | "original";
  eInk?: boolean;
  tapZones?: boolean;
  onProgress: (page: number) => void;
  onClose: (lastPageIndex: number) => void;
}

export default function ClassicReader({ pages, startIndex, mode, isRTL, title, gap, crop, fit, eInk, tapZones = true, onProgress, onClose }: ClassicReaderProps) {
  const [index, setIndex] = useState(() => Math.max(0, Math.min(startIndex, pages.length - 1)));
  const [hud, setHud] = useState(true);
  const [zoom, setZoom] = useState(1);
  const rootRef = useRef<HTMLDivElement>(null);
  const total = pages.length;

  const go = useCallback(
    (delta: number) => {
      setIndex((i) => {
        const next = Math.max(0, Math.min(i + delta, total - 1));
        if (next !== i) onProgress(next);
        return next;
      });
    },
    [onProgress, total]
  );

  // scroll-position progress in vertical/webtoon modes
  useEffect(() => {
    if (mode === "paged") return;
    const onScroll = () => {
      const els = document.querySelectorAll("[data-cr-page]");
      let current = 0;
      els.forEach((el, i) => {
        if ((el as HTMLElement).getBoundingClientRect().top < window.innerHeight * 0.6) current = i;
      });
      setIndex(current);
      onProgress(current);
    };
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  }, [mode, onProgress]);

  // volume + arrow keys
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose(index);
      if (e.key === "ArrowLeft") go(isRTL ? 1 : -1);
      if (e.key === "ArrowRight") go(isRTL ? -1 : 1);
      if (e.key === "VolumeUp") {
        e.preventDefault();
        go(isRTL ? 1 : -1);
      }
      if (e.key === "VolumeDown") {
        e.preventDefault();
        go(isRTL ? -1 : 1);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [go, index, isRTL, onClose]);

  // resume: jump to the saved page once
  const resumedRef = useRef(false);
  useEffect(() => {
    if (resumedRef.current || mode === "paged") return;
    if (startIndex <= 0) return;
    resumedRef.current = true;
    requestAnimationFrame(() => {
      const el = document.querySelectorAll("[data-cr-page]")[Math.min(startIndex, total - 1)];
      el?.scrollIntoView();
    });
  }, [mode, startIndex, total]);

  const pageStyle = useMemo(() => {
    const cropPx = crop > 0 ? `${crop}%` : undefined;
    if (mode === "webtoon") {
      return { width: "100%", display: "block", clipPath: cropPx ? `inset(0 0 ${cropPx} 0)` : undefined } as React.CSSProperties;
    }
    return {
      width: fit === "original" ? "auto" : "100%",
      maxHeight: fit === "screen" ? "100vh" : undefined,
      objectFit: fit === "screen" ? ("contain" as const) : undefined,
      display: "block",
      clipPath: cropPx ? `inset(0 0 ${cropPx} 0)` : undefined,
    } as React.CSSProperties;
  }, [crop, fit, mode]);

  const onTap = (clientX: number) => {
    const rect = rootRef.current?.getBoundingClientRect();
    const x = rect ? clientX - rect.left : clientX;
    const w = rect?.width || window.innerWidth;
    if (!tapZones) {
      setHud((h) => !h);
      return;
    }
    if (mode === "vertical" || mode === "webtoon") {
      setHud((h) => !h);
      return;
    }
    if (x < w * 0.3) go(isRTL ? 1 : -1);
    else if (x > w * 0.7) go(isRTL ? -1 : 1);
    else setHud((h) => !h);
  };

  const imgProps = {
    draggable: false,
    className: mode === "webtoon" || mode === "vertical" ? "block w-full select-none" : "absolute inset-0 h-full w-full object-contain select-none",
    style: pageStyle,
  };

  return (
    <div
      ref={rootRef}
      className={`fixed inset-0 z-[300] flex flex-col bg-black ${eInk ? "eink" : ""}`}
      style={{ touchAction: mode === "paged" ? "none" : "auto" }}
      onClick={(e) => {
        if ((e.target as HTMLElement).tagName === "IMG" || (e.target as HTMLElement).tagName === "DIV") onTap(e.clientX);
      }}
    >
      {/* pages */}
      {mode === "paged" ? (
        <div className="relative flex-1 overflow-hidden" style={{ perspective: "1200px" }}>
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img key={pages[index]} src={pages[index]} alt={`Page ${index + 1}`} {...imgProps} style={{ ...pageStyle, transform: `scale(${zoom})` }} />
          <div className="pointer-events-none absolute left-1/2 top-2 z-10 -translate-x-1/2 rounded-full bg-black/55 px-2.5 py-0.5 text-[11px] font-medium tabular-nums text-white/85">
            {index + 1} / {total}
          </div>
        </div>
      ) : (
        <div className="flex-1 overflow-y-auto" style={{ rowGap: gap, display: "block" }}>
          {pages.map((src, i) => (
            <div key={i} data-cr-page className="relative w-full" style={{ marginBottom: gap }}>
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img src={src} alt={`Page ${i + 1}`} loading="lazy" {...imgProps} />
              {i === 0 && <span className="absolute left-2 top-2 rounded bg-black/70 px-2 py-1 text-[11px] font-medium text-white">{title}</span>}
            </div>
          ))}
          <div className="flex items-center justify-between px-4 py-8">
            <button onClick={() => onClose(total - 1)} className="rounded-full bg-surface px-4 py-2 text-sm font-medium text-txt">
              Close
            </button>
            <span className="text-xs text-txt2">
              {index + 1} / {total}
            </span>
          </div>
        </div>
      )}

      {/* HUD */}
      <div className={`absolute inset-0 z-20 transition-opacity duration-200 ${hud ? "opacity-100" : "pointer-events-none opacity-0"}`}>
        <div className="absolute inset-x-0 top-0 flex items-center gap-3 bg-gradient-to-b from-black/85 to-transparent px-4 pb-10 pt-[calc(env(safe-area-inset-top)+10px)]">
          <button onClick={() => onClose(index)} className="rounded-full bg-black/50 p-2 text-white/90 hover:bg-black/70" aria-label="Close reader">
            <X size={20} />
          </button>
          <p className="min-w-0 flex-1 truncate text-sm font-medium text-white/90">{title}</p>
          <button onClick={() => setZoom((z) => Math.min(3, z + 0.25))} className="rounded-full border border-white/40 px-2 py-1 text-[11px] font-bold text-white/90">
            +
          </button>
          <button onClick={() => setZoom((z) => Math.max(1, z - 0.25))} className="rounded-full border border-white/40 px-2 py-1 text-[11px] font-bold text-white/90">
            −
          </button>
        </div>

        {mode === "paged" && (
          <div className="absolute inset-x-0 bottom-0 bg-gradient-to-t from-black/85 to-transparent px-5 pb-[calc(env(safe-area-inset-bottom)+14px)] pt-10">
            <input type="range" min={1} max={total} value={index + 1} onChange={(e) => { const n = Number(e.target.value) - 1; setIndex(n); onProgress(n); }} className="w-full accent-white" aria-label="Page scrubber" />
            <div className="mt-1 flex justify-between text-[11px] tabular-nums text-white/70">
              <span>1</span>
              <span>
                {index + 1} / {total}
              </span>
              <span>{total}</span>
            </div>
          </div>
        )}
      </div>

      {/* paged arrows (desktop) */}
      {mode === "paged" && (
        <>
          <button onClick={() => go(isRTL ? 1 : -1)} className="absolute left-2 top-1/2 z-20 hidden -translate-y-1/2 rounded-full bg-black/40 p-2 text-white/80 hover:bg-black/60 md:block" aria-label="Previous page">
            <ChevronLeft size={22} />
          </button>
          <button onClick={() => go(isRTL ? -1 : 1)} className="absolute right-2 top-1/2 z-20 hidden -translate-y-1/2 rounded-full bg-black/40 p-2 text-white/80 hover:bg-black/60 md:block" aria-label="Next page">
            <ChevronRight size={22} />
          </button>
        </>
      )}

      <style jsx>{`
        .eink {
          filter: grayscale(1) contrast(1.08);
        }
        .eink * {
          transition: none !important;
          animation: none !important;
        }
      `}</style>
    </div>
  );
}
