"use client";

/**
 * ARCANE PiP window — same-to-same behavior as the YouTube app / YTKACE:
 *
 * FLOATING state (landscape 16:9, never portrait):
 *   · free drag anywhere on the card, release → springs to the nearest corner
 *     (position persisted), never behind the top/bottom bars
 *   · pinch to zoom in/out (16:9 kept, clamped 150..92% of screen width)
 *   · double-tap cycles small / medium / large
 *   · strong fling in ANY direction toward an edge → dismisses the window
 *     (fling-to-dismiss like YouTube's PiP)
 *   · swipe DOWN (dominant vertical fling) → converts to the portrait DOCKED
 *     card exactly like YouTube's minimized player
 *   · tap on the video area → expands to the full watch page (tap-to-expand)
 *   · play/pause top-left, close top-right, 3px seekable progress bar at the
 *     bottom (drag to scrub)
 *
 * DOCKED state (portrait card, YouTube minimized-player parity):
 *   · portrait card docked at the top of the screen: video on top, title +
 *     controls below
 *   · swipe UP → expands to the full watch page (fullscreen)
 *   · swipe DOWN → dismisses
 *   · tap → expands too
 *
 * WebView-proof: every interactive element handles taps through tapProps
 * (touchend-first, click fallback) and the gesture layer is a real div ABOVE
 * the video element — Android WebViews promote <video> to a hardware surface
 * that can swallow raw touches, which is exactly why drag/pinch/snap looked
 * dead in the app while the website worked.
 */

