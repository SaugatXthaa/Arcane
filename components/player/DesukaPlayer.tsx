"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import {
  Antenna,
  Camera,
  ChevronLeft,
  ChevronRight,
  Gauge,
  Info,
  ListVideo,
  Maximize,
  Minimize,
  Pause,
  PictureInPicture2,
  Play,
  Repeat,
  RotateCcw,
  RotateCw,
  Settings,
  SkipForward,
  Sparkles,
  Subtitles,
  Volume1,
  Volume2,
  VolumeX,
} from "lucide-react";
import type { Media, StreamSource } from "@/lib/types";
import type { WatchServer } from "@/lib/streams";
import { playbackBridge, useUI, useSettings } from "@/lib/stores";
import { getHistoryEntry, upsertHistory, getListEntry, putListEntry } from "@/lib/db";
import { pushEntryChange } from "@/lib/sync";
import { formatSeconds } from "@/lib/format";
import { DesukaRenderer, ANIME4K_MODES } from "@/lib/desuka/engine";
import { toggleFullscreen as toggleFs, isFullscreenActive, subscribeFullscreen, ensureExited, enterIosVideoFullscreen, exitIosVideoFullscreen, subscribeIosPresentation } from "./fs";
import { tapProps } from "./tap";

interface DesukaPlayerProps {
  media: Media;
  ep: number;
  totalEps: number;
  source: StreamSource;
  altSources: StreamSource[];
  theater: boolean;
  onTheater: () => void;
  onNextEp: () => void;
  onPrevEp: () => void;
  mobile?: boolean;
  servers?: WatchServer[];
  serverId?: string;
  onPickServer?: (id: string) => void;
  onPlaybackError?: (why: string) => void;
  onAudioPick?: (lang: "sub" | "hardsub" | "dub") => void;
  /** OP/ED skip windows (SponsorBlock-equivalent) carried by the lane. */
  intro?: { start: number; end: number } | null;
  outro?: { start: number; end: number } | null;
  /** Jump straight to an episode (playback queue). */
  onGoEp?: (n: number) => void;
  resumeAt?: number;
  serversLoading?: boolean;
}

interface HlsLevel {
  height: number;
  index: number;
}

const SPEEDS = [0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2];
const ASPECTS = ["auto", "16:9", "4:3", "2.35:1"] as const;
const L = {
  en: {
    shaders: "Shaders",
    speed: "Playback speed",
    quality: "Quality",
    servers: "Servers",
    subs: "Subtitles",
    audio: "Audio",
    screenshot: "Screenshot saved",
    frameStep: "Frame step",
    debandOn: "enable deband",
    debandOff: "disable deband",
    aspect: "Aspect ratio",
    rotate: "Rotate",
    zoom: "Zoom",
    reset: "Pan & scan reset",
    info: "Video info",
    notAvailable: "not available in this browser",
  },
  es: {
    shaders: "Shaders",
    speed: "Velocidad",
    quality: "Calidad",
    servers: "Servidores",
    subs: "Subtítulos",
    audio: "Audio",
    screenshot: "Captura guardada",
    frameStep: "Paso de fotograma",
    debandOn: "deband activado",
    debandOff: "deband desactivado",
    aspect: "Relación de aspecto",
    rotate: "Rotar",
    zoom: "Zoom",
    reset: "Restablecer pan & scan",
    info: "Info del vídeo",
    notAvailable: "no disponible en este navegador",
  },
};

/**
 * Desuka MPV player — ARCANE's second playback engine, ported from the
 * mpv-desuka pack: ModernX-style UI, real Anime4K WebGL2 shaders, OSD,
 * mpv keybindings, pan & scan, frame stepping, screenshots, track menus.
 */
