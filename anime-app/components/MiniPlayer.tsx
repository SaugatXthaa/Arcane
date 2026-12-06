"use client";

/**
 * ARCANE PiP window — same-to-same behavior as YTKACE's GlobalDownloadMiniPlayer:
 *
 * - free drag anywhere (pan), released → fling projection: a strong horizontal
 *   fling past the screen edge DISMISSES the window (swipe-to-close), any
 *   other release springs to the nearest corner (position persisted)
 * - pinch to zoom in/out (16:9 kept, clamped 150..60% of the safe area, size
 *   persisted) + double-tap cycles small/medium/large
 * - tap on the video area reopens the full watch page
 * - play/pause top-left, close top-right, gradient shade like YTKACE's card,
 *   3px progress bar at the bottom (seekable, unlike YTKACE's read-only bar)
 * - sits above the tab bar, black card, radius 12, shadow like YTKACE
 */

import { useCallback, useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { Pause, Play, X } from "lucide-react";
import { playbackBridge, useUI } from "@/lib/stores";
import { upsertHistory } from "@/lib/db";
import { formatSeconds } from "@/lib/format";

const MIN_W = 150;
const PIP_KEY = "arcane:pip:v1";
const TAP_SLOP = 6;
const FLING_V = 700; // px/s

interface PipGeom {
  corner: 0 | 1 | 2 | 3; // 0=TL 1=TR 2=BL 3=BR (ytkace corner encoding)
  size: number; // max dimension in px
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
  const cardRef = useRef<HTMLDivElement>(null);
  const [playing, setPlaying] = useState(false);
  const [pos, setPos] = useState<{ x: number; y: number } | null>(null); // center-based
  const [size, setSize] = useState(220);
  const [w, setW] = useState(9);
  const [h, setH] = useState(16);
  const [seek, setSeek] = useState(0);
  const saveTimer = useRef<ReturnType<typeof setInterval> | null>(null);
  const geom = useRef<PipGeom>(loadGeom());
  const snapAnim = useRef(true);
  const pointers = useRef<Map<number, { x: number; y: number }>>(new Map());
  const drag = useRef<{ startX: number; startY: number; cx: number; cy: number; t: number; vx: number; vy: number; moved: boolean; lastX?: number; lastY?: number } | null>(null);
  const pinch = useRef<{ startSize: number; dist: number } | null>(null);

  /* ---------- attach the shared video ---------- */
  useEffect(() => {
    if (!mini || !containerRef.current) return;
    const v = playbackBridge.getVideo();
    playbackBridge.activeOwner = "mini";
    if (v.parentElement !== containerRef.current) {
      containerRef.current.appendChild(v); // moving the node preserves playback
    }
    setPlaying(!v.paused);
    const onPlay = () => setPlaying(true);
    const onPause = () => setPlaying(false);
    const onTime = () => {
      if (isFinite(v.duration) && v.duration > 0) setSeek(v.currentTime / v.duration);
    };
    const onMeta = () => {
      if (v.videoWidth && v.videoHeight) {
        const aspect = Math.max(9 / 16, Math.min(v.videoWidth / v.videoHeight, 16 / 9));
        setW(aspect >= 1 ? Math.round(aspect * 100) / 100 : 9);
        setH(aspect >= 1 ? 16 : Math.round(1 / aspect * 100) / 100);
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
    (area: { w: number; h: number }, aspect: number) => {
      const base = geom.current.size;
      const maxWidth = area.w - 20;
      const maxHeight = area.h * 0.6;
      const limit = aspect >= 1 ? Math.min(maxWidth, maxHeight * aspect) : Math.min(maxHeight, maxWidth / aspect);
      const clamped = Math.max(Math.min(MIN_W, limit), Math.min(base, limit));
      return aspect >= 1 ? { w: Math.round(clamped), h: Math.round(clamped / aspect) } : { w: Math.round(clamped * aspect), h: Math.round(clamped) };
    },
    []
  );

  const cornerFrame = useCallback(
    (corner: PipGeom["corner"], sz: { w: number; h: number }, area: { w: number; h: number }, left0: number, top0: number) => {
      const x = corner === 0 || corner === 2 ? left0 : left0 + area.w - sz.w;
      const y = corner === 0 || corner === 1 ? top0 : top0 + area.h - sz.h;
      return { x: x + sz.w / 2, y: y + sz.h / 2 }; // center coords
    },
    []
  );

  const area = useCallback(() => {
    const vw = window.innerWidth;
    const vh = window.innerHeight;
    // above the tab bar (~64px) + safe areas, 10px margins like ytkace
    const top = 10;
    const bottom = vh - 74;
    return { w: vw - 20, h: Math.max(120, bottom - top), left: 10, top, vw, vh };
  }, []);

  /* initial placement on open */
  useEffect(() => {
    if (!mini) return;
    const a = area();
    const aspect = w / h;
    const sz = cardSize({ w: a.w, h: a.h }, aspect);
    setSize(sz.w);
    const f = cornerFrame(geom.current.corner, sz, { w: a.w, h: a.h }, a.left, a.top);
    setPos({ x: f.x, y: f.y });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mini]);

  /* ---------- pan + pinch + tap (pointer events) ---------- */
  const onPointerDown = (e: React.PointerEvent) => {
    if ((e.target as HTMLElement).closest("[data-pip-btn]")) return;
    (e.target as HTMLElement).setPointerCapture?.(e.pointerId);
    pointers.current.set(e.pointerId, { x: e.clientX, y: e.clientY });
    if (pointers.current.size === 2) {
      const [p1, p2] = Array.from(pointers.current.values());
      pinch.current = { startSize: size, dist: Math.hypot(p1.x - p2.x, p1.y - p2.y) };
      drag.current = null;
      snapAnim.current = false;
    } else if (pointers.current.size === 1) {
      const a = area();
      const aspect = w / h;
      const sz = cardSize({ w: a.w, h: a.h }, aspect);
      drag.current = { startX: e.clientX, startY: e.clientY, cx: pos?.x ?? a.left + sz.w / 2, cy: pos?.y ?? a.top + sz.h / 2, t: performance.now(), vx: 0, vy: 0, moved: false };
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
      const aspect = w / h;
      geom.current.size = Math.max(150, Math.min(900, pinch.current.startSize * scale));
      const sz = cardSize({ w: a.w, h: a.h }, aspect);
      setSize(sz.w);
      setPos((p) => {
        const np = clampCenter(p ?? { x: a.left + sz.w / 2, y: a.top + sz.h / 2 }, sz, a);
        return np;
      });
      return;
    }

    const d = drag.current;
    if (!d || pointers.current.size !== 1) return;
    const dx = e.clientX - d.startX;
    const dy = e.clientY - d.startY;
    if (Math.abs(dx) > TAP_SLOP || Math.abs(dy) > TAP_SLOP) d.moved = true;
    const now = performance.now();
    const dt = Math.max(1, now - d.t);
    d.vx = ((e.clientX - (d.cx + (d.lastX ?? 0))) / dt) * 1000;
    d.vy = ((e.clientY - (d.cy + (d.lastY ?? 0))) / dt) * 1000;
    d.lastX = dx;
    d.lastY = dy;
    d.t = now;
    setPos({ x: d.cx + dx, y: d.cy + dy });
  };

  const onPointerUp = (e: React.PointerEvent) => {
    pointers.current.delete(e.pointerId);
    (e.target as HTMLElement).releasePointerCapture?.(e.pointerId);
    if (pointers.current.size === 1 && pinch.current) {
      // one finger lifted mid-pinch → restart drag from here
      const p = Array.from(pointers.current.values())[0];
      pinch.current = null;
      const a = area();
      drag.current = { startX: p.x, startY: p.y, cx: pos?.x ?? p.x, cy: pos?.y ?? p.y, t: performance.now(), vx: 0, vy: 0, moved: true };
      return;
    }
    if (pointers.current.size > 0) return;
    snapAnim.current = true;

    const d = drag.current;
    drag.current = null;
    if (!d) return;
    if (!d.moved) {
      expand(); // tap → open the full player
      return;
    }
    const a = area();
    const aspect = w / h;
    const sz = cardSize({ w: a.w, h: a.h }, aspect);
    const halfW = sz.w / 2;
    const projectedX = (pos?.x ?? 0) + (d.vx || 0) * 0.18;
    const flungLeft = projectedX + halfW * 0.4 < a.left && (d.vx || 0) < -FLING_V;
    const flungRight = projectedX - halfW * 0.4 > a.left + a.w && (d.vx || 0) > FLING_V;
    if (flungLeft || flungRight) {
      stop(); // swipe-to-dismiss like ytkace
      return;
    }
    const left = projectedX < a.left + a.w / 2;
    const top = (pos?.y ?? 0) < a.top + a.h / 2;
    const corner: PipGeom["corner"] = ((top ? 0 : 2) + (left ? 0 : 1)) as PipGeom["corner"];
    geom.current.corner = corner;
    persistGeom();
    const f = cornerFrame(corner, sz, { w: a.w, h: a.h }, a.left, a.top);
    setPos({ x: f.x, y: f.y });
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
    const aspect = w / h;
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
      const aspect = w / h;
      const sz = cardSize({ w: a.w, h: a.h }, aspect);
      setSize(sz.w);
      const f = cornerFrame(geom.current.corner, sz, { w: a.w, h: a.h }, a.left, a.top);
      setPos({ x: f.x, y: f.y });
    };
    window.addEventListener("resize", onResize);
    return () => window.removeEventListener("resize", onResize);
  }, [mini, w, h, area, cardSize, cornerFrame]);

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

  const onSeek = (ev: React.PointerEvent<HTMLDivElement>) => {
    const rect = ev.currentTarget.getBoundingClientRect();
    const pct = Math.min(1, Math.max(0, (ev.clientX - rect.left) / rect.width));
    const v = playbackBridge.getVideo();
    if (isFinite(v.duration) && v.duration > 0) {
      v.currentTime = pct * v.duration;
      setSeek(pct);
      updateMini({ position: v.currentTime, duration: v.duration });
    }
  };

  const aspectStyle = { width: size, height: Math.round((size * h) / w) };

  return (
    <div
      ref={cardRef}
      data-testid="mini-player"
      className="fixed z-[70]"
      style={{
        left: pos.x - aspectStyle.width / 2,
        top: pos.y - aspectStyle.height / 2,
        width: aspectStyle.width,
        transition: snapAnim.current ? "left 450ms cubic-bezier(0.34,1.3,0.64,1), top 450ms cubic-bezier(0.34,1.3,0.64,1), width 200ms ease, height 200ms ease" : "width 160ms ease, height 160ms ease",
        touchAction: "none",
      }}
      onPointerDown={onPointerDown}
      onPointerMove={onPointerMove}
      onPointerUp={onPointerUp}
      onPointerCancel={onPointerUp}
      onDoubleClick={cycleZoom}
    >
      <div className="relative overflow-hidden rounded-xl bg-black shadow-[0_4px_12px_rgba(0,0,0,0.35)]" style={{ aspectRatio: `${w}/${h}` }}>
        <div ref={containerRef} className="absolute inset-0 bg-black" />
        {/* YTKACE shade: darker top + bottom so the white controls read */}
        <div className="pointer-events-none absolute inset-0" style={{ background: "linear-gradient(to bottom, rgba(0,0,0,0.45) 0%, rgba(0,0,0,0) 35%, rgba(0,0,0,0) 60%, rgba(0,0,0,0.55) 100%)" }} />
        <button
          data-pip-btn
          onClick={toggle}
          className="absolute left-1.5 top-1.5 flex h-8 w-8 items-center justify-center rounded-full text-white active:scale-90"
          aria-label={playing ? "Pause" : "Play"}
        >
          {playing ? <Pause size={16} fill="currentColor" /> : <Play size={16} fill="currentColor" />}
        </button>
        <button data-pip-btn onClick={stop} className="absolute right-1.5 top-1.5 flex h-8 w-8 items-center justify-center rounded-full text-white active:scale-90" aria-label="Close">
          <X size={15} />
        </button>
        <span className="pointer-events-none absolute bottom-[5px] left-2.5 text-[10px] font-medium tabular-nums text-white/85">
          {formatSeconds(playbackBridge.getVideo().currentTime || mini.position || 0)}
        </span>
        <span className="pointer-events-none absolute bottom-[5px] right-2.5 text-[10px] font-medium tabular-nums text-white/85">
          {formatSeconds(mini.duration || 0)}
        </span>
        {/* seekable 3px progress bar (ytkace's read-only bar, upgraded) */}
        <div data-pip-btn className="absolute bottom-0 left-0 right-0 h-4 cursor-pointer" onPointerDown={onSeek}>
          <div className="absolute bottom-0 left-0 right-0 h-[3px] bg-white/30" />
          <div className="absolute bottom-0 left-0 h-[3px] bg-red-600" style={{ width: `${Math.min(100, seek * 100)}%` }} />
        </div>
      </div>
    </div>
  );
}
