"use client";

/**
 * WebCurlReader — the touch page-flip manga reader for shells WITHOUT the
 * native MangaReader plugin (the iOS WKWebView shell has no Capacitor bridge,
 * so the native page-curl reader can never launch there — page flip simply
 * never happened on iOS).
 *
 * Tachimanga-parity behaviour, implemented purely in the web layer:
 *   · real page-curl: the current page rotates around the spine (3D CSS),
 *     finger-draggable — the page follows the thumb and snaps on release
 *   · RTL (Japanese) default: forward = the page swings from the left edge
 *     across to the right; LTR mirrors it
 *   · tap zones: left/right 30% curl pages, center 40% toggles the HUD
 *   · HUD: ✕ close, title, live page counter, bottom scrubber
 *   · landscape / tablets: two-page spread with center spine
 *   · neighbor-page preloading, resume, chapter-end pause
 */

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { X } from "lucide-react";

interface WebCurlReaderProps {
  pages: string[];
  startIndex: number;
  isRTL: boolean;
  title: string;
  onClose: (lastPageIndex: number) => void;
}

type FlipPhase = "idle" | "drag" | "anim";

export default function WebCurlReader({ pages, startIndex, isRTL: rtlInitial, title, onClose }: WebCurlReaderProps) {
  const [index, setIndex] = useState(() => Math.max(0, Math.min(startIndex, pages.length - 1)));
  const [isRTL, setIsRTL] = useState(rtlInitial);
  const [spread, setSpread] = useState(false);
  const [hud, setHud] = useState(true);

  // flip machinery
  const [phase, setPhase] = useState<FlipPhase>("idle");
  const [angle, setAngle] = useState(0);
  const [leafSrc, setLeafSrc] = useState<string | null>(null);
  const [underSrc, setUnderSrc] = useState<string | null>(null);
  const dirRef = useRef<1 | -1>(1);
  const angleRef = useRef(0);

  const rootRef = useRef<HTMLDivElement>(null);
  const dragRef = useRef<{ x0: number; y0: number; t0: number; active: boolean; horizontal: boolean; fwd: boolean } | null>(null);
  const animRef = useRef<ReturnType<typeof requestAnimationFrame> | null>(null);

  const total = pages.length;
  const step = spread ? 2 : 1;

  // spread mode: wide screens show two pages at once
  useEffect(() => {
    const measure = () => setSpread(window.innerWidth > window.innerHeight && window.innerWidth >= 720);
    measure();
    window.addEventListener("resize", measure);
    window.addEventListener("orientationchange", measure);
    return () => {
      window.removeEventListener("resize", measure);
      window.removeEventListener("orientationchange", measure);
    };
  }, []);

  // preload neighbors
  useEffect(() => {
    for (const i of [index + 1, index + 2, index - 1, index + step]) {
      if (i >= 0 && i < total) {
        const img = new Image();
        img.src = pages[i];
      }
    }
  }, [index, pages, total, step]);

  const animateTo = useCallback((target: number, done: () => void) => {
    setPhase("anim");
    const start = angleRef.current;
    const delta = target - start;
    const t0 = performance.now();
    const DUR = 260;
    const tick = (t: number) => {
      const p = Math.min(1, (t - t0) / DUR);
      const eased = 1 - Math.pow(1 - p, 3);
      const a = start + delta * eased;
      setAngle(a);
      angleRef.current = a;
      if (p < 1) {
        animRef.current = requestAnimationFrame(tick);
      } else {
        animRef.current = null;
        done();
      }
    };
    animRef.current = requestAnimationFrame(tick);
  }, []);

  const resetFlip = useCallback(() => {
    setPhase("idle");
    setLeafSrc(null);
    setUnderSrc(null);
    setAngle(0);
    angleRef.current = 0;
  }, []);

  /** Begin a flip: leaf = the moving page, under = the revealed page. */
  const beginFlip = useCallback(
    (fwd: boolean) => {
      const s = spread ? 2 : 1;
      if (fwd) {
        const target = index + s;
        if (target > total - 1) return false;
        setLeafSrc(pages[index]);
        setUnderSrc(pages[target]);
      } else {
        const target = index - s;
        if (target < 0) return false;
        setLeafSrc(pages[target]);
        setUnderSrc(pages[index]);
      }
      dirRef.current = fwd ? 1 : -1;
      setAngle(0);
      angleRef.current = 0;
      setPhase("drag");
      return true;
    },
    [index, pages, spread, total]
  );

  const commitFlip = useCallback(() => {
    const s = spread ? 2 : 1;
    const next = Math.max(0, Math.min(index + dirRef.current * s, total - 1));
    resetFlip();
    setIndex(next);
  }, [index, resetFlip, spread, total]);

  const cancelFlip = useCallback(() => {
    animateTo(0, resetFlip);
  }, [animateTo, resetFlip]);

  // ---------- gestures ----------
  const onPointerDown = (e: React.PointerEvent) => {
    if (animRef.current) return;
    if (e.pointerType === "mouse" && e.button !== 0) return;
    dragRef.current = { x0: e.clientX, y0: e.clientY, t0: performance.now(), active: false, horizontal: false, fwd: false };
  };

  const onPointerMove = (e: React.PointerEvent) => {
    const d = dragRef.current;
    if (!d || animRef.current) return;
    const dx = e.clientX - d.x0;
    const dy = e.clientY - d.y0;
    if (!d.horizontal) {
      if (Math.abs(dx) < 14) return;
      if (Math.abs(dx) < Math.abs(dy) * 1.1) return; // vertical intent — ignore
      // RTL: drag rightward (dx>0) = next; LTR: drag leftward = next
      const fwd = isRTL ? dx > 0 : dx < 0;
      if (!beginFlip(fwd)) return;
      d.horizontal = true;
      d.active = true;
      d.fwd = fwd;
    }
    if (!d.active) return;
    const w = rootRef.current?.clientWidth || window.innerWidth;
    // drag progress → curl angle (page follows the thumb)
    const p = Math.min(1, Math.abs(dx) / (w * 0.62));
    const a = p * 170;
    setAngle(a);
    angleRef.current = a;
  };

  const finishDrag = (e: React.PointerEvent) => {
    const d = dragRef.current;
    dragRef.current = null;
    if (!d) return;
    if (!d.active) {
      handleTap(e.clientX);
      return;
    }
    const dx = e.clientX - d.x0;
    // eslint-disable-next-line react-hooks/purity -- release physics runs in an event handler, not render
    const dt = performance.now() - d.t0;
    const w = rootRef.current?.clientWidth || window.innerWidth;
    const fast = Math.abs(dx) > w * 0.18 && dt < 260;
    const far = angleRef.current > 72;
    if (far || fast) {
      animateTo(180, commitFlip);
    } else {
      cancelFlip();
    }
  };

  const handleTap = (clientX: number) => {
    const rect = rootRef.current?.getBoundingClientRect();
    const x = rect ? clientX - rect.left : clientX;
    const w = rect?.width || window.innerWidth;
    if (x < w * 0.3) {
      startCurl(isRTL); // left 30%: RTL → next, LTR → prev
    } else if (x > w * 0.7) {
      startCurl(!isRTL); // right 30%: RTL → prev, LTR → next
    } else {
      setHud((h) => !h);
    }
  };

  /** One animated curl from a tap / arrow key. */
  const startCurl = useCallback(
    (fwd: boolean) => {
      if (animRef.current || phase !== "idle") return;
      if (!beginFlip(fwd)) return;
      // let the leaf mount before animating
      requestAnimationFrame(() => {
        requestAnimationFrame(() => {
          animateTo(180, commitFlip);
        });
      });
    },
    [animateTo, beginFlip, commitFlip, phase]
  );

  const scrub = (n: number) => {
    if (animRef.current) return;
    const target = Math.max(0, Math.min(n, total - 1));
    resetFlip();
    setIndex(target);
  };

  // Esc / arrow keys
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose(index);
      if (e.key === "ArrowLeft") startCurl(isRTL);
      if (e.key === "ArrowRight") startCurl(!isRTL);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [index, isRTL, onClose, startCurl]);

  useEffect(
    () => () => {
      if (animRef.current) cancelAnimationFrame(animRef.current);
    },
    []
  );

  // ---------- spread pairing ----------
  const pair = useMemo(() => {
    if (!spread) return null;
    const left = index % 2 === 0 ? index : index - 1;
    const natural = [pages[left], pages[left + 1] || null];
    return isRTL ? [...natural].reverse() : natural;
  }, [spread, index, pages, isRTL]);

  const spine = isRTL ? "right" : "left"; // the bound edge

  return (
    <div className="fixed inset-0 z-[300] flex flex-col bg-black" style={{ touchAction: "none" }}>
      {/* reader surface */}
      <div
        ref={rootRef}
        className="relative flex-1 overflow-hidden bg-black"
        style={{ perspective: "1700px", perspectiveOrigin: "center center" }}
        onPointerDown={onPointerDown}
        onPointerMove={onPointerMove}
        onPointerUp={finishDrag}
        onPointerCancel={finishDrag}
      >
        {/* under layer — the revealed page */}
        {spread && pair ? (
          <div className="absolute inset-0 flex">
            {pair.map((src, i) => (
              <div key={i} className="relative flex-1">
                {src && (
                  /* eslint-disable-next-line @next/next/no-img-element */
                  <img src={src} alt="" draggable={false} className="absolute inset-0 h-full w-full object-contain" />
                )}
                {i === (isRTL ? 1 : 0) && pair.length === 2 && <div className="pointer-events-none absolute inset-y-0 left-1/2 w-[2px] bg-black/60" />}
              </div>
            ))}
          </div>
        ) : (
          <img src={underSrc || pages[index]} alt="" draggable={false} className="absolute inset-0 h-full w-full object-contain" />
        )}

        {/* spine shadow while flipping */}
        {phase !== "idle" && (
          <div
            className="pointer-events-none absolute inset-y-0 w-[14%]"
            style={{
              [spine]: 0,
              background: `linear-gradient(to ${spine === "right" ? "left" : "right"}, rgba(0,0,0,0.35), rgba(0,0,0,0))`,
            }}
          />
        )}

        {/* the curling leaf */}
        {phase !== "idle" && leafSrc && !spread && (
          <div
            className="absolute inset-0"
            style={{
              transformStyle: "preserve-3d",
              transform: `rotateY(${(spine === "right" ? -1 : 1) * angle}deg)`,
              transformOrigin: `${spine} center`,
              willChange: "transform",
            }}
          >
            {/* front face */}
            <div className="absolute inset-0 overflow-hidden" style={{ backfaceVisibility: "hidden" }}>
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img src={leafSrc} alt="" draggable={false} className="absolute inset-0 h-full w-full object-contain" />
              <div
                className="pointer-events-none absolute inset-0"
                style={{
                  background: `linear-gradient(to ${spine === "right" ? "left" : "right"}, rgba(0,0,0,0.28) 0%, rgba(0,0,0,0) 55%)`,
                  opacity: Math.min(0.85, angle / 150),
                }}
              />
            </div>
            {/* back face (paper bleed-through) */}
            <div className="absolute inset-0 overflow-hidden bg-[#efe9dd]" style={{ backfaceVisibility: "hidden", transform: "rotateY(180deg)" }}>
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img src={leafSrc} alt="" draggable={false} className="absolute inset-0 h-full w-full object-contain opacity-30" style={{ transform: "scaleX(-1)" }} />
            </div>
          </div>
        )}

        {/* page counter (always visible, tiny) */}
        <span className="pointer-events-none absolute left-1/2 top-2 z-10 -translate-x-1/2 rounded-full bg-black/55 px-2.5 py-0.5 text-[11px] font-medium tabular-nums text-white/85">
          {index + 1} / {total}
        </span>
      </div>

      {/* HUD */}
      <div className={`absolute inset-0 z-20 transition-opacity duration-200 ${hud ? "opacity-100" : "pointer-events-none opacity-0"}`}>
        <div className="absolute inset-x-0 top-0 flex items-center gap-3 bg-gradient-to-b from-black/85 to-transparent px-4 pb-10 pt-[calc(env(safe-area-inset-top)+10px)]">
          <button onClick={() => onClose(index)} className="rounded-full bg-black/50 p-2 text-white/90 hover:bg-black/70" aria-label="Close reader">
            <X size={20} />
          </button>
          <p className="min-w-0 flex-1 truncate text-sm font-medium text-white/90">{title}</p>
          <button
            onClick={() => setIsRTL((v) => !v)}
            className="rounded-full border border-white/40 px-2.5 py-1 text-[11px] font-bold text-white/90"
          >
            {isRTL ? "RTL" : "LTR"}
          </button>
        </div>

        <div className="absolute inset-x-0 bottom-0 bg-gradient-to-t from-black/85 to-transparent px-5 pb-[calc(env(safe-area-inset-bottom)+14px)] pt-10">
          <input
            type="range"
            min={1}
            max={total}
            value={index + 1}
            onChange={(e) => scrub(Number(e.target.value) - 1)}
            className="w-full accent-white"
            aria-label="Page scrubber"
          />
          <div className="mt-1 flex justify-between text-[11px] tabular-nums text-white/70">
            <span>1</span>
            <span>
              {index + 1} / {total}
            </span>
            <span>{total}</span>
          </div>
        </div>
      </div>
    </div>
  );
}
