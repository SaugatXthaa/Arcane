"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { Maximize2, Pause, Play, X } from "lucide-react";
import { playbackBridge, useUI } from "@/lib/stores";
import { upsertHistory } from "@/lib/db";

export default function MiniPlayer() {
  const mini = useUI((s) => s.mini);
  const closeMini = useUI((s) => s.closeMini);
  const updateMini = useUI((s) => s.updateMini);
  const router = useRouter();
  const containerRef = useRef<HTMLDivElement>(null);
  const [playing, setPlaying] = useState(false);
  const saveTimer = useRef<ReturnType<typeof setInterval> | null>(null);

  // attach the shared video element into the mini container
  useEffect(() => {
    if (!mini || !containerRef.current) return;
    const v = playbackBridge.getVideo();
    playbackBridge.activeOwner = "mini";
    if (v.parentElement !== containerRef.current) {
      // moving the node preserves playback state
      containerRef.current.appendChild(v);
    }
    setPlaying(!v.paused);

    const onPlay = () => setPlaying(true);
    const onPause = () => setPlaying(false);
    v.addEventListener("play", onPlay);
    v.addEventListener("pause", onPause);

    // persist progress while in mini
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
      if (saveTimer.current) clearInterval(saveTimer.current);
    };
  }, [mini]);

  if (!mini) return null;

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

  return (
    <div className="fixed bottom-4 right-4 z-[70] w-[400px] max-w-[calc(100vw-32px)] fade-in" data-testid="mini-player">
      <div className="overflow-hidden rounded-xl bg-[#212121] shadow-[0_8px_40px_rgba(0,0,0,0.7)]">
        <div ref={containerRef} className="relative aspect-video w-full bg-black" />
        <div className="flex items-center gap-2 px-3 py-2.5">
          <button onClick={toggle} className="rounded-full p-2 text-white hover:bg-white/10" aria-label={playing ? "Pause" : "Play"}>
            {playing ? <Pause size={20} fill="currentColor" /> : <Play size={20} fill="currentColor" />}
          </button>
          <div className="min-w-0 flex-1" onClick={expand} role="button" tabIndex={0}>
            <p className="truncate text-sm font-medium text-white">{mini.title}</p>
            <p className="text-xs text-white/60">Episode {mini.ep}</p>
          </div>
          <button onClick={expand} className="rounded-full p-2 text-white hover:bg-white/10" aria-label="Expand">
            <Maximize2 size={18} />
          </button>
          <button onClick={stop} className="rounded-full p-2 text-white hover:bg-white/10" aria-label="Close miniplayer">
            <X size={18} />
          </button>
        </div>
      </div>
    </div>
  );
}