export default function DesukaPlayer({
  media,
  ep,
  totalEps,
  source,
  altSources,
  theater,
  onNextEp,
  onPrevEp,
  servers = [],
  serverId = "",
  onPickServer,
  onPlaybackError,
  onAudioPick,
  intro,
  outro,
  onGoEp,
  resumeAt = 0,
  serversLoading,
}: DesukaPlayerProps) {
  const router = useRouter();
  const settings = useSettings((s) => s.settings);
  const updateSettings = useSettings((s) => s.update);
  const showToast = useUI((s) => s.showToast);
  const openMini = useUI((s) => s.openMini);
  const closeMini = useUI((s) => s.closeMini);
  const t = L[settings.dsUiLanguage] || L.en;

  const containerRef = useRef<HTMLDivElement>(null);
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const barRef = useRef<HTMLDivElement>(null);
  const rendererRef = useRef<DesukaRenderer | null>(null);
  const previewRef = useRef<HTMLVideoElement | null>(null);
  const resumeApplied = useRef(false);
  const [hlsInstance, setHlsInstance] = useState<{ destroy: () => void; currentLevel: number; levels: HlsLevel[]; subtitleTracks: { id: number; name: string }[]; subtitleTrack: number; audioTracks?: { id: number; name: string; lang?: string }[]; audioTrack?: number } | null>(null);

  const [playing, setPlaying] = useState(false);
  const [buffering, setBuffering] = useState(false);
  const [time, setTime] = useState(0);
  const [duration, setDuration] = useState(0);
  const [buffered, setBuffered] = useState(0);
  const [volume, setVolume] = useState(settings.dsVolumeInit / 100 || 1);
  const [muted, setMuted] = useState(false);
  const [speed, setSpeed] = useState(settings.defaultSpeed || 1);
  const [loop, setLoop] = useState(false);
  const [quality, setQuality] = useState<string>("auto");
  const [levels, setLevels] = useState<HlsLevel[]>([]);
  const [fullscreen, setFullscreen] = useState(false);
  const [controlsVisible, setControlsVisible] = useState(true);
  const [menu, setMenu] = useState<"none" | "root" | "quality" | "speed" | "subs" | "audio" | "audiolang" | "servers" | "video" | "ajn" | "queue">("none");
  const [scrubbing, setScrubbing] = useState(false);
  const [scrubPreview, setScrubPreview] = useState(0);
  const [hoverTime, setHoverTime] = useState<number | null>(null);
  const [thumbFrame, setThumbFrame] = useState<string | null>(null);
  const [osd, setOsd] = useState<{ msg: string; id: number } | null>(null);
  const [shaderMode, setShaderMode] = useState(settings.dsShaderMode);
  const [shaderReady, setShaderReady] = useState(true);
  const [aspect, setAspect] = useState<(typeof ASPECTS)[number]>("auto");
  const [rotation, setRotation] = useState(0);
  const [zoom, setZoom] = useState(1);
  const [pan, setPan] = useState({ x: 0, y: 0 });
  const [subDelay, setSubDelay] = useState(settings.subDelay || 0);
  const [subScale, setSubScale] = useState(settings.dsSubScale);
  const [subPos, setSubPos] = useState(settings.dsSubPos);
  const [infoOpen, setInfoOpen] = useState(false);
  const [upNext, setUpNext] = useState(false);
  const [countdown, setCountdown] = useState(5);
  const [dragBright, setDragBright] = useState<number | null>(null);
  // ytkace-parity gesture overlays
  const [swipeSeekHud, setSwipeSeekHud] = useState<{ delta: number; target: number } | null>(null);
  const [holdSeekHud, setHoldSeekHud] = useState<"back" | "fwd" | null>(null);
  const [holding2x, setHolding2x] = useState(false);
  const [ripples, setRipples] = useState<{ id: number; x: number; forward: boolean }[]>([]);
  // refs mirroring state for the rate self-heal guard — a leaked hold-2x rate
  // can never outrun its pointerup on touch ("dub plays 2x, UI shows Normal")
  const speedRef = useRef(settings.defaultSpeed || 1);
  const holding2xRef = useRef(false);
  useEffect(() => {
    speedRef.current = speed;
  }, [speed]);
  useEffect(() => {
    holding2xRef.current = holding2x;
  }, [holding2x]);
  const resizeRef = useRef<(() => void) | null>(null);
  const tapRef = useRef<{ t: number; x: number } | null>(null);
  const holdTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const clickTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const heldRef = useRef(false);
  const vertRef = useRef<{ y: number; side: "left" | "right"; vol: number; bright: number } | null>(null);
  // swipe-to-seek (ytkace): horizontal drag on the video surface scrubs
  const hseekRef = useRef<{ x0: number; t0: number; active: boolean } | null>(null);
  // hold-to-seek repeating ticker
  const holdSeekInterval = useRef<ReturnType<typeof setInterval> | null>(null);
  const holdSeekSide = useRef<"back" | "fwd">("fwd");
  const timeAtHold = useRef(0);
  // swipe-down-to-exit-fullscreen (YouTube parity)
  const swipeRef = useRef<{ x: number; y: number; t: number } | null>(null);

  const seek = useCallback((ts: number) => {
    const v = playbackBridge.getVideo();
    v.currentTime = Math.max(0, Math.min(ts, v.duration || ts));
    setTime(v.currentTime);
  }, []);

  const showOsd = useCallback(
    (msg: string) => {
      const id = Date.now();
      setOsd({ msg, id });
      setTimeout(() => setOsd((o) => (o?.id === id ? null : o)), settings.dsOsdDuration || 1500);
      if (settings.dsToast) showToast(msg);
    },
    [settings.dsOsdDuration, settings.dsToast, showToast]
  );

  const reportError = useCallback(
    (why: string) => {
      try {
        onPlaybackError?.(why);
      } catch {
        /* noop */
      }
    },
    [onPlaybackError]
  );

  // ---------- video attach + events ----------
  useEffect(() => {
    closeMini();
    const v = playbackBridge.getVideo();
    playbackBridge.activeOwner = "watch";
    const c = containerRef.current;
    if (c && v.parentElement !== c) {
      // video hidden behind the shader canvas (canvas draws the frames)
      v.style.opacity = "0";
      c.appendChild(v);
    }
    v.volume = Math.min(1, Math.max(0, settings.dsVolumeInit / 100 || 1));
    v.muted = playbackBridge.muted ?? false;
    setVolume(v.volume);
    setMuted(v.muted);
    setPlaying(!v.paused);
    setTime(v.currentTime);
    setDuration(v.duration || 0);

    const onTime = () => {
      setTime(v.currentTime);
      // SponsorBlock-equivalent auto-skip on the lane's OP/ED windows
      if (settings.autoSkipIntro && intro && v.currentTime >= intro.start - 0.35 && v.currentTime < intro.end - 0.35) {
        v.currentTime = intro.end;
        showToast("Skipped opening");
      }
      if (settings.autoSkipIntro && outro && v.currentTime >= outro.start - 0.35 && v.currentTime < outro.end - 0.35 && ep < totalEps) {
        v.currentTime = outro.end;
        showToast("Skipped ending");
      }
    };
    const onDur = () => setDuration(v.duration || 0);
    const onProg = () => {
      try {
        if (v.buffered.length) setBuffered(v.buffered.end(v.buffered.length - 1));
      } catch {}
    };
    const onPlay = () => {
      setPlaying(true);
      setBuffering(true);
    };
    const onPlaying = () => setBuffering(false);
    const onPause = () => {
      setPlaying(false);
      setBuffering(false);
      setControlsVisible(true);
      saveProgress();
    };
    const onWait = () => setBuffering(true);
    const onVol = () => {
      setVolume(v.volume);
      setMuted(v.muted);
      playbackBridge.volume = v.volume;
      playbackBridge.muted = v.muted;
    };
    const onRate = () => {
      // SELF-HEAL: any rate the user did not choose (leaked hold-2x after a
      // pointercancel, provider quirks) snaps back to the chosen speed within
      // one ratechange tick — audio never stays sped-up while the speed menu
      // shows Normal.
      if (!holding2xRef.current && Math.abs(v.playbackRate - speedRef.current) > 0.001) {
        v.playbackRate = speedRef.current;
        return;
      }
      setSpeed(v.playbackRate);
    };
    const onEnd = () => {
      if (loop) {
        v.currentTime = 0;
        v.play().catch(() => {});
        return;
      }
      saveProgress(true);
      handleEnded();
    };
    const onErr = () => {
      const code = v.error?.code;
      reportError(`video_error${code ? ":" + code : ""}`);
    };

    v.addEventListener("timeupdate", onTime);
    v.addEventListener("loadedmetadata", onDur);
    v.addEventListener("progress", onProg);
    v.addEventListener("play", onPlay);
    v.addEventListener("playing", onPlaying);
    v.addEventListener("pause", onPause);
    v.addEventListener("waiting", onWait);
    v.addEventListener("volumechange", onVol);
    v.addEventListener("ratechange", onRate);
    v.addEventListener("ended", onEnd);
    v.addEventListener("error", onErr);

    return () => {
      v.removeEventListener("timeupdate", onTime);
      v.removeEventListener("loadedmetadata", onDur);
      v.removeEventListener("progress", onProg);
      v.removeEventListener("play", onPlay);
      v.removeEventListener("playing", onPlaying);
      v.removeEventListener("pause", onPause);
      v.removeEventListener("waiting", onWait);
      v.removeEventListener("volumechange", onVol);
      v.removeEventListener("ratechange", onRate);
      v.removeEventListener("ended", onEnd);
      v.removeEventListener("error", onErr);
      saveProgress();
      v.style.opacity = "";
      rendererRef.current?.dispose();
      rendererRef.current = null;
      const vid = playbackBridge.getVideo();
      if (!vid.paused && vid.duration > 0 && isFinite(vid.duration) && vid.currentTime < vid.duration * 0.95 && playbackBridge.src) {
        useUI.getState().openMini({
          mediaId: media.id,
          ep,
          title: media.title.english || media.title.romaji,
          cover: media.cover,
          url: playbackBridge.src,
          type: playbackBridge.type || "mp4",
          position: vid.currentTime,
          duration: vid.duration,
          playing: true,
          muted: vid.muted,
        });
      }
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [media.id, ep]);

  // ---------- source loading ----------
  useEffect(() => {
    let cancelled = false;
    resumeApplied.current = false;
    const v = playbackBridge.getVideo();

    const applySrc = async () => {
      if (playbackBridge.src === source.url) {
        setDuration(v.duration || 0);
        return;
      }
      playbackBridge.src = source.url;
      playbackBridge.type = source.type;
      setLevels([]);

      if (source.type === "hls" && !v.canPlayType("application/vnd.apple.mpegurl")) {
        const Hls = (await import("hls.js")).default;
        if (cancelled) return;
        playbackBridge.hls?.destroy();
        const hls = new Hls({ enableWorker: true, lowLatencyMode: false });
        hls.on(Hls.Events.ERROR, (_evt, data) => {
          if (data.fatal) reportError(`hls:${data.details}`);
        });
        playbackBridge.hls = hls as unknown as typeof playbackBridge.hls;
        hls.loadSource(source.url);
        hls.attachMedia(v);
        hls.on(Hls.Events.MANIFEST_PARSED, () => {
          if (cancelled) return;
          setLevels(hls.levels.map((l, i) => ({ height: l.height, index: i })));
          pickQuality(settings.defaultQuality, hls.levels.map((l, i) => ({ height: l.height, index: i })), hls);
        });
        setHlsInstance(hls as unknown as typeof hlsInstance);
        v.play().catch(() => {});
      } else {
        playbackBridge.hls?.destroy();
        playbackBridge.hls = null;
        setHlsInstance(null);
        v.src = source.url;
        v.play().catch(() => {});
      }
    };
    applySrc();
    (async () => {
      const tryResume = (pos: number) => {
        if (resumeApplied.current) return;
        resumeApplied.current = true;
        playbackBridge.resumed = true;
        if (settings.dsWatchLater) setTimeout(() => seek(pos), 400);
      };
      if (resumeAt > 0) {
        const waitStart = Date.now();
        const poll = setInterval(() => {
          if (cancelled) {
            clearInterval(poll);
            return;
          }
          const dur = playbackBridge.getVideo().duration;
          if ((dur && isFinite(dur)) || Date.now() - waitStart > 6000) {
            clearInterval(poll);
            tryResume(Math.min(resumeAt, dur ? dur - 2 : resumeAt));
          }
        }, 200);
      }
      const h = await getHistoryEntry(media.id, ep);
      if (h && h.duration > 0 && h.position / h.duration < 0.95 && playbackBridge.src === source.url && !playbackBridge.resumed && !resumeApplied.current) {
        tryResume(h.position);
      }
    })();
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [source.url, media.id, ep]);

  useEffect(() => {
    playbackBridge.resumed = false;
    setUpNext(false);
  }, [media.id, ep]);

  // ---------- shader engine ----------
  useEffect(() => {
    const canvas = canvasRef.current;
    const v = playbackBridge.getVideo();
    if (!canvas) return;
    let alive = true;
    const boot = async () => {
      if (!rendererRef.current) {
        try {
          rendererRef.current = new DesukaRenderer(canvas, v);
        } catch {
          setShaderReady(false);
          v.style.opacity = "1";
          return;
        }
      }
      // size the canvas to the video (cap by device pixels for perf)
      const dpr = Math.min(window.devicePixelRatio || 1, 1.5);
      const sizeCanvas = () => {
        const rect = canvas.getBoundingClientRect();
        const vw = v.videoWidth || rect.width;
        const vh = v.videoHeight || rect.height;
        canvas.width = Math.max(2, Math.round((rect.width || vw) * dpr));
        canvas.height = Math.max(2, Math.round((rect.height || vh) * dpr));
      };
      sizeCanvas();
      resizeRef.current?.();
      const onResize = () => sizeCanvas();
      window.addEventListener("resize", onResize);
      resizeRef.current = () => window.removeEventListener("resize", onResize);
      const r = rendererRef.current;
      try {
        await r.setMode(settings.dsShaderMode, settings.dsDeband);
        if (!alive) return;
        setShaderReady(!r.isFailed());
      } catch {
        if (!alive) return;
        setShaderReady(false);
        v.style.opacity = "1";
      }
    };
    boot();
    return () => {
      alive = false;
      resizeRef.current?.();
      resizeRef.current = null;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [settings.dsShaderMode, settings.dsDeband, media.id, ep]);

  // resize shader canvas when fullscreen toggles
  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const id = setTimeout(() => {
      const rect = canvas.getBoundingClientRect();
      const v = playbackBridge.getVideo();
      const dpr = Math.min(window.devicePixelRatio || 1, 1.5);
      canvas.width = Math.max(2, Math.round((rect.width || v.videoWidth) * dpr));
      canvas.height = Math.max(2, Math.round((rect.height || v.videoHeight) * dpr));
    }, 80);
    return () => clearTimeout(id);
  }, [fullscreen, theater]);

  // pause renderer when shaders off — video shows directly
  useEffect(() => {
    const r = rendererRef.current;
    const v = playbackBridge.getVideo();
    if (!r) return;
    if (settings.dsShaderMode === 0 && !settings.dsDeband) {
      r.stop();
      v.style.opacity = "1";
    } else {
      v.style.opacity = "0";
      r.start();
    }
  }, [settings.dsShaderMode, settings.dsDeband, shaderReady]);

  // ---------- pan & scan / aspect / rotate applied to the video element ----------
  useEffect(() => {
    const v = playbackBridge.getVideo();
    v.style.transformOrigin = "center center";
    v.style.transform = `rotate(${rotation}deg) scale(${zoom}) translate(${pan.x * 100}%, ${pan.y * 100}%)`;
    if (aspect !== "auto") {
      v.style.aspectRatio = aspect.replace(":", " / ");
      v.style.objectFit = "contain";
    } else {
      v.style.aspectRatio = "";
      v.style.objectFit = "";
    }
  }, [rotation, zoom, pan, aspect]);

  // ---------- subtitle engine (delay / scale / position) ----------
  useEffect(() => {
    const v = playbackBridge.getVideo();
    const styleId = "desuka-cue-style";
    if (!document.getElementById(styleId)) {
      const s = document.createElement("style");
      s.id = styleId;
      document.head.appendChild(s);
    }
    const styleEl = document.getElementById(styleId)!;
    styleEl.textContent = `video::cue { font-size: ${Math.round(16 * (subScale / 100))}px; }`;
    const applyDelay = () => {
      for (const track of v.textTracks) {
        if (track.mode !== "showing" && track.mode !== "hidden") continue;
        const cues = track.cues;
        if (!cues) continue;
        for (let i = 0; i < cues.length; i++) {
          const cue = cues[i] as VTTCue & { __origStart?: number; __origEnd?: number };
          const origStart = cue.__origStart ?? cue.startTime;
          const origEnd = cue.__origEnd ?? cue.endTime;
          if (cue.__origStart === undefined) {
            cue.__origStart = cue.startTime;
            cue.__origEnd = cue.endTime;
          }
          cue.startTime = Math.max(0, origStart + subDelay);
          cue.endTime = Math.max(0.01, origEnd + subDelay);
          if (subPos !== 90) {
            cue.snapToLines = false;
            cue.line = subPos;
          }
        }
      }
    };
    try {
      applyDelay();
    } catch {
      /* cues not ready */
    }
    const v2 = v;
    const onLoaded = () => setTimeout(applyDelay, 300);
    v2.textTracks.addEventListener?.("addtrack", onLoaded);
    return () => {
      v2.textTracks.removeEventListener?.("addtrack", onLoaded);
    };
  }, [subDelay, subScale, subPos, source.url]);

  // ---------- progress saving ----------
  const saveProgress = useCallback(
    (force = false) => {
      if (settings.pauseHistory && !force) return;
      const v = playbackBridge.getVideo();
      if (!v || !v.duration || !isFinite(v.duration)) return;
      const pos = v.currentTime;
      if (pos < 3 && !force) return;
      upsertHistory({
        key: `${media.id}:${ep}`,
        mediaId: media.id,
        idMal: media.idMal,
        title: media.title.english || media.title.romaji,
        cover: media.cover,
        ep,
        position: pos >= v.duration * 0.95 ? 0 : pos,
        duration: v.duration,
        watchedAt: Date.now(),
        episodes: media.episodes,
      });
    },
    [media, ep, settings.pauseHistory]
  );

  useEffect(() => {
    const t = setInterval(() => {
      if (playbackBridge.getVideo().paused === false) saveProgress();
    }, 5000);
    return () => clearInterval(t);
  }, [saveProgress]);

  const handleEnded = useCallback(() => {
    (async () => {
      let entry = await getListEntry(media.id);
      if (!entry) {
        entry = {
          mediaId: media.id,
          idMal: media.idMal,
          title: media.title.english || media.title.romaji,
          cover: media.cover,
          episodes: media.episodes,
          status: "watching",
          progress: 0,
          score: 0,
          addedAt: Date.now(),
          updatedAt: Date.now(),
          source: "local",
        };
      }
      entry.progress = Math.max(entry.progress, ep);
      if (media.episodes && entry.progress >= media.episodes) entry.status = "completed";
      else if (entry.status === "plan") entry.status = "watching";
      entry.updatedAt = Date.now();
      await putListEntry(entry);
      pushEntryChange(entry, settings);
      if (settings.autoplayNext && ep < totalEps) {
        setCountdown(5);
        setUpNext(true);
      }
    })();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [media, ep, totalEps, settings]);

  useEffect(() => {
    if (!upNext) return;
    const tt = setInterval(() => {
      setCountdown((c) => {
        if (c <= 1) {
          clearInterval(tt);
          onNextEp();
          return 0;
        }
        return c - 1;
      });
    }, 1000);
    return () => clearInterval(tt);
  }, [upNext, onNextEp]);

  // ---------- controls ----------
  const togglePlay = useCallback(() => {
    const v = playbackBridge.getVideo();
    if (v.paused) v.play().catch(() => {});
    else v.pause();
  }, []);

  const seekBy = useCallback(
    (delta: number, rippleX?: number, forward?: boolean) => {
      const v = playbackBridge.getVideo();
      seek(v.currentTime + delta);
      if (rippleX !== undefined) {
        const id = Date.now() + Math.random();
        setRipples((r) => [...r, { id, x: rippleX, forward: !!forward }]);
        setTimeout(() => setRipples((r) => r.filter((x) => x.id !== id)), 600);
      }
    },
    [seek]
  );

  const cycleShader = useCallback(
    (dir: 1 | -1 | number) => {
      let next = typeof dir === "number" && dir >= 0 && dir <= 6 ? dir : ((shaderMode + dir + 7) % 7);
      updateSettings({ dsShaderMode: next });
      setShaderMode(next);
      showOsd(next === 0 ? "GLSL shaders cleared" : ANIME4K_MODES[next].label);
    },
    [shaderMode, updateSettings, showOsd]
  );

  const toggleDeband = useCallback(
    (on?: boolean) => {
      const next = on !== undefined ? on : !settings.dsDeband;
      updateSettings({ dsDeband: next });
      showOsd(next ? t.debandOn : t.debandOff);
    },
    [settings.dsDeband, updateSettings, showOsd, t]
  );

  const screenshot = useCallback(
    async (withUi = false) => {
      try {
        const canvas = canvasRef.current;
        const v = playbackBridge.getVideo();
        let out: HTMLCanvasElement | null = null;
        if (canvas && (settings.dsShaderMode > 0 || settings.dsDeband)) {
          out = canvas; // shader output
        } else {
          const c = document.createElement("canvas");
          c.width = v.videoWidth || 640;
          c.height = v.videoHeight || 360;
          c.getContext("2d")!.drawImage(v, 0, 0);
          out = c;
        }
        const url = out.toDataURL("image/png");
        const a = document.createElement("a");
        const stamp = formatSeconds(v.currentTime).replace(/[:\s]/g, "-");
        a.href = url;
        a.download = `${(media.title.english || media.title.romaji).slice(0, 60)} - EP${ep} - ${stamp}${withUi ? "-window" : ""}.png`;
        a.click();
        showOsd(t.screenshot);
      } catch {
        showToast("Screenshot failed");
      }
    },
    [media, ep, settings.dsShaderMode, settings.dsDeband, showOsd, showToast, t]
  );

  const frameStep = useCallback(
    (frames: number) => {
      const v = playbackBridge.getVideo();
      if (!v.paused) v.pause();
      seek(v.currentTime + frames / 30);
      showOsd(`${t.frameStep} ${frames > 0 ? "+" : ""}${frames}`);
    },
    [seek, showOsd, t]
  );

  // landscape fullscreen video scaling — Fit / Zoom / Fill (applies to the
  // shader canvas when Anime4K is on, to the video element otherwise)
  useEffect(() => {
    const fit = settings.videoFit === "zoom" ? "cover" : settings.videoFit === "fill" ? "fill" : "contain";
    const canvas = canvasRef.current;
    if (canvas) canvas.style.objectFit = fit;
    playbackBridge.getVideo().style.objectFit = fit;
  }, [settings.videoFit, fullscreen, settings.dsShaderMode, settings.dsDeband]);

  const toggleFullscreen = useCallback(() => {
    // iOS: hand the stream to the system player (the only fullscreen that
    // rotates to landscape on iPhone); everything else: CSS-native fullscreen
    const v = playbackBridge.getVideo();
    if (isFullscreenActive()) {
      exitIosVideoFullscreen(v);
    } else if (enterIosVideoFullscreen(v)) {
      setFullscreen(true);
      setControlsVisible(true);
      showOsd("Fullscreen");
      return;
    }
    const next = toggleFs(containerRef.current, () => showToast("Fullscreen is not available"));
    setFullscreen(next);
    // fullscreen must show the OSD/controls immediately (no empty black box)
    if (next) setControlsVisible(true);
    showOsd(next ? "Fullscreen" : "Windowed");
  }, [showToast, showOsd]);

  // fullscreen sync (see Player.tsx): the class is rendered from state —
  // imperative classList changes were being wiped by re-renders
  useEffect(() => subscribeFullscreen((active) => setFullscreen(active)), []);
  // iOS system-player exits sync back here
  useEffect(() => subscribeIosPresentation(playbackBridge.getVideo(), (fs) => setFullscreen(fs)), []);
  useEffect(() => () => ensureExited(), []);

  const enterMini = useCallback(() => {
    const v = playbackBridge.getVideo();
    openMini({
      mediaId: media.id,
      ep,
      title: media.title.english || media.title.romaji,
      cover: media.cover,
      url: source.url,
      type: source.type,
      position: v.currentTime,
      duration: v.duration || 0,
      playing: !v.paused,
      muted: v.muted,
    });
    router.push("/");
    showToast("Playing in miniplayer");
  }, [media, ep, source, openMini, router, showToast]);

  const pickQuality = (q: string, lvls: HlsLevel[], hls?: unknown) => {
    setQuality(q);
    if (hls && lvls.length) {
      const inst = hls as { currentLevel: number };
      if (q === "auto") inst.currentLevel = -1;
      else {
        const target = Number(q.replace("p", ""));
        const best = lvls.reduce((a, b) => (Math.abs(b.height - target) < Math.abs(a.height - target) ? b : a));
        inst.currentLevel = best.index;
      }
    }
  };

  const changeQuality = (q: string) => {
    const v = playbackBridge.getVideo();
    if (hlsInstance) {
      pickQuality(q, levels, hlsInstance);
    } else if (q !== "auto" && altSources.length) {
      const target = Number(q.replace("p", ""));
      const best = altSources.reduce((a, b) => {
        const ah = Number(a.quality.replace(/\D/g, "")) || 0;
        const bh = Number(b.quality.replace(/\D/g, "")) || 0;
        return Math.abs(bh - target) < Math.abs(ah - target) ? b : a;
      });
      const pos = v.currentTime;
      playbackBridge.src = best.url;
      playbackBridge.type = best.type;
      v.src = best.url;
      v.currentTime = pos;
      v.play().catch(() => {});
    }
    setMenu("none");
  };

  useEffect(() => {
    if (!hlsInstance) return;
    const t = setInterval(() => {
      setLevels(hlsInstance.levels?.map((l, i) => ({ height: l.height, index: i })) || []);
    }, 1500);
    return () => clearInterval(t);
  }, [hlsInstance]);

  // ---------- thumbfast-style seek preview ----------
  useEffect(() => {
    if (!settings.dsThumbnail) return;
    if (hoverTime === null && !scrubbing) {
      setThumbFrame(null);
      return;
    }
    const t = hoverTime ?? scrubPreview;
    if (source.type !== "mp4") return; // HLS previews fall back to the timecode
    let alive = true;
    const go = async () => {
      if (!previewRef.current) {
        const pv = document.createElement("video");
        pv.muted = true;
        pv.preload = "auto";
        pv.className = "hidden";
        previewRef.current = pv;
      }
      const pv = previewRef.current;
      if (!pv || Math.abs(pv.currentTime - t) < 0.5) return;
      pv.src = source.url;
      await new Promise<void>((res) => {
        const done = () => res();
        pv.addEventListener("seeked", done, { once: true });
        pv.currentTime = Math.max(0.1, t);
        setTimeout(done, 1200);
      });
      if (!alive) return;
      const c = document.createElement("canvas");
      c.width = 160;
      c.height = Math.round((160 / (pv.videoWidth || 16)) * (pv.videoHeight || 9));
      c.getContext("2d")?.drawImage(pv, 0, 0, c.width, c.height);
      setThumbFrame(c.toDataURL("image/jpeg", 0.6));
    };
    go();
    return () => {
      alive = false;
    };
  }, [hoverTime, scrubbing, scrubPreview, source.url, source.type, settings.dsThumbnail]);

  // ---------- mpv keyboard bindings (input.conf) ----------
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const tag = (e.target as HTMLElement)?.tagName;
      if (tag === "INPUT" || tag === "TEXTAREA") return;
      const v = playbackBridge.getVideo();
      const k = e.key;
      if (e.ctrlKey && (k === "1" || k === "2" || k === "3")) {
        e.preventDefault();
        showOsd("AnimeJaNai V" + k + ": ONNX engine needs the desktop mpv build — Anime4K WebGL is active");
        return;
      }
      if (e.shiftKey && (k === "!" || k === "@" || k === "#")) {
        e.preventDefault();
        showOsd("AnimeJaNai V3: ONNX engine needs the desktop mpv build — Anime4K WebGL is active");
        return;
      }
      if (e.ctrlKey && k === "0") {
        e.preventDefault();
        cycleShader(0);
        return;
      }
      if (!e.ctrlKey && !e.shiftKey && /^[0-6]$/.test(k)) {
        e.preventDefault();
        cycleShader(Number(k));
        return;
      }
      switch (k) {
        case " ":
        case "Enter":
          if (k === "Enter" && !e.ctrlKey) {
            e.preventDefault();
            toggleFullscreen();
            break;
          }
          e.preventDefault();
          togglePlay();
          break;
        case "ArrowRight":
          e.preventDefault();
          if (e.ctrlKey) seekBy(300);
          else if (e.shiftKey) setPan((p) => ({ ...p, x: p.x + 0.01 }));
          else seekBy(5);
          break;
        case "ArrowLeft":
          e.preventDefault();
          if (e.ctrlKey) seekBy(-300);
          else if (e.shiftKey) setPan((p) => ({ ...p, x: p.x - 0.01 }));
          else seekBy(-5);
          break;
        case "ArrowUp":
          e.preventDefault();
          if (e.shiftKey) setPan((p) => ({ ...p, y: p.y - 0.01 }));
          else if (e.ctrlKey) seekBy(60);
          else {
            v.volume = Math.min(1, v.volume + 0.05);
            showOsd(`Volume ${Math.round(v.volume * 100)}`);
          }
          break;
        case "ArrowDown":
          e.preventDefault();
          if (e.shiftKey) setPan((p) => ({ ...p, y: p.y + 0.01 }));
          else if (e.ctrlKey) seekBy(-60);
          else {
            v.volume = Math.max(0, v.volume - 0.05);
            showOsd(`Volume ${Math.round(v.volume * 100)}`);
          }
          break;
        case "+":
        case "=":
          setZoom((z) => Math.min(3, z + 0.1));
          showOsd(`Zoom ${(zoom + 0.1).toFixed(1)}x`);
          break;
        case "-":
          setZoom((z) => Math.max(1, z - 0.1));
          showOsd(`Zoom ${(zoom - 0.1).toFixed(1)}x`);
          break;
        case "0":
          break;
        case "f":
        case "F11":
          toggleFullscreen();
          break;
        case "m":
          v.muted = !v.muted;
          showOsd(v.muted ? "Mute" : "Unmute");
          break;
        case "s":
          if (e.ctrlKey) screenshot(true);
          else screenshot(false);
          break;
        case "d":
          showOsd(`Deinterlace ${t.notAvailable}`);
          break;
        case "a":
          setMenu((m) => (m === "audio" ? "none" : "audio"));
          break;
        case "j":
          cycleSub();
          break;
        case "z":
          setSubDelay((d) => {
            const n = Math.round((d - 0.1) * 10) / 10;
            showOsd(`Sub delay ${n}s`);
            return n;
          });
          break;
        case "Z":
          setSubDelay((d) => {
            const n = Math.round((d + 0.1) * 10) / 10;
            showOsd(`Sub delay ${n}s`);
            return n;
          });
          break;
        case "b":
          toggleDeband(true);
          break;
        case "B":
          toggleDeband(false);
          break;
        case "r":
          setSubPos((p) => Math.min(100, p + 1));
          break;
        case "R":
          setSubPos((p) => Math.max(0, p - 1));
          break;
        case "x":
          setSubScale((s) => Math.max(50, s - 10));
          break;
        case "X":
          setSubScale((s) => Math.min(200, s + 10));
          break;
        case ",":
          frameStep(-1);
          break;
        case ".":
          frameStep(1);
          break;
        case "A":
          cycleAspect();
          break;
        case "C":
          setMenu((m) => (m === "root" ? "none" : "root"));
          break;
        case "i":
          setInfoOpen((o) => !o);
          break;
        case "Escape":
          setMenu("none");
          setInfoOpen(false);
          break;
      }
      setControlsVisible(true);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [togglePlay, seekBy, toggleFullscreen, enterMini, onNextEp, cycleShader, toggleDeband, screenshot, frameStep, zoom, showOsd, t]);

  const cycleSub = () => {
    const v = playbackBridge.getVideo();
    const tracks = Array.from(v.textTracks);
    if (!tracks.length) {
      showOsd("No subtitle tracks");
      return;
    }
    const showing = tracks.findIndex((tr) => tr.mode === "showing");
    const next = (showing + 1) % (tracks.length + 1);
    tracks.forEach((tr, i) => {
      tr.mode = i === next ? "showing" : "disabled";
    });
    showOsd(next === tracks.length ? "Subtitles off" : `Subtitle: ${tracks[next].label || tracks[next].language || next + 1}`);
  };

  const cycleAspect = () => {
    const i = ASPECTS.indexOf(aspect);
    const next = ASPECTS[(i + 1) % ASPECTS.length];
    setAspect(next);
    showOsd(`${t.aspect}: ${next}`);
  };

  // auto-hide
  useEffect(() => {
    if (!playing || scrubbing || menu !== "none" || upNext || infoOpen) {
      setControlsVisible(true);
      return;
    }
    const t = setTimeout(() => setControlsVisible(false), settings.dsCursorAutohide ? 1500 : 3000);
    return () => clearTimeout(t);
    // `time` deliberately excluded — timeupdate resets the timer 4x/s and
    // controls would never auto-hide
  }, [playing, scrubbing, menu, upNext, infoOpen, settings.dsCursorAutohide]);

  // fullscreen listener (native API path + CSS fallback path)
  useEffect(() => {
    const sync = () => setFullscreen(isFullscreenActive(containerRef.current));
    const onFs = () => sync();
    document.addEventListener("fullscreenchange", onFs);
    const mo = new MutationObserver(sync);
    if (containerRef.current) mo.observe(containerRef.current, { attributes: true, attributeFilter: ["class"] });
    return () => {
      document.removeEventListener("fullscreenchange", onFs);
      mo.disconnect();
    };
  }, []);

  // ---------- touch controls (tap = controls, double-tap = ±10s, hold = 2x,
  // edge drag = volume/brightness). Missing before: on touch devices tapping
  // the video did NOTHING once the controls auto-hid — no way back. ----------
  const onPointerDown = (e: React.PointerEvent) => {
    if (menu !== "none") {
      setMenu("none");
      return;
    }
    heldRef.current = false;
    swipeRef.current = { x: e.clientX, y: e.clientY, t: Date.now() };
    // holds only start on the video surface — never on a control button
    const onButton = !!(e.target as HTMLElement).closest("button, input, [data-player-ui]");
    if (!onButton) {
      holdTimer.current = setTimeout(() => {
        heldRef.current = true;
        const v = playbackBridge.getVideo();
        if (settings.holdAction === "pause") {
          if (!v.paused) {
            v.pause();
            setControlsVisible(true);
          }
        } else if (settings.holdAction === "seek") {
          // ytkace hold-to-seek (repeating step ticks)
          const rect = containerRef.current?.getBoundingClientRect();
          const x = rect ? e.clientX - rect.left : 0;
          const side: "back" | "fwd" = x < (rect ? rect.width / 2 : window.innerWidth / 2) ? "back" : "fwd";
          holdSeekSide.current = side;
          timeAtHold.current = v.currentTime;
          setHoldSeekHud(side);
          setControlsVisible(true);
          const step = Math.max(1, settings.holdSeekSeconds || 10) * (side === "back" ? -1 : 1);
          const tick = () => {
            const vv = playbackBridge.getVideo();
            const target = Math.max(0, Math.min((timeAtHold.current += step), (vv.duration || 0) - 0.5));
            vv.currentTime = target;
          };
          tick();
          holdSeekInterval.current = setInterval(tick, 400);
        } else if (!v.paused) {
          v.playbackRate = Math.max(0.25, Math.min(5, settings.holdSpeedRate || 2));
          setHolding2x(true);
          setControlsVisible(true);
        }
      }, 500);
    }
    // arm swipe-to-seek (touch only, bare surface, above the bottom 25%)
    if (settings.swipeSeek && e.pointerType !== "mouse" && !onButton) {
      const rect = containerRef.current?.getBoundingClientRect();
      if (rect) {
        const yFromBottom = rect.bottom - e.clientY;
        if (yFromBottom > rect.height * 0.25) {
          hseekRef.current = { x0: e.clientX, t0: playbackBridge.getVideo().currentTime, active: false };
        }
      }
    }
    if (settings.volBrightGestures && e.pointerType !== "mouse") {
      const rect = containerRef.current?.getBoundingClientRect();
      if (rect) {
        const x = e.clientX - rect.left;
        const zone = Math.max(0.05, Math.min(0.5, settings.edgeZone || 0.3));
        if (x < rect.width * zone || x > rect.width * (1 - zone)) {
          vertRef.current = {
            y: e.clientY,
            side: x < rect.width * zone ? "left" : "right",
            vol: playbackBridge.getVideo().volume,
            bright: dragBright ?? 100,
          };
        }
      }
    }
  };

  const onPointerMove = (e: React.PointerEvent) => {
    if (e.pointerType !== "mouse" && vertRef.current && settings.volBrightGestures) {
      const rect = containerRef.current?.getBoundingClientRect();
      if (rect) {
        const dy = (vertRef.current.y - e.clientY) / rect.height;
        if (vertRef.current.side === "right") {
          const base = vertRef.current.vol;
          let next = Math.max(0, Math.min(1, base + dy * 1.5));
          if (settings.volumeBoost && dy > 0.55) next = Math.min(2, base + dy * 2.4);
          const v = playbackBridge.getVideo();
          v.volume = Math.min(1, next);
          v.muted = false;
        } else {
          setDragBright(Math.max(20, Math.min(100, vertRef.current.bright + dy * 120)));
        }
      }
      return;
    }
    // swipe-to-seek live HUD (horizontal dominant only)
    const hs = hseekRef.current;
    if (hs && settings.swipeSeek && e.pointerType !== "mouse") {
      const dx = e.clientX - hs.x0;
      if (!hs.active && Math.abs(dx) > 14) hs.active = true;
      if (hs.active) {
        const w = containerRef.current?.clientWidth || window.innerWidth;
        const v = playbackBridge.getVideo();
        const range = settings.seekRange > 0 ? settings.seekRange : Math.max(30, v.duration || 0);
        const target = Math.max(0, Math.min(hs.t0 + (dx / Math.max(200, w)) * range, (v.duration || range) - 0.5));
        setSwipeSeekHud({ delta: target - hs.t0, target });
      }
    }
    if (e.pointerType === "mouse") setControlsVisible(true);
  };

  const onPointerUp = (e: React.PointerEvent) => {
    vertRef.current = null;
    if (holdTimer.current) clearTimeout(holdTimer.current);
    if (holdSeekInterval.current) {
      clearInterval(holdSeekInterval.current);
      holdSeekInterval.current = null;
    }
    if (heldRef.current) {
      heldRef.current = false;
      const v = playbackBridge.getVideo();
      if (settings.holdAction === "seek") {
        setHoldSeekHud(null);
        return;
      }
      v.playbackRate = speed;
      setHolding2x(false);
      return;
    }
    // commit swipe-to-seek
    const hs2 = hseekRef.current;
    hseekRef.current = null;
    if (hs2 && hs2.active) {
      setSwipeSeekHud((hud) => {
        if (hud) {
          const v = playbackBridge.getVideo();
          v.currentTime = hud.target;
        }
        return null;
      });
      return;
    }
    setSwipeSeekHud(null);
    if (dragBright !== null) {
      setDragBright(null);
      return;
    }
    // pointerup over a control button must never toggle the controls
    if ((e.target as HTMLElement).closest("button, input, [data-player-ui]")) return;
    // SWIPE DOWN exits fullscreen (YouTube parity)
    const sw = swipeRef.current;
    swipeRef.current = null;
    if (sw && e.pointerType !== "mouse") {
      const dy = e.clientY - sw.y;
      const dx = e.clientX - sw.x;
      const dt = Date.now() - sw.t;
      if (fullscreen && dy > 70 && Math.abs(dy) > Math.abs(dx) * 1.2 && dt < 700) {
        toggleFullscreen();
        return;
      }
    }
    const rect = containerRef.current?.getBoundingClientRect();
    if (!rect) return;
    const x = e.clientX - rect.left;
    const zone = x < rect.width * 0.35 ? "left" : x > rect.width * 0.65 ? "right" : "center";
    const now = Date.now();
    const last = tapRef.current;
    const isDouble = last && now - last.t < 300 && Math.abs(x - last.x) < rect.width * 0.3;
    if (isDouble) {
      tapRef.current = null;
      if (clickTimer.current) {
        clearTimeout(clickTimer.current);
        clickTimer.current = null;
      }
      if (settings.doubleTapSkip && zone !== "center") {
        const dtAmt = Math.max(5, Math.min(60, settings.doubleTapSeconds || 10));
        if (zone === "left") seekBy(-dtAmt, rect.width * 0.25, false);
        else seekBy(dtAmt, rect.width * 0.75, true);
        return;
      }
      if (zone === "center") {
        togglePlay();
        return;
      }
      seekBy(zone === "left" ? -10 : 10, zone === "left" ? rect.width * 0.25 : rect.width * 0.75, zone === "right");
      return;
    }
    tapRef.current = { t: now, x };
    // INSTANT toggle on the first tap — the old 280ms timer raced the
    // pointerleave that Android fires right after pointerup and the tap
    // looked dead (controls never came back)
    if (e.pointerType === "mouse") {
      togglePlay();
    } else {
      setControlsVisible((vis) => !vis);
    }
  };

  // seek bar
  const barRatio = (e: React.PointerEvent | React.MouseEvent) => {
    const rect = barRef.current?.getBoundingClientRect();
    if (!rect) return 0;
    return Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
  };
  const onBarDown = (e: React.PointerEvent) => {
    e.stopPropagation();
    setScrubbing(true);
    const r = barRatio(e);
    setScrubPreview(r * (duration || 0));
    try {
      (e.target as HTMLElement).setPointerCapture?.(e.pointerId);
    } catch {
      /* WebView-safe: implicit touch capture already keeps the stream */
    }
  };
  const onBarMove = (e: React.PointerEvent) => {
    const r = barRatio(e);
    if (scrubbing) setScrubPreview(r * (duration || 0));
    setHoverTime(r * (duration || 0));
  };
  const onBarUp = (e: React.PointerEvent) => {
    if (!scrubbing) return;
    const r = barRatio(e);
    seek(r * (duration || 0));
    setScrubbing(false);
  };

  // vertical drag gestures — vertRef lives with the touch-control state above
  const shownTime = scrubbing ? scrubPreview : time;
  const VolIcon = muted || volume === 0 ? VolumeX : volume < 0.5 ? Volume1 : Volume2;
  const activeServer = servers.find((s) => s.id === serverId) || null;
  const compact = settings.dsCompactMode;
  const aspectStyle = undefined;

  const qualityOptions = () => {
    if (hlsInstance && levels.length) {
      const h = Array.from(new Set(levels.map((l) => `${l.height}p`))).sort((a, b) => Number(b.replace("p", "")) - Number(a.replace("p", "")));
      return ["auto", ...h];
    }
    if (altSources.length) {
      const qs = altSources.map((s) => s.quality.replace("p", "")).filter((x) => x !== "auto");
      return ["auto", ...Array.from(new Set(qs.sort((a, b) => Number(b) - Number(a))).values()).map((x) => `${x}p`)];
    }
    return ["auto"];
  };

  return (
    <div
      ref={containerRef}
      className={`group/player relative w-full select-none overflow-hidden bg-black ${fullscreen ? "player-cssfs rounded-none" : theater ? "h-full rounded-none" : "aspect-video rounded-xl"}`}
      onPointerDown={onPointerDown}
      onPointerUp={onPointerUp}
      onPointerCancel={() => {
        // pointercancel (WebView scroll/zoom takeover): reset hold/2x
        // artifacts only — never toggle the controls
        if (holdTimer.current) clearTimeout(holdTimer.current);
        if (heldRef.current) {
          heldRef.current = false;
          playbackBridge.getVideo().playbackRate = speedRef.current;
          setHolding2x(false);
        }
        vertRef.current = null;
        if (dragBright !== null) setDragBright(null);
      }}
      onPointerMove={onPointerMove}
      onPointerLeave={(e) => {
        setHoverTime(null);
        vertRef.current = null;
        // mouse only — touch fires pointerleave right after pointerup and
        // used to hide the controls the tap had just brought back
        if (e.pointerType === "mouse" && menu === "none" && !upNext && !infoOpen) setControlsVisible(false);
      }}
      onPointerEnter={() => setControlsVisible(true)}
      onTouchStart={(e) => {
        // ytkace: two-finger tap = play/pause
        if (settings.twoFingerTap && e.touches.length === 2 && !(e.target as HTMLElement).closest("button, input, [data-player-ui]")) {
          e.preventDefault();
          tapRef.current = null;
          togglePlay();
        }
      }}
      style={{ cursor: controlsVisible ? "default" : "none", touchAction: "none" }}
    >
      {/* hidden video + shader canvas overlay */}
      <canvas
        ref={canvasRef}
        className={`pointer-events-none absolute inset-0 z-0 h-full w-full ${settings.dsShaderMode > 0 || settings.dsDeband ? "" : "hidden"}`}
      />

      {/* swipe-to-seek HUD (ytkace parity) */}
      {swipeSeekHud && (
        <div className="pointer-events-none absolute inset-0 z-10 flex items-center justify-center">
          <div className="flex flex-col items-center gap-1.5 rounded-2xl bg-black/75 px-5 py-3 text-white">
            <span className="text-2xl font-bold tabular-nums">
              {swipeSeekHud.delta >= 0 ? "+" : "−"}
              {Math.abs(Math.round(swipeSeekHud.delta))}s
            </span>
            <span className="text-xs tabular-nums text-white/80">
              {Math.floor(swipeSeekHud.target / 60)}:{String(Math.floor(swipeSeekHud.target % 60)).padStart(2, "0")}
            </span>
          </div>
        </div>
      )}

      {/* hold-to-seek indicator (ytkace parity) */}
      {holdSeekHud && (
        <div className="pointer-events-none absolute inset-0 z-10 flex items-center justify-center">
          <div className="flex h-28 w-28 flex-col items-center justify-center gap-1 rounded-full bg-black/70 text-white">
            {holdSeekHud === "fwd" ? <ChevronRight size={30} className="dt-bounce" /> : <ChevronLeft size={30} className="dt-bounce" />}
            <span className="text-sm font-semibold tabular-nums">
              {holdSeekHud === "fwd" ? "+" : "−"}
              {settings.holdSeekSeconds || 10}s
            </span>
          </div>
        </div>
      )}

      {/* double-tap ripples */}
      {ripples.map((r) => (
        <div
          key={r.id}
          className="pointer-events-none absolute top-1/2 z-10 flex h-24 w-24 -translate-y-1/2 items-center justify-center rounded-full bg-black/60 text-white"
          style={{ left: r.forward ? undefined : "calc(25% - 48px)", right: r.forward ? "calc(25% - 48px)" : undefined }}
        >
          <div className="dt-ripple absolute inset-0 rounded-full bg-white/20" />
          <div className="relative flex flex-col items-center gap-1">
            {r.forward ? <ChevronRight size={26} className="dt-bounce" /> : <ChevronLeft size={26} className="dt-bounce" />}
            <span className="text-xs font-medium">
              {r.forward ? "+" : "−"}
              {Math.max(5, Math.min(60, settings.doubleTapSeconds || 10))}s
            </span>
          </div>
        </div>
      ))}

      {dragBright !== null && (
        <div className="pointer-events-none absolute inset-0 z-10 bg-black" style={{ opacity: 1 - dragBright / 100 }}>
          <span className="absolute left-1/2 top-1/2 -translate-x-1/2 -translate-y-1/2 rounded-full bg-black/70 px-3 py-1.5 text-sm text-white">
            Brightness {Math.round(dragBright)}%
          </span>
        </div>
      )}

      {/* 2x indicator */}
      {holding2x && (
        <div className="pointer-events-none absolute left-1/2 top-16 z-20 -translate-x-1/2 rounded-full bg-black/70 px-3 py-1.5 text-sm font-medium text-white">
          2x speed <ChevronRight size={14} className="inline" />
        </div>
      )}

      {/* OSD message (mpv show-text) */}
      {osd && (
        <div className="pointer-events-none absolute left-1/2 top-1/2 z-40 -translate-x-1/2 -translate-y-1/2 rounded-lg bg-black/75 px-4 py-2 text-center text-sm font-medium text-white">
          {osd.msg}
        </div>
      )}

      {/* info panel (i) */}
      {infoOpen && (
        <div className="absolute right-3 top-12 z-40 rounded-lg bg-black/80 px-3 py-2 font-mono text-[11px] leading-relaxed text-white/90">
          <div>Desuka MPV · mpv engine (web)</div>
          <div>video: {playbackBridge.getVideo().videoWidth || "?"}x{playbackBridge.getVideo().videoHeight || "?"}</div>
          <div>decoder: {settings.dsShaderMode > 0 || settings.dsDeband ? "webgl2+anime4k" : "browser (hw)"}</div>
          <div>fps target: 60 · drops: {(() => { try { return playbackBridge.getVideo().getVideoPlaybackQuality?.().droppedVideoFrames ?? 0; } catch { return 0; } })()}</div>
          <div>speed: {speed}x · vol: {Math.round(volume * 100)}</div>
          <div>shaders: {ANIME4K_MODES[shaderMode]?.label}{settings.dsDeband ? " + deband" : ""}</div>
          <div>zoom: {zoom.toFixed(1)}x · pan: {pan.x.toFixed(2)}/{pan.y.toFixed(2)}</div>
          <div>sub: delay {subDelay}s · {subScale}% · pos {subPos}%</div>
        </div>
      )}

      {/* buffering spinner */}
      {buffering && playing && (
        <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
          <div className="spin-slow h-12 w-12 rounded-full border-4 border-white/25 border-t-white" />
        </div>
      )}

      {/* up-next overlay */}
      {upNext && (
        <div className="absolute inset-0 z-20 flex flex-col items-center justify-center gap-4 bg-black/70 text-white">
          <p className="text-sm text-white/80">Up next in {countdown}s</p>
          <button onClick={onNextEp} className="flex h-12 w-12 items-center justify-center rounded-full bg-white text-black">
            <SkipForward size={22} />
          </button>
          <button onClick={() => { setUpNext(false); playbackBridge.getVideo().play().catch(() => {}); }} className="rounded-full bg-white/15 px-4 py-1.5 text-sm hover:bg-white/25">
            Cancel
          </button>
        </div>
      )}

      {/* modernx top bar */}
      <div className={`pointer-events-none absolute inset-x-0 top-0 z-20 bg-gradient-to-b from-black/70 to-transparent px-4 pb-8 pt-3 transition-opacity duration-200 ${controlsVisible ? "opacity-100" : "opacity-0"}`}>
        <p className="truncate text-[17px] font-medium text-white">
          {(media.title.english || media.title.romaji).slice(0, 80)} — EP{ep}
          {totalEps ? `/${totalEps}` : ""}
        </p>
        <p className="mt-0.5 truncate text-xs text-white/70">
          {activeServer ? `${activeServer.group} · ${activeServer.label}` : "Auto server"}{serversLoading ? " · resolving more servers…" : ""}
        </p>
      </div>

      {/* SponsorBlock-style skip pill */}
      {controlsVisible && intro && time >= intro.start - 1 && time < intro.end - 1 && (
        <button
          onClick={(e) => {
            e.stopPropagation();
            playbackBridge.getVideo().currentTime = intro.end;
          }}
          className="absolute bottom-24 right-4 z-40 rounded-lg bg-black/80 px-4 py-2.5 text-sm font-medium text-white ring-1 ring-white/20 active:scale-95"
        >
          Skip Intro »
        </button>
      )}
      {controlsVisible && outro && time >= outro.start - 1 && time < outro.end - 1 && ep < totalEps && (
        <button
          onClick={(e) => {
            e.stopPropagation();
            playbackBridge.getVideo().currentTime = outro.end;
          }}
          className="absolute bottom-24 right-4 z-40 rounded-lg bg-black/80 px-4 py-2.5 text-sm font-medium text-white ring-1 ring-white/20 active:scale-95"
        >
          Skip Outro »
        </button>
      )}

      {/* seek bar + modernx control bar */}
      <div
        className={`absolute inset-x-0 bottom-0 z-30 bg-gradient-to-t from-black/80 via-black/30 to-transparent px-2 pb-1 pt-8 transition-opacity duration-200 ${controlsVisible ? "opacity-100" : "pointer-events-none opacity-0"}`}
        onPointerDown={(e) => e.stopPropagation()}
        onPointerUp={(e) => e.stopPropagation()}
      >
        <div
          ref={barRef}
          className="group/seek relative mx-2 flex h-6 cursor-pointer items-center"
          onPointerDown={onBarDown}
          onPointerMove={onBarMove}
          onPointerUp={onBarUp}
          onPointerLeave={() => {
            setHoverTime(null);
            setThumbFrame(null);
          }}
        >
          {/* thumbfast preview */}
          {settings.dsThumbnail && (hoverTime !== null || scrubbing) && (thumbFrame || source.type !== "mp4") && (
            <div
              className="pointer-events-none absolute bottom-6 z-20 -translate-x-1/2 overflow-hidden rounded border-2 border-black/80 bg-black shadow-lg"
              style={{ left: `${((hoverTime ?? scrubPreview) / (duration || 1)) * 100}%` }}
            >
              {thumbFrame ? (
                // eslint-disable-next-line @next/next/no-img-element
                <img src={thumbFrame} alt="" className="h-[90px] w-[160px] object-cover" />
              ) : (
                <div className="flex h-[90px] w-[160px] items-center justify-center text-xs text-white/70">{formatSeconds(hoverTime ?? scrubPreview)}</div>
              )}
            </div>
          )}
          <div className={`relative w-full rounded-full transition-all ${scrubbing || hoverTime !== null ? "h-[5px]" : "h-[3px]"}`}>
            <div className="absolute inset-0 rounded-full bg-white/30" />
            <div className="absolute inset-y-0 left-0 rounded-full bg-white/50" style={{ width: `${(buffered / (duration || 1)) * 100}%` }} />
            {/* SponsorBlock-style OP/ED markers */}
            {intro && duration > 0 && (
              <div className="absolute inset-y-0 rounded-full bg-yellow-400/70" style={{ left: `${(intro.start / duration) * 100}%`, width: `${Math.max(0.6, ((intro.end - intro.start) / duration) * 100)}%` }} />
            )}
            {outro && duration > 0 && (
              <div className="absolute inset-y-0 rounded-full bg-blue-400/70" style={{ left: `${(outro.start / duration) * 100}%`, width: `${Math.max(0.6, ((outro.end - outro.start) / duration) * 100)}%` }} />
            )}
            <div className="absolute inset-y-0 left-0 rounded-full bg-brand" style={{ width: `${(shownTime / (duration || 1)) * 100}%` }} />
            <div
              className={`absolute top-1/2 h-[13px] w-[13px] -translate-x-1/2 -translate-y-1/2 rounded-full bg-brand transition-transform ${scrubbing || hoverTime !== null ? "scale-100" : "scale-0"}`}
              style={{ left: `${(shownTime / (duration || 1)) * 100}%` }}
            />
          </div>
        </div>

        <div className={`flex items-center gap-0.5 px-1 pb-1 text-white ${compact ? "text-[15px]" : ""}`}>
          <button {...tapProps(togglePlay)} className="rounded-full p-2 hover:bg-white/10" aria-label={playing ? "Pause" : "Play"}>
            {playing ? <Pause size={compact ? 19 : 22} fill="currentColor" /> : <Play size={compact ? 19 : 22} fill="currentColor" />}
          </button>
          <button {...tapProps(onPrevEp)} className="rounded-full p-2 hover:bg-white/10" aria-label="Previous episode">
            <RotateCcw size={18} />
          </button>
          <button {...tapProps(onNextEp)} className="rounded-full p-2 hover:bg-white/10" aria-label="Next episode">
            <SkipForward size={18} />
          </button>
          <div className="group/vol relative flex items-center">
            <button
              {...tapProps(() => {
                const v = playbackBridge.getVideo();
                v.muted = !v.muted;
              })}
              className="rounded-full p-2 hover:bg-white/10"
              aria-label="Mute (m)"
            >
              <VolIcon size={19} />
            </button>
            {/* modernx vertical volume bar */}
            <div className={`absolute bottom-11 left-1/2 -translate-x-1/2 ${settings.dsVolumeBar === "vertical" ? "" : "hidden"} hidden group-hover/vol:block`}>
              <input
                type="range"
                className="h-24 accent-white"
                style={{ writingMode: "vertical-lr", direction: "rtl" }}
                min={0}
                max={1}
                step={0.05}
                value={muted ? 0 : volume}
                onChange={(e) => {
                  const v = playbackBridge.getVideo();
                  v.volume = Number(e.target.value);
                  v.muted = Number(e.target.value) === 0;
                }}
                aria-label="Volume"
              />
            </div>
            <input
              type="range"
              className={`${settings.dsVolumeBar === "horizontal" ? "w-16" : "w-0 opacity-0 transition-all duration-200 group-hover/vol:mr-2 group-hover/vol:w-16 group-hover/vol:opacity-100"}`}
              min={0}
              max={1}
              step={0.05}
              value={muted ? 0 : volume}
              onChange={(e) => {
                const v = playbackBridge.getVideo();
                v.volume = Number(e.target.value);
                v.muted = Number(e.target.value) === 0;
              }}
              aria-label="Volume"
            />
          </div>
          <span className="ml-1 whitespace-nowrap text-[13px] font-medium tabular-nums text-white/90">
            {formatSeconds(shownTime)} / {formatSeconds(duration)}
          </span>
          <div className="flex-1" />
          {/* landscape fullscreen Fit/Zoom/Fill segmented control */}
          {fullscreen && (
            <div
              className="mr-1 flex items-center rounded-full bg-white/10 p-0.5 text-[11px] font-semibold"
              data-player-ui
              onPointerDown={(e) => e.stopPropagation()}
              onPointerUp={(e) => e.stopPropagation()}
            >
              {(["fit", "zoom", "fill"] as const).map((m) => (
                <button
                  key={m}
                  onClick={(e) => {
                    e.stopPropagation();
                    updateSettings({ videoFit: m });
                    showOsd(`Video: ${m}`);
                  }}
                  className={`rounded-full px-2.5 py-1 capitalize transition ${settings.videoFit === m ? "bg-white text-black" : "text-white/85 hover:text-white"}`}
                  aria-label={`${m} video scaling`}
                >
                  {m}
                </button>
              ))}
            </div>
          )}
          {settings.dsShowShaderButton && (
            <button
              {...tapProps(() => cycleShader(1))}
              className={`rounded-full p-2 hover:bg-white/10 ${shaderMode > 0 || settings.dsDeband ? "text-brand" : ""}`}
              aria-label="Cycle Anime4K shaders (1-6)"
              title={`Shaders: ${ANIME4K_MODES[shaderMode]?.label}`}
            >
              <Sparkles size={19} />
            </button>
          )}
          {settings.dsShowSubEditButton && (
            <button
              {...tapProps(() => setMenu((m) => (m === "subs" ? "none" : "subs")))}
              className="rounded-full p-2 hover:bg-white/10"
              aria-label="Subtitle editor (quick_subtitle_edit)"
            >
              <Subtitles size={19} />
            </button>
          )}
          {settings.dsShowScreenshotButton && (
            <button {...tapProps(() => screenshot(false))} className="rounded-full p-2 hover:bg-white/10" aria-label="Screenshot (s)">
              <Camera size={19} />
            </button>
          )}
          {settings.dsShowInfoButton && (
            <button {...tapProps(() => setInfoOpen((o) => !o))} className={`rounded-full p-2 hover:bg-white/10 ${infoOpen ? "text-brand" : ""}`} aria-label="Video info (i)">
              <Info size={19} />
            </button>
          )}
          <button {...tapProps(enterMini)} className="rounded-full p-2 hover:bg-white/10" aria-label="Miniplayer">
            <PictureInPicture2 size={19} />
          </button>
          <div className="relative">
            <button
              {...tapProps(() => setMenu((m) => (m === "none" ? "root" : "none")))}
              className={`rounded-full p-2 hover:bg-white/10 ${menu !== "none" && menu !== "root" ? "bg-white/10" : ""}`}
              aria-label="Settings (C)"
            >
              <Settings size={19} />
            </button>
            {menu !== "none" && (
              <div
                className="pop-in absolute bottom-12 right-0 max-h-[60vh] w-60 overflow-y-auto rounded-lg py-2 text-sm text-white"
                style={{ background: "rgba(20,20,20,0.96)", touchAction: "pan-y" }}
                onPointerDown={(e) => e.stopPropagation()}
                onPointerUp={(e) => e.stopPropagation()}
              >
                {menu === "root" && (
                  <>
                    {servers.length > 0 && onPickServer && (
                      <MenuRow icon={<Antenna size={18} />} label={t.servers} value={activeServer ? activeServer.label : "Auto"} onClick={() => setMenu("servers")} />
                    )}
                    {onAudioPick && (
                      <MenuRow
                        icon={<Volume2 size={18} />}
                        label="Audio track"
                        value={settings.audioLang === "dub" ? "Dub" : settings.audioLang === "hardsub" ? "Hardsub" : "Sub"}
                        onClick={() => setMenu("audiolang")}
                      />
                    )}
                    <MenuRow icon={<Gauge size={18} />} label={t.speed} value={speed === 1 ? "Normal" : `${speed}x`} onClick={() => setMenu("speed")} />
                    <MenuRow icon={<Settings size={18} />} label={t.quality} value={quality === "auto" ? "Auto" : quality} onClick={() => setMenu("quality")} />
                    <MenuRow icon={<ListVideo size={18} />} label="Queue" value={`EP ${ep}${ep < totalEps ? `–${Math.min(totalEps, ep + 9)}` : ""}`} onClick={() => setMenu("queue")} />
                    <MenuRow
                      icon={<Repeat size={18} />}
                      label="Loop episode"
                      value={loop ? "On" : "Off"}
                      onClick={() => {
                        setLoop((l) => !l);
                        showToast(loop ? "Loop off" : "Looping this episode");
                      }}
                    />
                    <MenuRow icon={<Sparkles size={18} />} label={t.shaders} value={ANIME4K_MODES[shaderMode]?.label.replace("Anime4K: ", "")} onClick={() => setMenu("ajn")} />
                    <MenuRow icon={<RotateCw size={18} />} label={t.aspect} value={aspect} onClick={() => { cycleAspect(); setMenu("none"); }} />
                    <MenuRow icon={<RotateCw size={18} />} label={t.rotate} value={`${rotation}°`} onClick={() => { setRotation((r) => (r + 90) % 360); setMenu("none"); }} />
                    <MenuRow icon={<ChevronRight size={18} />} label={t.zoom} value={`${zoom.toFixed(1)}x`} onClick={() => { setZoom((z) => Math.min(3, z + 0.1)); setMenu("none"); }} />
                    <MenuRow icon={<RotateCcw size={18} />} label={t.reset} onClick={() => { setZoom(1); setPan({ x: 0, y: 0 }); setRotation(0); setAspect("auto"); showOsd(t.reset); setMenu("none"); }} />
                  </>
                )}
                {menu === "audiolang" && (
                  <>
                    <MenuHeader icon={<ChevronLeft size={18} />} label="Audio track" onBack={() => setMenu("root")} />
                    <MenuItem
                      selected={settings.audioLang !== "dub" && settings.audioLang !== "hardsub"}
                      label="Sub (Japanese)"
                      onClick={() => {
                        onAudioPick?.("sub");
                        setMenu("none");
                      }}
                    />
                    <MenuItem
                      selected={settings.audioLang === "hardsub"}
                      label="Hardsub (Japanese)"
                      onClick={() => {
                        onAudioPick?.("hardsub");
                        setMenu("none");
                      }}
                    />
                    <MenuItem
                      selected={settings.audioLang === "dub"}
                      label="Dub (English)"
                      onClick={() => {
                        onAudioPick?.("dub");
                        setMenu("none");
                      }}
                    />
                    <p className="px-4 pt-1 text-[11px] leading-snug text-white/50">Switching re-resolves servers in the chosen lane.</p>
                  </>
                )}
                {menu === "ajn" && (
                  <>
                    <MenuHeader icon={<ChevronLeft size={18} />} label={t.shaders} onBack={() => setMenu("root")} />
                    {Object.entries(ANIME4K_MODES).map(([v, m]) => (
                      <MenuItem key={v} selected={shaderMode === Number(v)} label={m.label} onClick={() => { cycleShader(Number(v)); setMenu("none"); }} />
                    ))}
                    <MenuItem selected={false} label="AnimeJaNai V2/V3 (ONNX)" onClick={() => { showOsd("AnimeJaNai ONNX: desktop-build only — Anime4K WebGL active"); setMenu("none"); }} />
                  </>
                )}
                {menu === "servers" && (
                  <>
                    <MenuHeader icon={<ChevronLeft size={18} />} label={t.servers} onBack={() => setMenu("root")} />
                    <MenuItem selected={!serverId} label="Auto (best available)" onClick={() => { onPickServer?.(""); setMenu("none"); }} />
                    {servers.map((s) => (
                      <MenuItem key={s.id} selected={serverId === s.id} label={`${s.group} · ${s.label}`} onClick={() => { onPickServer?.(s.id); setMenu("none"); }} />
                    ))}
                  </>
                )}
                {menu === "queue" && (
                  <>
                    <MenuHeader icon={<ChevronLeft size={18} />} label="Queue — up next" onBack={() => setMenu("root")} />
                    {Array.from({ length: Math.max(0, Math.min(10, totalEps - ep)) }, (_, i) => ep + i + 1).map((n) => (
                      <MenuItem
                        key={n}
                        selected={n === ep}
                        label={`Episode ${n}`}
                        onClick={() => {
                          onGoEp?.(n);
                          setMenu("none");
                        }}
                      />
                    ))}
                    {ep >= totalEps && <p className="px-4 py-2 text-xs text-white/60">Last episode of the season.</p>}
                  </>
                )}
                {menu === "speed" && (
                  <>
                    <MenuHeader icon={<ChevronLeft size={18} />} label={t.speed} onBack={() => setMenu("root")} />
                    {SPEEDS.map((s) => (
                      <MenuItem key={s} selected={speed === s} label={s === 1 ? "Normal" : String(s)} onClick={() => { playbackBridge.getVideo().playbackRate = s; setSpeed(s); setMenu("none"); }} />
                    ))}
                  </>
                )}
                {menu === "quality" && (
                  <>
                    <MenuHeader icon={<ChevronLeft size={18} />} label={t.quality} onBack={() => setMenu("root")} />
                    {qualityOptions().map((q) => (
                      <MenuItem key={q} selected={quality === q} label={q === "auto" ? "Auto" : q} onClick={() => changeQuality(q)} />
                    ))}
                  </>
                )}
                {menu === "audio" && (
                  <>
                    <MenuHeader icon={<ChevronLeft size={18} />} label={`${t.audio} delay`} onBack={() => setMenu("none")} />
                    {[-0.5, -0.2, 0, 0.2, 0.5].map((d) => (
                      <MenuItem key={d} selected={settings.dsAudioDelay === d} label={d === 0 ? "0.0s" : `${d > 0 ? "+" : ""}${d.toFixed(1)}s`} onClick={() => { updateSettings({ dsAudioDelay: d }); showOsd(`Audio delay ${d}s (browser playback) ${d !== 0 ? "· " + t.notAvailable : ""}`); setMenu("none"); }} />
                    ))}
                  </>
                )}
                {menu === "subs" && (
                  <>
                    <MenuHeader icon={<ChevronLeft size={18} />} label={t.subs} onBack={() => setMenu("none")} />
                    {[-2, -1, -0.5, 0, 0.5, 1, 2].map((d) => (
                      <MenuItem key={d} selected={subDelay === d} label={`Delay ${d}s`} onClick={() => { setSubDelay(d); setMenu("none"); }} />
                    ))}
                    {[50, 75, 100, 125, 150, 200].map((s) => (
                      <MenuItem key={s} selected={subScale === s} label={`Size ${s}%`} onClick={() => { setSubScale(s); updateSettings({ dsSubScale: s }); setMenu("none"); }} />
                    ))}
                    {[10, 30, 50, 70, 90, 100].map((p) => (
                      <MenuItem key={p} selected={subPos === p} label={`Position ${p}%`} onClick={() => { setSubPos(p); updateSettings({ dsSubPos: p }); setMenu("none"); }} />
                    ))}
                  </>
                )}
              </div>
            )}
          </div>
          <button {...tapProps(toggleFullscreen)} className="rounded-full p-2 hover:bg-white/10" aria-label="Fullscreen (f)">
            {fullscreen ? <Minimize size={19} /> : <Maximize size={19} />}
          </button>
        </div>
      </div>
    </div>
  );
}

function MenuRow({ icon, label, value, onClick }: { icon: React.ReactNode; label: string; value?: string; onClick: () => void }) {
  return (
    <button {...tapProps(onClick)} className="flex w-full items-center gap-3 px-4 py-2.5 text-left hover:bg-white/10">
      {icon}
      <span className="flex-1">{label}</span>
      {value && <span className="text-xs text-white/60">{value}</span>}
      <ChevronRight size={14} className="text-white/60" />
    </button>
  );
}

function MenuHeader({ icon, label, onBack }: { icon: React.ReactNode; label: string; onBack: () => void }) {
  return (
    <button {...tapProps(onBack)} className="flex w-full items-center gap-3 border-b border-white/15 px-4 pb-2 text-left font-medium hover:bg-white/10">
      {icon}
      <span className="flex-1">{label}</span>
    </button>
  );
}

function MenuItem({ label, selected, onClick }: { label: string; selected?: boolean; onClick: () => void }) {
  return (
    <button {...tapProps(onClick)} className="flex w-full items-center gap-3 px-4 py-2.5 text-left hover:bg-white/10">
      <span className="w-4">{selected ? "✓" : ""}</span>
      <span className="flex-1">{label}</span>
    </button>
  );
}
