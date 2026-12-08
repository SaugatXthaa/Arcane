"use client";

/**
 * CurlReader — the ARCANE 3D page-flip reader (default).
 *
 * Touch-driven book curl with real fold geometry (moon-reader/iBooks parity):
 *   · the flipping leaf follows the thumb — fold line, front face, mirrored
 *     back face and a moving fold shadow are all live during the drag
 *   · release physics: velocity + fold distance decide snap vs cancel
 *   · idle corner-curl hint invites the first flip
 *   · RTL (Japanese) and LTR, one/two-page spread, tap zones, volume-key
 *     paging, auto-turn, HUD scrubber, resume, neighbor preloading
 *   · e-ink mode disables gradients + animation
 */

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { X } from "lucide-react";

export interface CurlReaderProps {
  pages: string[];
  startIndex: number;
  isRTL: boolean;
  title: string;
  eInk?: boolean;
  tapZones?: boolean;
  /** hands-free page turn interval in seconds; 0/undefined = off */
  autoTurnSec?: number;
  onClose: (lastPageIndex: number) => void;
}

type Phase = "idle" | "drag" | "anim";

const DUR = 320;

export default function CurlReader({ pages, startIndex, isRTL: rtlInitial, title, eInk, tapZones = true, autoTurnSec = 0, onClose }: CurlReaderProps) {
  const [index, setIndex] = useState(() => Math.max(0, Math.min(startIndex, pages.length - 1)));
  const [isRTL, setIsRTL] = useState(rtlInitial);
  const [spread, setSpread] = useState(false);
  const [hud, setHud] = useState(true);

  // flip machinery
  const [phase, setPhase] = useState<Phase>("idle");
  const [fold, setFold] = useState(0); // 0..1 fold progress (page following the thumb)
  const [leafSrc, setLeafSrc] = useState<string | null>(null);
  const [underSrc, setUnderSrc] = useState<string | null>(null);
  const [cornerHint, setCornerHint] = useState(true);
  const dirRef = useRef<1 | -1>(1);
  const foldRef = useRef(0);

  const rootRef = useRef<HTMLDivElement>(null);
  const dragRef = useRef<{ x0: number; y0: number; t0: number; active: boolean; horizontal: boolean; fwd: boolean } | null>(null);
  const animRef = useRef<ReturnType<typeof requestAnimationFrame> | null>(null);
  const hintTimer = useRef<ReturnType<typeof setTimeout> | null>(null);

  const total = pages.length;
  const step = spread ? 2 : 1;

  /* ------------------------------ spread mode ------------------------------ */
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

  /* ------------------------------ preloading ------------------------------- */
  useEffect(() => {
    for (const i of [index + 1, index + 2, index - 1, index + step]) {
      if (i >= 0 && i < total) {
        const img = new Image();
        img.src = pages[i];
      }
    }
  }, [index, pages, total, step]);

  const cornerOff = useCallback(() => {
    setCornerHint(false);
    if (hintTimer.current) clearTimeout(hintTimer.current);
    hintTimer.current = setTimeout(() => setCornerHint(true), 8000);
  }, []);

  /* --------------------------- flip machinery ------------------------------ */

  const animateTo = useCallback((target: number, done: () => void) => {
    if (eInk) {
      foldRef.current = target;
      setFold(target);
      done();
      return;
    }
    setPhase("anim");
    const start = foldRef.current;
    const delta = target - start;
    const t0 = performance.now();
    const tick = (t: number) => {
      const p = Math.min(1, (t - t0) / DUR);
      // ease-out-back gives the paper a landing settle
      const eased = p < 1 ? 1 - Math.pow(1 - p, 3) : 1;
      const f = start + delta * eased;
      setFold(f);
      foldRef.current = f;
      if (p < 1) {
        animRef.current = requestAnimationFrame(tick);
      } else {
        animRef.current = null;
        done();
      }
    };
    animRef.current = requestAnimationFrame(tick);
  }, [eInk]);

  const resetFlip = useCallback(() => {
    setPhase("idle");
    setLeafSrc(null);
    setUnderSrc(null);
    setFold(0);
    foldRef.current = 0;
    cornerOff();
  }, [cornerOff]);

  /** Begin a flip: leaf = the moving page, under = the revealed page. */
  const beginFlip = useCallback(
    (fwd: boolean): boolean => {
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
      setFold(0);
      foldRef.current = 0;
      setPhase("drag");
      cornerOff();
      return true;
    },
    [index, pages, spread, total, cornerOff]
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

  /* ------------------------------- gestures --------------------------------
   *
   * GESTURE ROOT FIX (the "page turning does not work at all" bug): the
   * pointer handlers used to live on the reader SURFACE, but the HUD overlay
   * (`absolute inset-0 z-20`, hud=true on mount) is a SIBLING rendered above
   * it — every touch landed on the overlay and never reached the surface, so
   * tap zones, drags and curls were all dead while the HUD was visible (which
   * is always, at open). The handlers now sit on the ROOT so they receive
   * every pointer regardless of stacking; HUD controls opt out through
   * data-hud-ctl, and the overlay itself no longer intercepts taps. */

  const onPointerDown = (e: React.PointerEvent) => {
    if (animRef.current) return;
    if (e.pointerType === "mouse" && e.button !== 0) return;
    if ((e.target as HTMLElement)?.closest?.("[data-hud-ctl]")) return;
    dragRef.current = { x0: e.clientX, y0: e.clientY, t0: performance.now(), active: false, horizontal: false, fwd: false };
  };

  const onPointerMove = (e: React.PointerEvent) => {
    const d = dragRef.current;
    if (!d || animRef.current) return;
    const dx = e.clientX - d.x0;
    const dy = e.clientY - d.y0;
    if (!d.horizontal) {
      if (Math.abs(dx) < 12) return;
      if (Math.abs(dx) < Math.abs(dy) * 1.1) return; // vertical intent — ignore
      const fwd = isRTL ? dx > 0 : dx < 0;
      if (!beginFlip(fwd)) return;
      d.horizontal = true;
      d.active = true;
      d.fwd = fwd;
    }
    if (!d.active) return;
    const w = rootRef.current?.clientWidth || window.innerWidth;
    // fold progress — the paper tracks the thumb 1:1 across 70% of the width
    const p = Math.min(1, Math.max(0, Math.abs(dx) / (w * 0.7)));
    setFold(p);
    foldRef.current = p;
  };

  const finishDrag = (e: React.PointerEvent) => {
    const d = dragRef.current;
    dragRef.current = null;
    if (!d) return;
    if (!d.active) {
      handleTap(e.clientX, e.target);
      return;
    }
    const dx = e.clientX - d.x0;
    // eslint-disable-next-line react-hooks/purity -- release physics runs in an event handler, not render
    const dt = performance.now() - d.t0;
    const w = rootRef.current?.clientWidth || window.innerWidth;
    const fast = Math.abs(dx) > w * 0.16 && dt < 280;
    const far = foldRef.current > 0.45;
    if (far || fast) {
      animateTo(1, commitFlip);
    } else {
      cancelFlip();
    }
  };

  const handleTap = (clientX: number, target?: EventTarget | null) => {
    if (target && (target as HTMLElement)?.closest?.("[data-hud-ctl]")) return;
    const rect = rootRef.current?.getBoundingClientRect();
    const x = rect ? clientX - rect.left : clientX;
    const w = rect?.width || window.innerWidth;
    if (!tapZones) {
      setHud((h) => !h);
      return;
    }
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
      requestAnimationFrame(() => {
        requestAnimationFrame(() => {
          animateTo(1, commitFlip);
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

  // volume keys + arrow keys (Android/iOS WebView keydown reaches this window)
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose(index);
      if (e.key === "ArrowLeft") startCurl(isRTL);
      if (e.key === "ArrowRight") startCurl(!isRTL);
      if (e.key === "VolumeUp") {
        e.preventDefault();
        startCurl(!isRTL);
      }
      if (e.key === "VolumeDown") {
        e.preventDefault();
        startCurl(isRTL);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [index, isRTL, onClose, startCurl]);

  // auto turn (settings-driven; the interval was previously read from a
  // window flag nothing ever set — the setting silently did nothing)
  useEffect(() => {
    if (!autoTurnSec || autoTurnSec <= 0) return;
    const t = setInterval(() => startCurl(true), autoTurnSec * 1000);
    return () => clearInterval(t);
  }, [autoTurnSec, startCurl]);

  useEffect(
    () => () => {
      if (animRef.current) cancelAnimationFrame(animRef.current);
      if (hintTimer.current) clearTimeout(hintTimer.current);
    },
    []
  );

  /* ----------------------------- spread pairing ---------------------------- */
  const pair = useMemo(() => {
    if (!spread) return null;
    const left = index % 2 === 0 ? index : index - 1;
    const natural = [pages[left], pages[left + 1] || null];
    return isRTL ? [...natural].reverse() : natural;
  }, [spread, index, pages, isRTL]);

  const spine = isRTL ? "right" : "left"; // the bound edge

  /* ---------------------------- curl geometry ------------------------------ */
  // foldF: 0 = flat (page covering the book), 1 = fully flipped (past the spine)
  const foldF = fold;
  // angle the leaf sweeps around the spine (0..180)
  const angle = foldF * 180;
  // directional sign: right spine sweeps negative (clockwise), left spine positive
  const sign = spine === "right" ? -1 : 1;
  // fold shadow strength peaks mid-flip
  const shadow = eInk ? 0 : Math.sin(foldF * Math.PI) * 0.5;
  const leafVisible = phase !== "idle" && leafSrc && !spread;
  const dragging = phase === "drag";

  return (
    <div
      className={`fixed inset-0 z-[300] flex flex-col bg-black ${eInk ? "eink" : ""}`}
      style={{ touchAction: "none" }}
      onPointerDown={onPointerDown}
      onPointerMove={onPointerMove}
      onPointerUp={finishDrag}
      onPointerCancel={finishDrag}
    >
      {/* reader surface (visuals only — gestures live on the root) */}
      <div
        ref={rootRef}
        className="relative flex-1 overflow-hidden bg-black"
        style={{ perspective: "1700px", perspectiveOrigin: "center center" }}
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
          /* eslint-disable-next-line @next/next/no-img-element */
          <img src={underSrc || pages[index]} alt="" draggable={false} className="absolute inset-0 h-full w-full object-contain" />
        )}

        {/* spine shading while flipping */}
        {leafVisible && shadow > 0.02 && (
          <div
            className="pointer-events-none absolute inset-y-0 w-[16%]"
            style={{
              [spine]: 0,
              background: `linear-gradient(to ${spine === "right" ? "left" : "right"}, rgba(0,0,0,${shadow}) 0%, rgba(0,0,0,0) 100%)`,
            }}
          />
        )}

        {/* the curling leaf — front face + mirrored back face around the spine */}
        {leafVisible && (
          <div
            className="absolute inset-0"
            style={{
              transformStyle: "preserve-3d",
              transform: `rotateY(${sign * angle}deg)`,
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
                  background: `linear-gradient(to ${spine === "right" ? "left" : "right"}, rgba(0,0,0,0.32) 0%, rgba(0,0,0,0) 55%)`,
                  opacity: Math.min(0.9, angle / 140),
                }}
              />
            </div>
            {/* back face (paper bleed-through, mirrored) */}
            <div className={`absolute inset-0 overflow-hidden ${eInk ? "bg-[#f2f2f0]" : "bg-[#efe9dd]"}`} style={{ backfaceVisibility: "hidden", transform: `rotateY(180deg)` }}>
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img src={leafSrc} alt="" draggable={false} className="absolute inset-0 h-full w-full object-contain opacity-25" style={{ transform: "scaleX(-1)" }} />
            </div>
          </div>
        )}

        {/* idle corner-curl hint — invites the first flip */}
        {phase === "idle" && cornerHint && !eInk && !spread && (
          <div
            className="pointer-events-none absolute bottom-0 w-[18%] opacity-60"
            style={{
              [spine === "right" ? "left" : "right"]: 0,
              height: "18%",
              background: `radial-gradient(120% 120% at ${spine === "right" ? "0%" : "100%"} 100%, rgba(255,255,255,0.14) 0%, rgba(255,255,255,0) 62%)`,
              animation: "arcane-corner-hint 3.2s ease-in-out infinite",
            }}
          />
        )}

        {/* page counter (always visible, tiny) */}
        <span className="pointer-events-none absolute left-1/2 top-2 z-10 -translate-x-1/2 rounded-full bg-black/55 px-2.5 py-0.5 text-[11px] font-medium tabular-nums text-white/85">
          {index + 1} / {total}
        </span>

        {dragging && (
          <span className="pointer-events-none absolute left-1/2 top-9 z-10 -translate-x-1/2 rounded-full bg-black/40 px-2 py-0.5 text-[10px] text-white/70">
            {foldF > 0.45 ? "release to flip" : "drag past mid-page to turn"}
          </span>
        )}
      </div>

      {/* HUD — pointer-events-none so page taps pass through; only the real
          controls opt back in (data-hud-ctl keeps them out of the gestures) */}
      <div className={`pointer-events-none absolute inset-0 z-20 transition-opacity duration-200 ${hud ? "opacity-100" : "opacity-0"}`}>
        <div className="absolute inset-x-0 top-0 flex items-center gap-3 bg-gradient-to-b from-black/85 to-transparent px-4 pb-10 pt-[calc(env(safe-area-inset-top)+10px)]">
          <button data-hud-ctl onClick={() => onClose(index)} className="pointer-events-auto rounded-full bg-black/50 p-2 text-white/90 hover:bg-black/70" aria-label="Close reader">
            <X size={20} />
          </button>
          <p className="min-w-0 flex-1 truncate text-sm font-medium text-white/90">{title}</p>
          <button data-hud-ctl onClick={() => setIsRTL((v) => !v)} className="pointer-events-auto rounded-full border border-white/40 px-2.5 py-1 text-[11px] font-bold text-white/90" aria-label="Toggle reading direction">
            {isRTL ? "RTL" : "LTR"}
          </button>
        </div>

        <div className="absolute inset-x-0 bottom-0 bg-gradient-to-t from-black/85 to-transparent px-5 pb-[calc(env(safe-area-inset-bottom)+14px)] pt-10">
          <input data-hud-ctl type="range" min={1} max={total} value={index + 1} onChange={(e) => scrub(Number(e.target.value) - 1)} className="pointer-events-auto w-full accent-white" aria-label="Page scrubber" />
          <div className="mt-1 flex justify-between text-[11px] tabular-nums text-white/70">
            <span>1</span>
            <span>
              {index + 1} / {total}
            </span>
            <span>{total}</span>
          </div>
        </div>
      </div>

      <style jsx>{`
        @keyframes arcane-corner-hint {
          0%,
          100% {
            opacity: 0.35;
          }
          50% {
            opacity: 0.75;
          }
        }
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