import { useCallback, useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { Pause, Play, X, Maximize2 } from "lucide-react";
import { playbackBridge, useUI } from "@/lib/stores";
import { upsertHistory } from "@/lib/db";
import { formatSeconds } from "@/lib/format";
import { tapProps } from "@/components/player/tap";

const MIN_W = 150;
const PIP_KEY = "arcane:pip:v2";
const TAP_SLOP = 8;
const FLING_V = 750; // px/s — fling-to-dismiss threshold
const DOCK_V = 900; // px/s — swipe-down-to-dock threshold
const DOCK_DIST = 70; // px — minimum downward travel to dock

interface PipGeom {
  corner: 0 | 1 | 2 | 3; // 0=TL 1=TR 2=BL 3=BR
  size: number; // card width in px
}

function loadGeom(): PipGeom {
  try {
    const raw = localStorage.getItem(PIP_KEY);
    if (raw) {
      const g = JSON.parse(raw) as PipGeom;
      return { corner: Math.min(3, Math.max(0, g.corner | 0)) as PipGeom["corner"], size: g.size || 220 };
    }
  } catch {
    /* defaults */
  }
  return { corner: 3, size: 220 };
}

export default function MiniPlayer() {
  const mini = useUI((s) => s.mini);
  const closeMini = useUI((s) => s.closeMini);
  const updateMini = useUI((s) => s.updateMini);
  const router = useRouter();
  const containerRef = useRef<HTMLDivElement>(null);
  const [playing, setPlaying] = useState(false);
  const [docked, setDocked] = useState(false);
  const [pos, setPos] = useState<{ x: number; y: number } | null>(null); // center-based
  const [size, setSize] = useState(220);
  const [aspect, setAspect] = useState(16 / 9); // NEVER portrait — clamped >= 1
  const [seek, setSeek] = useState(0);
  const [scrubbing, setScrubbing] = useState(false);
  const saveTimer = useRef<ReturnType<typeof setInterval> | null>(null);
  const geom = useRef<PipGeom>(loadGeom());
  const snapAnim = useRef(true);
  const pointers = useRef<Map<number, { x: number; y: number }>>(new Map());
  const drag = useRef<{ startX: number; startY: number; cx: number; cy: number; t: number; vx: number; vy: number; moved: boolean; lastX: number; lastY: number } | null>(null);
  const pinch = useRef<{ startSize: number; dist: number } | null>(null);

  /* ---------- attach the shared video ----------
   * The card renders null until `pos` is placed, so the container div comes
   * into existence one render LATER than `mini` flips true. An effect keyed
   * on [mini] alone early-returns on the null ref and never re-runs → the
   * video stayed inside the detached watch-page DOM and the PiP showed a
   * black, dead box (and the audio kept going with no picture). The callback
   * ref below attaches the video THE MOMENT the container exists, and the
   * [mini] effect handles state-only re-opens. */
  const tryAttach = useCallback(() => {
    const el = containerRef.current;
    if (!el || !useUI.getState().mini) return;
    const v = playbackBridge.getVideo();
    if (v.parentElement !== el) {
      el.appendChild(v); // moving the node preserves playback
    }
    playbackBridge.activeOwner = "mini";
    setPlaying(!v.paused);
  }, []);

  const setVideoContainer = useCallback(
    (el: HTMLDivElement | null) => {
      containerRef.current = el;
      if (el) tryAttach();
    },
    [tryAttach]
  );

  useEffect(() => {
    if (!mini) return;
    tryAttach();
    const v = playbackBridge.getVideo();
    setPlaying(!v.paused);
    const onPlay = () => setPlaying(true);
    const onPause = () => setPlaying(false);
    const onTime = () => {
      if (isFinite(v.duration) && v.duration > 0) setSeek(v.currentTime / v.duration);
    };
    const onMeta = () => {
      if (v.videoWidth && v.videoHeight) {
        // YouTube parity: the PiP window is always a LANDSCAPE box — a
        // portrait stream letterboxes inside it (object-contain). The old
        // build defaulted to 9:16 which rendered the whole window portrait.
        const raw = v.videoWidth / v.videoHeight;
        setAspect(Math.max(1.2, Math.min(raw, 2.4)));
      }
    };
    v.addEventListener("play", onPlay);
    v.addEventListener("pause", onPause);
    v.addEventListener("timeupdate", onTime);
    v.addEventListener("loadedmetadata", onMeta);
    onMeta();

    saveTimer.current = setInterval(() => {
      if (v.paused || !v.duration || !isFinite(v.duration)) return;
      upsertHistory({
        key: `${mini.mediaId}:${mini.ep}`,
        mediaId: mini.mediaId,
        idMal: null,
        title: mini.title,
        cover: mini.cover,
        ep: mini.ep,
        position: v.currentTime >= v.duration * 0.95 ? 0 : v.currentTime,
        duration: v.duration,
        watchedAt: Date.now(),
        episodes: null,
      });
    }, 5000);

    return () => {
      v.removeEventListener("play", onPlay);
      v.removeEventListener("pause", onPause);
      v.removeEventListener("timeupdate", onTime);
      v.removeEventListener("loadedmetadata", onMeta);
      if (saveTimer.current) clearInterval(saveTimer.current);
    };
  }, [mini]);

  /* ---------- geometry helpers (ytkace allowedArea + clampedSize) ---------- */
  const cardSize = useCallback(
    (area: { w: number; h: number }, ar: number) => {
      const base = geom.current.size;
      const maxWidth = area.w - 20;
      const maxHeight = area.h * 0.5;
      const limit = Math.min(maxWidth, maxHeight * ar);
      const clamped = Math.max(Math.min(MIN_W, limit), Math.min(base, limit));
      return { w: Math.round(clamped), h: Math.round(clamped / ar) };
    },
    []
  );

  const cornerFrame = useCallback((corner: PipGeom["corner"], sz: { w: number; h: number }, area: { w: number; h: number }, left0: number, top0: number) => {
    const x = corner === 0 || corner === 2 ? left0 : left0 + area.w - sz.w;
    const y = corner === 0 || corner === 1 ? top0 : top0 + area.h - sz.h;
    return { x: x + sz.w / 2, y: y + sz.h / 2 }; // center coords
  }, []);

  const area = useCallback(() => {
    const vw = window.innerWidth;
    const vh = window.innerHeight;
    // below the top bar, above the tab bar, 10px margins like ytkace
    const top = 66;
    const bottom = vh - 74;
    return { w: vw - 20, h: Math.max(120, bottom - top), left: 10, top, vw, vh };
  }, []);

  /* initial placement on open */
  useEffect(() => {
    if (!mini) return;
    setDocked(false);
    const a = area();
    const sz = cardSize({ w: a.w, h: a.h }, aspect);
    setSize(sz.w);
    const f = cornerFrame(geom.current.corner, sz, { w: a.w, h: a.h }, a.left, a.top);
    setPos({ x: f.x, y: f.y });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mini]);

  /* ---------- pan + pinch + tap (pointer events on the GESTURE LAYER) ---------- */
  const captureSafe = (el: HTMLElement, id: number) => {
    try {
      el.setPointerCapture?.(id);
    } catch {
      /* Android WebViews can throw here (implicit capture / synthetic ids) —
         gestures must NEVER die because of it: drag state is already set up,
         and touch pointers are implicitly captured by the browser anyway. */
    }
  };

  const onPointerDown = (e: React.PointerEvent) => {
    if ((e.target as HTMLElement).closest("[data-pip-btn]")) return;
    pointers.current.set(e.pointerId, { x: e.clientX, y: e.clientY });
    captureSafe(e.currentTarget as HTMLElement, e.pointerId);
    if (pointers.current.size === 2) {
      const [p1, p2] = Array.from(pointers.current.values());
      pinch.current = { startSize: geom.current.size, dist: Math.hypot(p1.x - p2.x, p1.y - p2.y) };
      drag.current = null;
      snapAnim.current = false;
    } else if (pointers.current.size === 1) {
      const a = area();
      const sz = cardSize({ w: a.w, h: a.h }, aspect);
      drag.current = {
        startX: e.clientX,
        startY: e.clientY,
        cx: pos?.x ?? a.left + sz.w / 2,
        cy: pos?.y ?? a.top + sz.h / 2,
        t: performance.now(),
        vx: 0,
        vy: 0,
        moved: false,
        lastX: e.clientX,
        lastY: e.clientY,
      };
      snapAnim.current = false;
    }
  };

  const onPointerMove = (e: React.PointerEvent) => {
    if (!pointers.current.has(e.pointerId)) return;
    pointers.current.set(e.pointerId, { x: e.clientX, y: e.clientY });

    if (pointers.current.size === 2 && pinch.current) {
      const [p1, p2] = Array.from(pointers.current.values());
      const dist = Math.hypot(p1.x - p2.x, p1.y - p2.y);
      const scale = dist / (pinch.current.dist || 1);
      const a = area();
      geom.current.size = Math.max(150, Math.min(a.vw * 0.92, pinch.current.startSize * scale));
      const sz = cardSize({ w: a.w, h: a.h }, aspect);
      setSize(sz.w);
      setPos((p) => clampCenter(p ?? { x: a.left + sz.w / 2, y: a.top + sz.h / 2 }, sz, a));
      return;
    }

    const d = drag.current;
    if (!d || pointers.current.size !== 1) return;
    const dx = e.clientX - d.startX;
    const dy = e.clientY - d.startY;
    if (Math.abs(dx) > TAP_SLOP || Math.abs(dy) > TAP_SLOP) d.moved = true;
    const now = performance.now();
    const dt = Math.max(1, now - d.t);
    d.vx = ((e.clientX - d.lastX) / dt) * 1000;
    d.vy = ((e.clientY - d.lastY) / dt) * 1000;
    d.lastX = e.clientX;
    d.lastY = e.clientY;
    d.t = now;
    // follow the finger (floating AND docked — docked settles back on release)
    setPos({ x: d.cx + dx, y: d.cy + dy });
  };

  const onPointerUp = (e: React.PointerEvent) => {
    pointers.current.delete(e.pointerId);
    try {
      (e.currentTarget as HTMLElement).releasePointerCapture?.(e.pointerId);
    } catch {
      /* no-op */
    }
    if (pointers.current.size === 1 && pinch.current) {
      // one finger lifted mid-pinch → restart drag from here
      const p = Array.from(pointers.current.values())[0];
      pinch.current = null;
      const a = area();
      drag.current = { startX: p.x, startY: p.y, cx: pos?.x ?? p.x, cy: pos?.y ?? p.y, t: performance.now(), vx: 0, vy: 0, moved: true, lastX: p.x, lastY: p.y };
      return;
    }
    if (pointers.current.size > 0) return;
    snapAnim.current = true;

    const d = drag.current;
    drag.current = null;
    if (!d) return;
    if (!d.moved) {
      expand(); // tap-to-expand (ytkace: tap on video reopens the player)
      return;
    }
    const a = area();
    const sz = cardSize({ w: a.w, h: a.h }, aspect);

    // GESTURE PRIORITY (YouTube parity): a dominant VERTICAL swipe down
    // always docks the portrait card — it must never lose the race to the
    // fling-to-dismiss (a plain downward swipe is not a dismiss fling).
    const vy = d.vy || 0;
    const vx = d.vx || 0;
    const downTravel = e.clientY - d.startY;
    const upTravel = d.startY - e.clientY;

    if (!docked && vy > DOCK_V * 0.75 && Math.abs(vy) > Math.abs(vx) * 1.3 && downTravel > DOCK_DIST) {
      setDocked(true);
      setPos({ x: a.vw / 2, y: a.top + 30 });
      return;
    }
    // swipe UP from dock → fullscreen (expand)
    if (docked && vy < -DOCK_V * 0.6 && upTravel > DOCK_DIST) {
      expand();
      return;
    }
    // swipe DOWN from dock → dismiss
    if (docked && vy > DOCK_V * 0.6 && downTravel > DOCK_DIST) {
      stop();
      return;
    }

    // fling-to-dismiss: strong, HORIZONTALLY DOMINANT fling toward an edge
    // (YouTube dismisses PiP off the side; vertical swipes dock instead)
    if (!docked) {
      const projX = (pos?.x ?? 0) + vx * 0.18;
      const projY = (pos?.y ?? 0) + vy * 0.18;
      const speed = Math.hypot(vx, vy);
      const outX = projX < a.left - sz.w * 0.25 || projX > a.left + a.w + sz.w * 0.25;
      const outY = projY < a.top - sz.h * 0.25 || projY > a.top + a.h + sz.h * 0.25;
      if (speed > FLING_V && Math.abs(vx) > Math.abs(vy) * 1.1 && outX) {
        stop(); // fling-to-dismiss
        return;
      }
      if (speed > FLING_V * 2.2 && outY) {
        stop(); // violent fling anywhere — dismiss
        return;
      }
      // corner snap: nearest corner, spring animation
      const left = projX < a.left + a.w / 2;
      const top = projY < a.top + a.h / 2;
      const corner: PipGeom["corner"] = ((top ? 0 : 2) + (left ? 0 : 1)) as PipGeom["corner"];
      geom.current.corner = corner;
      persistGeom();
      const f = cornerFrame(corner, sz, { w: a.w, h: a.h }, a.left, a.top);
      setPos({ x: f.x, y: f.y });
    } else {
      // docked re-release: settle back to the dock position
      setPos({ x: a.vw / 2, y: a.top + 30 });
    }
  };

  const clampCenter = (c: { x: number; y: number }, sz: { w: number; h: number }, a: ReturnType<typeof area>) => ({
    x: Math.min(a.left + a.w - sz.w / 2, Math.max(a.left + sz.w / 2, c.x)),
    y: Math.min(a.top + a.h - sz.h / 2, Math.max(a.top + sz.h / 2, c.y)),
  });

  const persistGeom = () => {
    try {
      localStorage.setItem(PIP_KEY, JSON.stringify(geom.current));
    } catch {
      /* private mode */
    }
  };

  const cycleZoom = () => {
    const a = area();
    const cur = geom.current.size;
    const maxW = cardSize({ w: a.w, h: a.h }, aspect).w;
    const nextSize = cur < 190 ? 260 : cur < 300 ? Math.min(420, maxW) : 220;
    geom.current.size = nextSize;
    const sz = cardSize({ w: a.w, h: a.h }, aspect);
    setSize(sz.w);
    setPos((p) => clampCenter(p ?? { x: a.left + sz.w / 2, y: a.top + sz.h / 2 }, sz, a));
    persistGeom();
  };

  /* re-place on viewport resize (rotation) */
  useEffect(() => {
    const onResize = () => {
      if (!mini) return;
      const a = area();
      const sz = cardSize({ w: a.w, h: a.h }, aspect);
      setSize(sz.w);
      if (docked) {
        setPos({ x: a.vw / 2, y: a.top + 30 });
        return;
      }
      const f = cornerFrame(geom.current.corner, sz, { w: a.w, h: a.h }, a.left, a.top);
      setPos({ x: f.x, y: f.y });
    };
    window.addEventListener("resize", onResize);
    return () => window.removeEventListener("resize", onResize);
  }, [mini, aspect, docked, area, cardSize, cornerFrame]);

  if (!mini || !pos) return null;

  const toggle = () => {
    const v = playbackBridge.getVideo();
    if (v.paused) v.play().catch(() => {});
    else v.pause();
  };

  const expand = () => {
    router.push(`/watch?v=${mini.mediaId}&ep=${mini.ep}`);
  };

  const stop = () => {
    playbackBridge.getVideo().pause();
    closeMini();
  };

  /* seekable progress bar — press + drag scrubs, release commits */
  const barDown = (e: React.PointerEvent<HTMLDivElement>) => {
    e.stopPropagation();
    setScrubbing(true);
    try {
      (e.currentTarget as HTMLElement).setPointerCapture?.(e.pointerId);
    } catch {
      /* WebView-safe */
    }
    barSeek(e);
  };
  const barMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!scrubbing) return;
    e.stopPropagation();
    barSeek(e);
  };
  const barUp = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!scrubbing) return;
    e.stopPropagation();
    setScrubbing(false);
    barSeek(e);
  };
  const barSeek = (e: React.PointerEvent<HTMLDivElement>) => {
    const rect = e.currentTarget.getBoundingClientRect();
    const pct = Math.min(1, Math.max(0, (e.clientX - rect.left) / rect.width));
    const v = playbackBridge.getVideo();
    if (isFinite(v.duration) && v.duration > 0) {
      v.currentTime = pct * v.duration;
      setSeek(pct);
      updateMini({ position: v.currentTime, duration: v.duration });
    }
  };

  /* ---------- sizes ---------- */
  const a = area();
  const floatingSz = cardSize({ w: a.w, h: a.h }, aspect);
  const floatW = floatingSz.w;
  const floatH = floatingSz.h;
  const dockW = Math.min(300, Math.round(a.vw * 0.44));
  const dockVideoH = Math.round(dockW / aspect);
  const dockH = dockVideoH + 74; // video + info block

  const cardW = docked ? dockW : floatW;
  const cardH = docked ? dockH : floatH;
  const x = docked ? pos.x : Math.min(a.left + a.w - floatW / 2, Math.max(a.left + floatW / 2, pos.x));
  const y = docked ? Math.max(a.top + dockH / 2 - 12, Math.min(a.top + a.h - dockH / 2, pos.y)) : Math.min(a.top + a.h - floatH / 2, Math.max(a.top + floatH / 2, pos.y));

  return (
    <div
      data-testid="mini-player"
      className="fixed z-[70]"
      style={{
        left: x - cardW / 2,
        top: y - cardH / 2,
        width: cardW,
        transition: snapAnim.current ? "left 450ms cubic-bezier(0.34,1.3,0.64,1), top 450ms cubic-bezier(0.34,1.3,0.64,1), width 220ms ease, height 220ms ease" : "width 160ms ease, height 160ms ease",
        touchAction: "none",
      }}
      onPointerDown={onPointerDown}
      onPointerMove={onPointerMove}
      onPointerUp={onPointerUp}
      onPointerCancel={onPointerUp}
      onDoubleClick={cycleZoom}
    >
      <div
        className={`relative overflow-hidden bg-black shadow-[0_6px_24px_rgba(0,0,0,0.5)] ${docked ? "rounded-2xl" : "rounded-xl"}`}
        style={{ height: cardH }}
      >
        {/* video surface (video fills the video box; letterboxed by object-contain) */}
        <div ref={setVideoContainer} className="absolute left-0 right-0 top-0 bg-black [&>video]:object-contain" style={{ height: docked ? dockVideoH : cardH }} />

        {/* GESTURE LAYER — sits ABOVE the video so Android WebView's hardware
            video surface can never swallow the drag/pinch/touch stream */}
        <div className="absolute inset-0 z-10" style={{ touchAction: "none" }} />

        {/* YTKACE shade: darker top + bottom so the white controls read */}
        <div className="pointer-events-none absolute inset-0 z-10" style={{ background: "linear-gradient(to bottom, rgba(0,0,0,0.45) 0%, rgba(0,0,0,0) 35%, rgba(0,0,0,0) 60%, rgba(0,0,0,0.55) 100%)" }} />

        {/* floating: corner buttons + seekable bottom bar (YouTube PiP layout) */}
        {!docked && (
          <>
            <button
              {...tapProps(toggle)}
              data-pip-btn
              className="absolute left-1.5 top-1.5 z-20 flex h-8 w-8 items-center justify-center rounded-full bg-black/45 text-white active:scale-90"
              aria-label={playing ? "Pause" : "Play"}
            >
              {playing ? <Pause size={15} fill="currentColor" /> : <Play size={15} fill="currentColor" />}
            </button>
            <button {...tapProps(stop)} data-pip-btn className="absolute right-1.5 top-1.5 z-20 flex h-8 w-8 items-center justify-center rounded-full bg-black/45 text-white active:scale-90" aria-label="Close">
              <X size={14} />
            </button>
            <button
              {...tapProps(expand)}
              data-pip-btn
              className="absolute right-1.5 top-11 z-20 flex h-8 w-8 items-center justify-center rounded-full bg-black/45 text-white active:scale-90"
              aria-label="Expand"
            >
              <Maximize2 size={13} />
            </button>
            <span className="pointer-events-none absolute bottom-[6px] left-2.5 z-20 text-[10px] font-medium tabular-nums text-white/85">
              {formatSeconds(playbackBridge.getVideo().currentTime || mini.position || 0)}
            </span>
            <span className="pointer-events-none absolute bottom-[6px] right-2.5 z-20 text-[10px] font-medium tabular-nums text-white/85">{formatSeconds(mini.duration || 0)}</span>
            {/* seekable 3px progress bar */}
            <div
              data-pip-btn
              className="absolute bottom-0 left-0 right-0 z-20 h-4 cursor-pointer"
              style={{ touchAction: "none" }}
              onPointerDown={barDown}
              onPointerMove={barMove}
              onPointerUp={barUp}
              onPointerCancel={barUp}
            >
              <div className="absolute bottom-0 left-0 right-0 h-[3px] bg-white/30" />
              <div className="absolute bottom-0 left-0 h-[3px] bg-brand" style={{ width: `${Math.min(100, seek * 100)}%` }} />
              <div className="absolute bottom-[-2px] h-[7px] w-[7px] -translate-x-1/2 rounded-full bg-brand" style={{ left: `${Math.min(100, seek * 100)}%`, opacity: scrubbing ? 1 : 0 }} />
            </div>
          </>
        )}

        {/* docked (portrait card): title + controls BELOW the video — YouTube
            minimized-player layout. The video occupies the top; this block is
            absolutely positioned under it. */}
        {docked && (
          <div className="absolute inset-x-0" style={{ top: dockVideoH, bottom: 0 }} data-player-ui>
            <div className="px-3 pt-1.5">
              <p className="line-clamp-1 text-[12px] font-medium text-white">{mini.title}</p>
              <p className="text-[10px] text-white/60">EP {mini.ep}</p>
            </div>
            <div className="flex items-center gap-1 px-2 pt-1">
              <button
                {...tapProps(toggle)}
                data-pip-btn
                className="flex h-8 w-8 items-center justify-center rounded-full text-white active:scale-90"
                aria-label={playing ? "Pause" : "Play"}
              >
                {playing ? <Pause size={16} fill="currentColor" /> : <Play size={16} fill="currentColor" />}
              </button>
              <button {...tapProps(expand)} data-pip-btn className="flex h-8 w-8 items-center justify-center rounded-full text-white active:scale-90" aria-label="Expand">
                <Maximize2 size={14} />
              </button>
              <div className="flex-1" />
              <button {...tapProps(stop)} data-pip-btn className="flex h-8 w-8 items-center justify-center rounded-full text-white active:scale-90" aria-label="Close">
                <X size={14} />
              </button>
            </div>
            {/* seekable progress bar */}
            <div
              data-pip-btn
              className="absolute bottom-0 left-0 right-0 h-4 cursor-pointer"
              style={{ touchAction: "none" }}
              onPointerDown={barDown}
              onPointerMove={barMove}
              onPointerUp={barUp}
              onPointerCancel={barUp}
            >
              <div className="absolute bottom-0 left-0 right-0 h-[3px] bg-white/30" />
              <div className="absolute bottom-0 left-0 h-[3px] bg-brand" style={{ width: `${Math.min(100, seek * 100)}%` }} />
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
