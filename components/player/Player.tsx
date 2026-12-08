"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import {
  Antenna,
  ChevronLeft,
  ChevronRight,
  Gauge,
  ListVideo,
  Maximize,
  Minimize,
  Pause,
  PictureInPicture2,
  Play,
  Repeat,
  RotateCcw,
  Settings,
  SkipForward,
  Subtitles,
  Volume1,
  Volume2,
  VolumeX,
  RectangleHorizontal,
} from "lucide-react";
import type { Media, StreamSource } from "@/lib/types";
import type { WatchServer } from "@/lib/streams";
import { playbackBridge, useUI, useSettings } from "@/lib/stores";
import { getHistoryEntry, upsertHistory, getListEntry, putListEntry, getLikeState } from "@/lib/db";
import { pushEntryChange } from "@/lib/sync";
import { formatSeconds } from "@/lib/format";
import { toggleFullscreen as toggleFs, isFullscreenActive, subscribeFullscreen, ensureExited, enterIosVideoFullscreen, exitIosVideoFullscreen, subscribeIosPresentation } from "./fs";
import { streamsBase } from "@/lib/shell";
import { tapProps } from "./tap";

interface PlayerProps {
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

/** Target languages for subtitle translation (Subtitles menu). */
const TRANSLANGS: { code: string; label: string }[] = [
  { code: "en", label: "English" },
  { code: "es", label: "Spanish" },
  { code: "pt", label: "Portuguese" },
  { code: "fr", label: "French" },
  { code: "de", label: "German" },
  { code: "it", label: "Italian" },
  { code: "ru", label: "Russian" },
  { code: "ar", label: "Arabic" },
  { code: "hi", label: "Hindi" },
  { code: "id", label: "Indonesian" },
  { code: "tl", label: "Filipino" },
  { code: "th", label: "Thai" },
  { code: "vi", label: "Vietnamese" },
  { code: "zh-CN", label: "Chinese" },
  { code: "ja", label: "Japanese" },
  { code: "ko", label: "Korean" },
];

function b64uUrl(s: string): string {
  const bytes = new TextEncoder().encode(s);
  let bin = "";
  bytes.forEach((b) => (bin += String.fromCharCode(b)));
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

const SPEEDS = [0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2];

export default function Player({
  media,
  ep,
  totalEps,
  source,
  altSources,
  theater,
  onTheater,
  onNextEp,
  onPrevEp,
  mobile,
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
}: PlayerProps) {
  const router = useRouter();
  const settings = useSettings((s) => s.settings);

  const updateSettings = useSettings((s) => s.update);
  const showToast = useUI((s) => s.showToast);
  const openMini = useUI((s) => s.openMini);
  const closeMini = useUI((s) => s.closeMini);

  const containerRef = useRef<HTMLDivElement>(null);
  const barRef = useRef<HTMLDivElement>(null);
  const resumeAtApplied = useRef(false);
  const [hlsInstance, setHlsInstance] = useState<{ destroy: () => void; currentLevel: number; levels: HlsLevel[]; subtitleTracks: { id: number; name: string }[]; subtitleTrack: number; setSubtitleDisplay?: (v: boolean) => void } | null>(null);

  // player state
  const [playing, setPlaying] = useState(false);
  // ---------- Auto-PIP: home/recents press minimizes to the system
  // floating window while a video plays (native onUserLeaveHint) ----------
  useEffect(() => {
    void import("@/plugins/screenMode").then((m) => m.setAutoPip(settings.autoPip && playing));
  }, [settings.autoPip, playing]);

  const [buffering, setBuffering] = useState(false);
  const [time, setTime] = useState(0);
  const [duration, setDuration] = useState(0);
  const [loop, setLoop] = useState(false);
  const [queueOpen, setQueueOpen] = useState(false);
  const [buffered, setBuffered] = useState(0);
  const [volume, setVolume] = useState(1);
  const [muted, setMuted] = useState(false);
  const [speed, setSpeed] = useState(settings.defaultSpeed || 1);
  const [quality, setQuality] = useState<string>("auto");
  const [levels, setLevels] = useState<HlsLevel[]>([]);
  const [subsAvailable, setSubsAvailable] = useState(false);
  const [subsOn, setSubsOn] = useState(false);
  const [fullscreen, setFullscreen] = useState(false);
  const [controlsVisible, setControlsVisible] = useState(true);
  const [menu, setMenu] = useState<"none" | "root" | "quality" | "speed" | "subs" | "audiolang" | "servers" | "queue">("none");
  const [scrubbing, setScrubbing] = useState(false);
  const [scrubPreview, setScrubPreview] = useState(0);
  const [hoverTime, setHoverTime] = useState<number | null>(null);
  const [flash, setFlash] = useState<"play" | "pause" | null>(null);
  const [ripples, setRipples] = useState<{ id: number; x: number; forward: boolean }[]>([]);
  const [holding2x, setHolding2x] = useState(false);
  const [upNext, setUpNext] = useState(false);
  const [countdown, setCountdown] = useState(5);
  const [liked, setLiked] = useState<"like" | "dislike" | null>(null);
  const [dragBright, setDragBright] = useState<number | null>(null);
  // ytkace-parity gesture overlays
  const [swipeSeekHud, setSwipeSeekHud] = useState<{ delta: number; target: number } | null>(null);
  const [holdSeekHud, setHoldSeekHud] = useState<"back" | "fwd" | null>(null);

  // refs mirroring state for the rate self-heal guard (event listeners capture
  // stale closures otherwise — the "dub plays at 2x while the UI shows Normal"
  // report is a leaked hold-2x rate that nothing snapped back)
  const speedRef = useRef(settings.defaultSpeed || 1);
  const holding2xRef = useRef(false);
  useEffect(() => {
    speedRef.current = speed;
  }, [speed]);
  useEffect(() => {
    holding2xRef.current = holding2x;
  }, [holding2x]);

  const seek = useCallback((t: number) => {
    const v = playbackBridge.getVideo();
    v.currentTime = Math.max(0, Math.min(t, v.duration || t));
    setTime(v.currentTime);
  }, []);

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

  // ---------- video element attach + events ----------
  useEffect(() => {
    closeMini();
    const v = playbackBridge.getVideo();
    playbackBridge.activeOwner = "watch";
    const c = containerRef.current;
    if (c && v.parentElement !== c) c.appendChild(v);
    v.volume = playbackBridge.volume ?? 1;
    v.muted = playbackBridge.muted ?? false;
    setVolume(v.volume);
    setMuted(v.muted);
    setPlaying(!v.paused);
    setTime(v.currentTime);
    setDuration(v.duration || 0);
    // restore like state
    getLikeState(media.id, ep).then(setLiked);

    const onTime = () => {
      setTime(v.currentTime);
      // SponsorBlock-equivalent auto-skip: OP on the lane's window when the
      // setting is on (skip button always available), ED when the next
      // episode actually exists so the credits never bounce the viewer back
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
      flashIcon("play");
    };
    const onPlaying = () => setBuffering(false);
    const onPause = () => {
      setPlaying(false);
      setBuffering(false);
      flashIcon("pause");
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
    // SELF-HEAL rate guard: playbackRate must always equal the user's chosen
    // speed unless the hold-2x gesture is active. Anything else (a leaked
    // hold-2x after pointercancel, a provider/UA quirk) snaps back within one
    // ratechange tick — audio can never stay sped-up while the speed menu
    // shows Normal.
    const onRate = () => {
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
      // media error — let the watch page fall back to the next server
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
      // hold-2x hygiene on unmount: never let a 2x rate survive the page
      if (holdTimer.current) clearTimeout(holdTimer.current);
      if (heldRef.current) {
        heldRef.current = false;
        v.playbackRate = speedRef.current;
        setHolding2x(false);
      }
      // keep playback alive in the mini player when leaving the watch page mid-episode
      const vid = playbackBridge.getVideo();
      if (
        !vid.paused &&
        vid.duration > 0 &&
        isFinite(vid.duration) &&
        vid.currentTime < vid.duration * 0.95 &&
        playbackBridge.src
      ) {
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
    resumeAtApplied.current = false;
    const v = playbackBridge.getVideo();

    const applySrc = async () => {
      if (playbackBridge.src === source.url) {
        // already playing this source (e.g. returning from mini) — just resume state
        setDuration(v.duration || 0);
        return;
      }
      playbackBridge.src = source.url;
      playbackBridge.type = source.type;
      setLevels([]);
      setSubsAvailable(false);
      setSubsOn(false);

      if (source.type === "hls" && !v.canPlayType("application/vnd.apple.mpegurl")) {
        const Hls = (await import("hls.js")).default;
        if (cancelled) return;
        playbackBridge.hls?.destroy();
        const hls = new Hls({ enableWorker: true, lowLatencyMode: false });
        hls.on(Hls.Events.ERROR, (_evt, data) => {
          if (data.fatal) reportError(`hls:${data.details}`);
        });
        playbackBridge.hls = hls as unknown as { destroy: () => void; currentLevel: number; levels: HlsLevel[]; subtitleTracks: { id: number; name: string }[]; subtitleTrack: number };
        hls.loadSource(source.url);
        hls.attachMedia(v);
        hls.on(Hls.Events.MANIFEST_PARSED, () => {
          if (cancelled) return;
          setLevels(hls.levels.map((l, i) => ({ height: l.height, index: i })));
          setSubsAvailable(hls.subtitleTracks.length > 0);
          pickQuality(settings.defaultQuality, hls.levels.map((l, i) => ({ height: l.height, index: i })), hls);
        });
        hls.on(Hls.Events.SUBTITLE_TRACKS_UPDATED, () => {
          if (!cancelled) setSubsAvailable(hls.subtitleTracks.length > 0);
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
    // resume: watch-page fallback position first, then watch-later history
    (async () => {
      const tryResume = (pos: number) => {
        if (resumeAtApplied.current) return;
        resumeAtApplied.current = true;
        playbackBridge.resumed = true;
        setTimeout(() => seek(pos), 400);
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
      if (h && h.duration > 0 && h.position / h.duration < 0.95 && playbackBridge.src === source.url && !playbackBridge.resumed && !resumeAtApplied.current) {
        tryResume(h.position);
      }
    })();
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [source.url, media.id, ep]);

  useEffect(() => {
    // reset resume flag when episode changes
    playbackBridge.resumed = false;
    setUpNext(false);
  }, [media.id, ep]);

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

  // auto-track My List progress on episode end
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
    const t = setInterval(() => {
      setCountdown((c) => {
        if (c <= 1) {
          clearInterval(t);
          onNextEp();
          return 0;
        }
        return c - 1;
      });
    }, 1000);
    return () => clearInterval(t);
  }, [upNext, onNextEp]);

  // ---------- controls helpers ----------
  const flashIcon = (kind: "play" | "pause") => {
    setFlash(kind);
    setTimeout(() => setFlash(null), 350);
  };

  const togglePlay = useCallback(() => {
    const v = playbackBridge.getVideo();
    if (v.paused) v.play().catch(() => {});
    else v.pause();
  }, []);

  const seekBy = useCallback(
    (delta: number, originX?: number) => {
      const v = playbackBridge.getVideo();
      const forward = delta > 0;
      seek(v.currentTime + delta);
      if (originX !== undefined) {
        const id = Date.now() + Math.random();
        setRipples((r) => [...r, { id, x: originX, forward }]);
        setTimeout(() => setRipples((r) => r.filter((x) => x.id !== id)), 600);
      }
    },
    [seek]
  );

  // landscape fullscreen video scaling — Fit / Zoom / Fill (YouTube parity)
  useEffect(() => {
    const v = playbackBridge.getVideo();
    v.style.objectFit = settings.videoFit === "zoom" ? "cover" : settings.videoFit === "fill" ? "fill" : "contain";
  }, [settings.videoFit, fullscreen]);

  const toggleFullscreen = useCallback(() => {
    // iOS (WKWebView shell / Safari): hand the stream to the system player —
    // the ONLY fullscreen that actually rotates to landscape on iPhone
    const v = playbackBridge.getVideo();
    if (isFullscreenActive()) {
      exitIosVideoFullscreen(v);
    } else if (enterIosVideoFullscreen(v)) {
      setFullscreen(true);
      setControlsVisible(true);
      return;
    }
    // works everywhere: native Fullscreen API on desktop, CSS-native
    // fullscreen inside the Android shell (requestFullscreen is a no-op
    // there — that is why the button previously did nothing)
    const next = toggleFs(containerRef.current, () => showToast("Fullscreen is not available"));
    setFullscreen(next);
    // entering fullscreen must SHOW the controls (title, buttons, progress):
    // a black box with nothing on it is the "fullscreen without any texts" bug
    if (next) setControlsVisible(true);
  }, [showToast]);

  // fullscreen sync: the container's `player-cssfs` class is rendered FROM
  // this state (never imperatively added — React re-renders wiped it within
  // one frame and fullscreen looked dead). External exits (Esc, native exit)
  // stay in sync through the fs module's events.
  useEffect(() => subscribeFullscreen((active) => setFullscreen(active)), []);
  // iOS system-player exits (Done button / swipe down) sync back here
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

  // ---------- HLS instance refresh (levels state) ----------
  useEffect(() => {
    if (!hlsInstance) return;
    const t = setInterval(() => {
      setLevels(hlsInstance.levels?.map((l, i) => ({ height: l.height, index: i })) || []);
    }, 1500);
    return () => clearInterval(t);
  }, [hlsInstance]);

  // ---------- pointer interactions (double-tap seek / hold 2x / tap play) ----------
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
  // swipe-down-to-exit-fullscreen (YouTube parity): tracks the touch from
  // pointerdown to pointerup on the bare video surface
  const swipeRef = useRef<{ x: number; y: number; lastX: number; lastY: number; t: number } | null>(null);

  /** reset every hold/2x artifact — called from cancel, leave and unmount so
   *  a 2x hold can never leak past its pointerup. */
  const resetHold = () => {
    if (holdTimer.current) {
      clearTimeout(holdTimer.current);
      holdTimer.current = null;
    }
    if (holdSeekInterval.current) {
      clearInterval(holdSeekInterval.current);
      holdSeekInterval.current = null;
    }
    if (heldRef.current) {
      heldRef.current = false;
      const v = playbackBridge.getVideo();
      v.playbackRate = speedRef.current;
      setHolding2x(false);
      setHoldSeekHud(null);
    }
    vertRef.current = null;
  };

  const onPointerDown = (e: React.PointerEvent) => {
    if (menu !== "none") {
      setMenu("none");
      return;
    }
    heldRef.current = false;
    // track the raw swipe for the fullscreen exit gesture
    swipeRef.current = { x: e.clientX, y: e.clientY, lastX: e.clientX, lastY: e.clientY, t: Date.now() };
    // holds only start on the video surface — never on a control button
    // (tapping center play used to arm the 2x hold timer)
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
          // ytkace hold-to-seek: left half rewinds, right half advances,
          // repeating every 400ms with the configured step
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
    // arm swipe-to-seek (touch only, bare surface, above the progress-bar
    // zone — ytkace disables it in the bottom 25%)
    if (settings.swipeSeek && e.pointerType !== "mouse" && !onButton) {
      const rect = containerRef.current?.getBoundingClientRect();
      if (rect) {
        const yFromBottom = rect.bottom - e.clientY;
        if (yFromBottom > rect.height * 0.25) {
          hseekRef.current = { x0: e.clientX, t0: playbackBridge.getVideo().currentTime, active: false };
        }
      }
    }
    // vertical drag for volume (right edge) / brightness (left edge)
    if (settings.volBrightGestures && e.pointerType !== "mouse") {
      const rect = containerRef.current?.getBoundingClientRect();
      if (rect) {
        const x = e.clientX - rect.left;
        const zone = Math.max(0.05, Math.min(0.5, settings.edgeZone || 0.3));
        if (x < rect.width * zone || x > rect.width * (1 - zone)) {
          vertRef.current = {
            y: e.clientY,
            side: x < rect.width * zone ? "left" : "right",
            vol: v_volume(),
            bright: dragBright ?? 100,
          };
        }
      }
    }
  };

  const v_volume = () => playbackBridge.getVideo().volume;

  const onPointerMove = (e: React.PointerEvent) => {
    if (e.pointerType !== "mouse" || menu !== "none") {
      // vertical gesture handling
      if (vertRef.current && settings.volBrightGestures) {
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
      }
      if (swipeRef.current && e.pointerType !== "mouse") {
        swipeRef.current.lastX = e.clientX;
        swipeRef.current.lastY = e.clientY;
      }
      // swipe-to-seek live HUD (horizontal dominant only, ytkace math)
      const hs = hseekRef.current;
      if (hs && settings.swipeSeek) {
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
      if (menu === "none") setControlsVisible(e.pointerType === "mouse");
      return;
    }
    setControlsVisible(true);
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
        setTime(v.currentTime);
        return;
      }
      v.playbackRate = speed;
      setHolding2x(false);
      return;
    }
    // commit swipe-to-seek
    const hs = hseekRef.current;
    hseekRef.current = null;
    if (hs && hs.active) {
      setSwipeSeekHud((hud) => {
        if (hud) {
          const v = playbackBridge.getVideo();
          v.currentTime = hud.target;
          setTime(hud.target);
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
    // a pointercancel/pointerup that lands on a control button must never
    // toggle the controls — only taps on the bare video surface do
    if ((e.target as HTMLElement).closest("button, input, [data-player-ui]")) return;
    // SWIPE DOWN exits fullscreen (YouTube parity): dominant vertical drag,
    // quick gesture, in fullscreen only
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
      if (settings.doubleTapSkip) {
        const dtAmt = Math.max(5, Math.min(60, settings.doubleTapSeconds || 10));
        if (zone === "left") seekBy(-dtAmt, rect.width * 0.25);
        else if (zone === "right") seekBy(dtAmt, rect.width * 0.75);
        else if (e.pointerType === "mouse") toggleFullscreen();
        return;
      }
      togglePlay();
      return;
    }
    tapRef.current = { t: now, x };
    // INSTANT toggle on the first tap — no 280ms timer chain. On the Android
    // WebView the delayed timer + the pointerleave that fires right after
    // pointerup used to race each other and the tap looked dead: controls
    // never came back no matter how often the video was pressed.
    if (e.pointerType === "mouse") {
      togglePlay();
    } else {
      setControlsVisible((vis) => !vis);
    }
  };

  /** pointercancel (WebView scroll/zoom takeover): NEVER toggles controls —
   *  it only resets the hold/2x artifacts, otherwise the hold-2x rate leaks
   *  and the dub track keeps playing fast while the UI shows Normal. */
  const onPointerCancel = () => {
    resetHold();
    if (dragBright !== null) setDragBright(null);
  };

  // ---------- auto-hide controls ----------
  useEffect(() => {
    if (!playing || scrubbing || menu !== "none" || holding2x || upNext) {
      setControlsVisible(true);
      return;
    }
    const t = setTimeout(() => setControlsVisible(false), settings.dsCursorAutohide && settings.playerEngine === "desuka" ? 1500 : 3000);
    return () => clearTimeout(t);
    // NOTE: `time` is intentionally NOT a dependency — timeupdate would reset
    // the hide timer four times a second and controls would never auto-hide
  }, [playing, scrubbing, menu, holding2x, upNext, settings.dsCursorAutohide, settings.playerEngine]);

  // ---------- keyboard ----------
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const tag = (e.target as HTMLElement)?.tagName;
      if (tag === "INPUT" || tag === "TEXTAREA") return;
      const v = playbackBridge.getVideo();
      switch (e.key) {
        case " ":
        case "k":
          e.preventDefault();
          togglePlay();
          break;
        case "j":
          seekBy(-10);
          break;
        case "l":
          seekBy(10);
          break;
        case "ArrowLeft":
          seekBy(-5);
          break;
        case "ArrowRight":
          seekBy(5);
          break;
        case "ArrowUp":
          e.preventDefault();
          v.volume = Math.min(1, v.volume + 0.05);
          break;
        case "ArrowDown":
          e.preventDefault();
          v.volume = Math.max(0, v.volume - 0.05);
          break;
        case "f":
          toggleFullscreen();
          break;
        case "t":
          onTheater();
          break;
        case "i":
          enterMini();
          break;
        case "m":
          v.muted = !v.muted;
          break;
        case "c":
          toggleSubs();
          break;
        case "n":
          if (e.shiftKey) onNextEp();
          break;
        case "Escape":
          if (isFullscreenActive(containerRef.current)) toggleFullscreen();
          setMenu("none");
          break;
        default:
          if (/^[0-9]$/.test(e.key) && v.duration) {
            seek(v.duration * (Number(e.key) / 10));
          }
      }
      setControlsVisible(true);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [togglePlay, seekBy, toggleFullscreen, onTheater, enterMini, onNextEp]);

  const toggleSubs = () => {
    if (!hlsInstance) return;
    const next = !subsOn;
    setSubsOn(next);
    setTranslatedSub(null);
    hlsInstance.subtitleTrack = next ? hlsInstance.subtitleTracks[0]?.id ?? -1 : -1;
    hlsInstance.setSubtitleDisplay?.(next);
    setProviderSub(-1);
  };

  // ---------- fullscreen listener (native API path + CSS fallback path) ----------
  useEffect(() => {
    const sync = () => setFullscreen(isFullscreenActive(containerRef.current));
    const onFs = () => sync();
    document.addEventListener("fullscreenchange", onFs);
    // CSS-fallback toggles flip the class — observe it
    const mo = new MutationObserver(sync);
    if (containerRef.current) mo.observe(containerRef.current, { attributes: true, attributeFilter: ["class"] });
    return () => {
      document.removeEventListener("fullscreenchange", onFs);
      mo.disconnect();
    };
  }, []);

  // ---------- seek bar interactions ----------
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

  const shownTime = scrubbing ? scrubPreview : time;

  const VolIcon = muted || volume === 0 ? VolumeX : volume < 0.5 ? Volume1 : Volume2;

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

  const activeServer = servers.find((s) => s.id === serverId) || null;
  // REAL metadata: what the currently playing server actually carries
  const activeAudio = activeServer?.audio === "dub" ? "Dub" : activeServer?.audio === "hardsub" ? "Hardsub" : activeServer?.audio === "sub" ? "Sub" : settings.audioLang === "dub" ? "Dub" : settings.audioLang === "hardsub" ? "Hardsub" : "Sub";
  const anyDub = servers.some((s) => s.audio === "dub");
  const anySub = servers.some((s) => s.audio === "sub");
  const anyHard = servers.some((s) => s.audio === "hardsub");

  // ---------- provider subtitle tracks (multi-language parity) ----------
  // Every resolved lane can carry VTT tracks (server.subtitles). They are
  // attached to the video element as native text tracks and selectable from
  // the Subtitles menu — plus a real TRANSLATED variant in any language via
  // /api/subs/translate (timings untouched → perfectly synchronized).
  /** Provider CDNs hotlink-guard their subtitle files (verified live: the
   *  nexabloom VTT answers 403 without the source site's Referer) — attach
   *  every track through the same-origin relay with the lane's Referer. */
  const subsRelayUrl = (url: string, referer?: string): string => {
    const b64 = btoa(String.fromCharCode(...new TextEncoder().encode(url))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
    const r = referer ? `&r=${btoa(String.fromCharCode(...new TextEncoder().encode(referer))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "")}` : "";
    return `${streamsBase()}/api/subs/translate?u=${b64}${r}`;
  };

  const [providerSub, setProviderSub] = useState(-1);
  const [translatedSub, setTranslatedSub] = useState<{ url: string; label: string } | null>(null);
  const [translatedBusy, setTranslatedBusy] = useState(false);
  const [providerTracks, setProviderTracks] = useState<{ label: string; url: string }[]>([]);
  const [providerTrackEls, setProviderTrackEls] = useState<TextTrack[]>([]);

  // attach provider VTT tracks to the video element for the active server
  useEffect(() => {
    const v = playbackBridge.getVideo();
    v.querySelectorAll("track[data-provider]").forEach((el) => el.remove());
    const ref = activeServer?.source?.headers?.Referer || activeServer?.source?.headers?.referer || "";
    const subs = (activeServer?.subtitles || []).slice(0, 6);
    setProviderTracks(subs.map((s) => ({ label: s.label, url: s.url })));
    setProviderSub(-1);
    setTranslatedSub(null);
    if (!subs.length) return;
    for (const s of subs) {
      const tr = document.createElement("track");
      tr.setAttribute("kind", "subtitles");
      tr.setAttribute("label", s.label || "Subtitle");
      tr.setAttribute("src", `${subsRelayUrl(s.url, ref)}&raw=1`);
      tr.setAttribute("srclang", s.lang || "");
      tr.setAttribute("data-provider", "1");
      tr.setAttribute("default", "");
      v.appendChild(tr);
    }
    // collect the TextTrack objects once the element processes them —
    // matched by label so hls.js's own tracks are never picked up
    const collect = () => {
      const wanted = subs.map((s) => s.label || "Subtitle");
      const list: TextTrack[] = [];
      for (const t of Array.from(v.textTracks)) {
        if (wanted.includes(t.label)) list.push(t);
      }
      setProviderTrackEls(list);
    };
    const timer = setTimeout(collect, 300);
    return () => {
      clearTimeout(timer);
      v.querySelectorAll("track[data-provider]").forEach((el) => el.remove());
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activeServer?.id]);

  // keep exactly one provider track visible
  useEffect(() => {
    for (let i = 0; i < providerTrackEls.length; i++) {
      providerTrackEls[i].mode = i === providerSub ? "showing" : "disabled";
    }
  }, [providerSub, providerTrackEls]);

  /** Select the ACTIVE provider track translated into the target language —
   *  fetched through the relay, timings preserved. */
  const selectTranslatedSub = async (target: string) => {
    const src = providerTracks[providerSub >= 0 ? providerSub : 0]?.url;
    if (!src) return;
    setTranslatedBusy(true);
    try {
      const ref = activeServer?.source?.headers?.Referer || activeServer?.source?.headers?.referer || "";
      const res = await fetch(`${subsRelayUrl(src, ref)}&tl=${encodeURIComponent(target)}`);
      if (!res.ok) throw new Error(String(res.status));
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      setTranslatedSub({ url, label: `Translated (${target})` });
      setProviderSub(-1);
      if (hlsInstance) {
        hlsInstance.subtitleTrack = -1;
        hlsInstance.setSubtitleDisplay?.(false);
      }
      setSubsOn(true);
    } catch {
      showToast("Translation failed — try another track");
    } finally {
      setTranslatedBusy(false);
      setMenu("none");
    }
  };

  /* ---------- EXTERNAL subtitle provider (works for EVERY anime) ----------
   * AniList id → ani.zip mapping → subtitles.vidy.st (opensubtitles
   * aggregate): 20+ languages per episode, title-matched by the mapping.
   * Loaded lazily when the Subtitles menu opens; the best (non-HI, most
   * downloaded) release per language is offered. */
  interface ProviderHit {
    id: string;
    language: string;
    display: string;
    release: string;
    format: string;
    downloads: number;
    hearingImpaired: boolean;
  }
  const [providerHits, setProviderHits] = useState<ProviderHit[] | null>(null);
  const [providerHitId, setProviderHitId] = useState("");
  const appliedHitRef = useRef<ProviderHit | null>(null);

  useEffect(() => {
    if (menu !== "subs" || providerHits) return;
    let alive = true;
    void (async () => {
      try {
        const origin = (() => {
          try {
            return new URL(source.url, window.location.href).origin;
          } catch {
            return window.location.origin;
          }
        })();
        const res = await fetch(`${origin}/api/subs?mode=find&anilist_id=${media.id}&ep=${ep}`);
        const j = (await res.json()) as { results?: ProviderHit[] };
        if (alive) setProviderHits(Array.isArray(j.results) ? j.results : []);
      } catch {
        if (alive) setProviderHits([]);
      }
    })();
    return () => {
      alive = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [menu, source.url, media.id, ep, providerHits]);

  /** Apply a provider subtitle (optionally machine-translated) — reuses the
   *  translated-track mount effect via translatedSub state. */
  const applyProviderHit = async (hit: ProviderHit, translateTo?: string) => {
    setTranslatedBusy(true);
    try {
      const origin = (() => {
        try {
          return new URL(source.url, window.location.href).origin;
        } catch {
          return window.location.origin;
        }
      })();
      const loadUrl = `${origin}/api/subs?mode=load&id=${encodeURIComponent(hit.id)}`;
      const src = translateTo
        ? `${origin}/api/subs?mode=translate&lang=${encodeURIComponent(translateTo)}&src=${b64uUrl(loadUrl)}`
        : loadUrl;
      const res = await fetch(src);
      if (!res.ok) throw new Error(`subtitle fetch failed (${res.status})`);
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      setTranslatedSub({ url, label: translateTo ? `${hit.display} → ${translateTo.toUpperCase()}` : `${hit.display} (provider)` });
      setProviderHitId(hit.id);
      setProviderSub(-1);
      if (hlsInstance) {
        hlsInstance.subtitleTrack = -1;
        hlsInstance.setSubtitleDisplay?.(false);
      }
      setSubsOn(true);
      setMenu("none");
      showToast(translateTo ? `Subtitles: ${hit.display} translated` : `Subtitles: ${hit.display}`);
    } catch (e) {
      showToast((e as Error).message || "Subtitle failed to load");
    } finally {
      setTranslatedBusy(false);
    }
  };

  // best non-hearing-impaired release per language
  const bestHits = useMemo(() => {
    const map = new Map<string, ProviderHit>();
    for (const r of providerHits || []) {
      if (r.hearingImpaired) continue;
      const cur = map.get(r.language);
      if (!cur || r.downloads > cur.downloads) map.set(r.language, r);
    }
    return [...map.values()].sort((a, b) => a.display.localeCompare(b.display));
  }, [providerHits]);

  // mount the translated blob as its own track and keep it the only visible one
  useEffect(() => {
    const v = playbackBridge.getVideo();
    v.querySelectorAll("track[data-translated]").forEach((el) => el.remove());
    if (!translatedSub) return;
    const tr = document.createElement("track");
    tr.setAttribute("kind", "subtitles");
    tr.setAttribute("label", translatedSub.label);
    tr.setAttribute("src", translatedSub.url);
    tr.setAttribute("data-translated", "1");
    tr.setAttribute("default", "");
    v.appendChild(tr);
    let tt: TextTrack | null = null;
    const timer = setTimeout(() => {
      const arr = Array.from(v.textTracks);
      tt = arr[arr.length - 1] || null;
      if (tt) tt.mode = "showing";
    }, 200);
    return () => {
      clearTimeout(timer);
      if (tt) tt.mode = "disabled";
      v.querySelectorAll("track[data-translated]").forEach((el) => el.remove());
      if (translatedSub.url.startsWith("blob:")) URL.revokeObjectURL(translatedSub.url);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [translatedSub?.url]);

  // auto-translate: when the user picked a target language, apply it to the
  // first provider track as soon as tracks arrive for an episode
  const autoTranslateDone = useRef("");
  useEffect(() => {
    if (settings.subTranslateTo === "off" || !providerTracks.length) return;
    const key = `${activeServer?.id}:${settings.subTranslateTo}`;
    if (autoTranslateDone.current === key) return;
    autoTranslateDone.current = key;
    void selectTranslatedSub(settings.subTranslateTo);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [providerTracks.length, settings.subTranslateTo, activeServer?.id]);

  return (
    <div
      ref={containerRef}
      className={`group/player relative w-full select-none overflow-hidden bg-black ${fullscreen ? "player-cssfs rounded-none" : theater ? "h-full rounded-none" : "aspect-video rounded-xl"}`}
      onPointerDown={onPointerDown}
      onPointerUp={onPointerUp}
      onPointerCancel={onPointerCancel}
      onPointerMove={onPointerMove}
      onPointerLeave={(e) => {
        // only the MOUSE hides on leave — touch fires pointerleave right
        // after pointerup (that was eating the freshly shown controls)
        if (e.pointerType === "mouse") setControlsVisible(false);
        setHoverTime(null);
        vertRef.current = null;
      }}
      onPointerEnter={() => setControlsVisible(true)}
      onTouchStart={(e) => {
        // ytkace: two-finger tap = play/pause
        if (settings.twoFingerTap && e.touches.length === 2 && !(e.target as HTMLElement).closest("button, input, [data-player-ui]")) {
          e.preventDefault();
          tapRef.current = null; // suppress the double-tap that follows
          togglePlay();
        }
      }}
      style={{ cursor: controlsVisible ? "default" : "none", touchAction: "none" }}
    >
      {/* video element is attached imperatively */}

      {/* brightness overlay for vertical drag gesture */}
      {dragBright !== null && (
        <div className="pointer-events-none absolute inset-0 z-10 bg-black" style={{ opacity: 1 - dragBright / 100 }}>
          <span className="absolute left-1/2 top-1/2 -translate-x-1/2 -translate-y-1/2 rounded-full bg-black/70 px-3 py-1.5 text-sm text-white">
            Brightness {Math.round(dragBright)}%
          </span>
        </div>
      )}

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

      {/* buffering spinner */}
      {buffering && playing && (
        <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
          <div className="spin-slow h-12 w-12 rounded-full border-4 border-white/25 border-t-white" />
        </div>
      )}

      {/* play/pause flash */}
      {flash && (
        <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
          <div className="pop-in flex h-16 w-16 items-center justify-center rounded-full bg-black/60">
            {flash === "play" ? <Play size={30} className="ml-1" fill="white" /> : <Pause size={30} fill="white" />}
          </div>
        </div>
      )}

      {/* 2x indicator */}
      {holding2x && (
        <div className="pointer-events-none absolute left-1/2 top-16 -translate-x-1/2 rounded-full bg-black/70 px-3 py-1.5 text-sm font-medium text-white">
          2x speed <ChevronRight size={14} className="inline" />
        </div>
      )}

      {/* up-next overlay */}
      {upNext && (
        <div className="absolute inset-0 z-20 flex flex-col items-center justify-center gap-4 bg-black/70 text-white">
          <p className="text-sm text-white/80">Up next in {countdown}s</p>
          <button onClick={onNextEp} className="flex h-12 w-12 items-center justify-center rounded-full bg-white text-black">
            <SkipForward size={22} />
          </button>
          <div className="flex gap-3">
            <button
              onClick={() => {
                setUpNext(false);
                playbackBridge.getVideo().play().catch(() => {});
              }}
              className="rounded-full bg-white/15 px-4 py-1.5 text-sm hover:bg-white/25"
            >
              Cancel
            </button>
            <button
              onClick={() => {
                setUpNext(false);
                updateSettings({ autoplayNext: false });
              }}
              className="rounded-full bg-white/15 px-4 py-1.5 text-sm hover:bg-white/25"
            >
              Turn off autoplay
            </button>
          </div>
        </div>
      )}

      {/* top gradient + title */}
      <div
        className={`pointer-events-none absolute inset-x-0 top-0 z-20 bg-gradient-to-b from-black/70 to-transparent px-4 pb-8 pt-3 transition-opacity duration-200 ${
          controlsVisible ? "opacity-100" : "opacity-0"
        }`}
      >
        <p className="truncate text-base font-medium text-white">
          EP {ep}
          {totalEps ? `/${totalEps}` : ""} • {media.title.english || media.title.romaji}
        </p>
        {activeServer && (
          <p className="mt-0.5 inline-block rounded bg-black/40 px-2 py-0.5 text-[11px] text-white/80">
            {activeServer.group} · {activeServer.label}
          </p>
        )}
      </div>

      {/* center controls for touch */}
      {controlsVisible && (
        <div className="pointer-events-none absolute inset-0 z-20 flex items-center justify-center gap-14">
          <button
            className="pointer-events-auto hidden h-14 w-14 items-center justify-center rounded-full bg-black/50 text-white transition hover:bg-black/70 sm:flex"
            onClick={(e) => {
              e.stopPropagation();
              seekBy(-10);
            }}
            aria-label="Back 10 seconds"
          >
            <RotateCcw size={22} />
          </button>
          <button
            className="pointer-events-auto hidden h-16 w-16 items-center justify-center rounded-full bg-black/50 text-white transition hover:bg-black/70 sm:flex"
            onClick={(e) => {
              e.stopPropagation();
              togglePlay();
            }}
            aria-label={playing ? "Pause" : "Play"}
          >
            {playing ? <Pause size={26} fill="white" /> : <Play size={26} className="ml-1" fill="white" />}
          </button>
          <button
            className="pointer-events-auto hidden h-14 w-14 items-center justify-center rounded-full bg-black/50 text-white transition hover:bg-black/70 sm:flex"
            onClick={(e) => {
              e.stopPropagation();
              onNextEp();
            }}
            aria-label="Next episode"
          >
            <SkipForward size={22} />
          </button>
        </div>
      )}

      {/* SponsorBlock-style skip pill (tap to jump the OP/ED window) */}
      {controlsVisible && intro && time >= intro.start - 1 && time < intro.end - 1 && (
        <button
          onClick={(e) => {
            e.stopPropagation();
            const v = playbackBridge.getVideo();
            v.currentTime = intro.end;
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
            const v = playbackBridge.getVideo();
            v.currentTime = outro.end;
          }}
          className="absolute bottom-24 right-4 z-40 rounded-lg bg-black/80 px-4 py-2.5 text-sm font-medium text-white ring-1 ring-white/20 active:scale-95"
        >
          Skip Outro »
        </button>
      )}

      {/* bottom controls */}
      <div
        className={`absolute inset-x-0 bottom-0 z-30 bg-gradient-to-t from-black/80 via-black/30 to-transparent px-2 pb-1 pt-8 transition-opacity duration-200 ${
          controlsVisible ? "opacity-100" : "pointer-events-none opacity-0"
        }`}
        onPointerDown={(e) => e.stopPropagation()}
        onPointerUp={(e) => e.stopPropagation()}
      >
        {/* seek bar */}
        <div
          ref={barRef}
          className="group/seek relative mx-2 flex h-6 cursor-pointer items-center"
          onPointerDown={onBarDown}
          onPointerMove={onBarMove}
          onPointerUp={onBarUp}
          onPointerLeave={() => setHoverTime(null)}
        >
          <div className={`relative w-full rounded-full transition-all ${scrubbing || hoverTime !== null ? "h-[5px]" : "h-[3px]"}`}>
            <div className="absolute inset-0 rounded-full bg-white/30" />
            <div className="absolute inset-y-0 left-0 rounded-full bg-white/50" style={{ width: `${(buffered / (duration || 1)) * 100}%` }} />
            {/* SponsorBlock-style OP/ED markers on the bar */}
            {intro && duration > 0 && (
              <div className="absolute inset-y-0 rounded-full bg-yellow-400/70" style={{ left: `${(intro.start / duration) * 100}%`, width: `${Math.max(0.6, ((intro.end - intro.start) / duration) * 100)}%` }} />
            )}
            {outro && duration > 0 && (
              <div className="absolute inset-y-0 rounded-full bg-blue-400/70" style={{ left: `${(outro.start / duration) * 100}%`, width: `${Math.max(0.6, ((outro.end - outro.start) / duration) * 100)}%` }} />
            )}
            <div className="absolute inset-y-0 left-0 rounded-full bg-brand" style={{ width: `${(shownTime / (duration || 1)) * 100}%` }} />
            {hoverTime !== null && !scrubbing && (
              <span
                className="yt-tooltip absolute -top-9 -translate-x-1/2"
                style={{ left: `${(hoverTime / (duration || 1)) * 100}%` }}
              >
                {formatSeconds(hoverTime)}
              </span>
            )}
            <div
              className={`absolute top-1/2 h-[13px] w-[13px] -translate-x-1/2 -translate-y-1/2 rounded-full bg-brand transition-transform ${
                scrubbing || hoverTime !== null ? "scale-100" : "scale-0"
              }`}
              style={{ left: `${(shownTime / (duration || 1)) * 100}%` }}
            />
          </div>
        </div>

        <div className="flex items-center gap-1 px-1 pb-1 text-white">
          <button {...tapProps(togglePlay)} className="rounded-full p-2 hover:bg-white/10" aria-label={playing ? "Pause (k)" : "Play (k)"}>
            {playing ? <Pause size={22} fill="currentColor" /> : <Play size={22} fill="currentColor" />}
          </button>
          <button {...tapProps(onNextEp)} className="hidden rounded-full p-2 hover:bg-white/10 sm:block" aria-label="Next episode">
            <SkipForward size={20} />
          </button>
          <div className="group/vol flex items-center">
            <button
              {...tapProps(() => {
                const v = playbackBridge.getVideo();
                v.muted = !v.muted;
              })}
              className="rounded-full p-2 hover:bg-white/10"
              aria-label={muted ? "Unmute (m)" : "Mute (m)"}
            >
              <VolIcon size={20} />
            </button>
            <input
              type="range"
              className="yt-range w-0 opacity-0 transition-all duration-200 group-hover/vol:mr-2 group-hover/vol:w-16 group-hover/vol:opacity-100"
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
                  }}
                  className={`rounded-full px-2.5 py-1 capitalize transition ${settings.videoFit === m ? "bg-white text-black" : "text-white/85 hover:text-white"}`}
                  aria-label={`${m} video scaling`}
                >
                  {m}
                </button>
              ))}
            </div>
          )}
          <button
            {...tapProps(() => setMenu((m) => (m === "subs" ? "none" : "subs")))}
            className={`rounded-full p-2 hover:bg-white/10 ${subsOn ? "text-brand" : ""} ${subsAvailable ? "" : "opacity-50"}`}
            aria-label="Subtitles (c)"
          >
            <Subtitles size={20} />
          </button>
          <button {...tapProps(enterMini)} className="rounded-full p-2 hover:bg-white/10" aria-label="Miniplayer (i)">
            <PictureInPicture2 size={20} />
          </button>
          <button {...tapProps(onTheater)} className="hidden rounded-full p-2 hover:bg-white/10 sm:block" aria-label="Theater mode (t)">
            <RectangleHorizontal size={20} />
          </button>
          <div className="relative">
            <button
              {...tapProps(() => setMenu((m) => (m === "none" ? "root" : "none")))}
              className={`rounded-full p-2 hover:bg-white/10 ${menu !== "none" && menu !== "root" ? "bg-white/10" : ""}`}
              aria-label="Settings"
            >
              <Settings size={20} />
            </button>
            {menu !== "none" && (
              <div
                className="pop-in absolute bottom-12 right-0 max-h-[62vh] w-60 overflow-y-auto rounded-lg py-2 text-sm text-white"
                style={{ background: "rgba(28,28,28,0.95)", touchAction: "pan-y" }}
                onPointerDown={(e) => e.stopPropagation()}
                onPointerUp={(e) => e.stopPropagation()}
              >
                {menu === "root" && (
                  <>
                    {servers.length > 0 && onPickServer && (
                      <MenuRow
                        icon={<Antenna size={18} />}
                        label="Servers"
                        value={activeServer ? activeServer.label : "Auto"}
                        onClick={() => setMenu("servers")}
                      />
                    )}
                    {onAudioPick && (
                      <MenuRow
                        icon={<Volume2 size={18} />}
                        label="Audio track"
                        value={activeAudio}
                        onClick={() => setMenu("audiolang")}
                      />
                    )}
                    {(
                      <MenuRow
                        icon={<Subtitles size={18} />}
                        label="Subtitles"
                        value={subsAvailable ? (subsOn ? "On" : "Off") : "None on this server"}
                        onClick={() => setMenu("subs")}
                      />
                    )}
                    <MenuRow
                      icon={<Gauge size={18} />}
                      label="Playback speed"
                      value={speed === 1 ? "Normal" : `${speed}x`}
                      onClick={() => setMenu("speed")}
                    />
                    <MenuRow
                      icon={<Settings size={18} />}
                      label="Quality"
                      value={hlsInstance && quality === "auto" && levels.length ? `Auto (${Math.max(...levels.map((l) => l.height))}p)` : quality === "auto" ? "Auto" : quality}
                      onClick={() => setMenu("quality")}
                    />
                    <MenuRow
                      icon={<ListVideo size={18} />}
                      label="Queue"
                      value={`EP ${ep}${ep < totalEps ? `–${Math.min(totalEps, ep + 9)}` : ""}`}
                      onClick={() => setMenu("queue")}
                    />
                    <MenuRow
                      icon={<Repeat size={18} />}
                      label="Loop episode"
                      value={loop ? "On" : "Off"}
                      onClick={() => {
                        setLoop((l) => !l);
                        showToast(loop ? "Loop off" : "Looping this episode");
                      }}
                    />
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
                {menu === "audiolang" && (
                  <>
                    <MenuHeader icon={<ChevronLeft size={18} />} label="Audio track" onBack={() => setMenu("root")} />
                    <MenuItem
                      selected={activeAudio === "Sub"}
                      label={anySub ? "Sub" : "Sub — no sub server found"}
                      onClick={() => {
                        onAudioPick?.("sub");
                        setMenu("none");
                      }}
                    />
                    <MenuItem
                      selected={activeAudio === "Hardsub"}
                      label={anyHard ? "Hardsub" : "Hardsub — no hardsub server found"}
                      onClick={() => {
                        onAudioPick?.("hardsub");
                        setMenu("none");
                      }}
                    />
                    <MenuItem
                      selected={activeAudio === "Dub"}
                      label={anyDub ? "Dub" : "Dub — no dub server found"}
                      onClick={() => {
                        onAudioPick?.("dub");
                        setMenu("none");
                      }}
                    />
                    <p className="px-4 pt-1 text-[11px] leading-snug text-white/50">Switching moves to a server that carries the chosen lane and keeps your position.</p>
                  </>
                )}
                {menu === "servers" && (
                  <>
                    <MenuHeader icon={<ChevronLeft size={18} />} label="Servers" onBack={() => setMenu("root")} />
                    <MenuItem
                      selected={!serverId}
                      label="Auto (best available)"
                      onClick={() => {
                        onPickServer?.("");
                        setMenu("none");
                      }}
                    />
                    {servers.map((s) => (
                      <MenuItem
                        key={s.id}
                        selected={serverId === s.id}
                        label={`${s.group} · ${s.label}`}
                        onClick={() => {
                          onPickServer?.(s.id);
                          setMenu("none");
                        }}
                      />
                    ))}
                    {serversLoading && <span className="block px-4 py-1.5 text-xs text-white/50">Resolving more servers…</span>}
                  </>
                )}
                {menu === "speed" && (
                  <>
                    <MenuHeader icon={<ChevronLeft size={18} />} label="Playback speed" onBack={() => setMenu("root")} />
                    {SPEEDS.map((s) => (
                      <MenuItem
                        key={s}
                        selected={speed === s}
                        label={s === 1 ? "Normal" : String(s)}
                        onClick={() => {
                          const v = playbackBridge.getVideo();
                          v.playbackRate = s;
                          setSpeed(s);
                          setMenu("none");
                        }}
                      />
                    ))}
                  </>
                )}
                {menu === "quality" && (
                  <>
                    <MenuHeader icon={<ChevronLeft size={18} />} label="Quality" onBack={() => setMenu("root")} />
                    {qualityOptions().map((q) => (
                      <MenuItem
                        key={q}
                        selected={quality === q}
                        label={q === "auto" ? `Auto${hlsInstance && levels.length ? ` (${Math.max(...levels.map((l) => l.height))}p)` : ""}` : q}
                        onClick={() => changeQuality(q)}
                      />
                    ))}
                  </>
                )}
                {menu === "subs" && (
                  <>
                    <MenuHeader icon={<ChevronLeft size={18} />} label="Subtitles" onBack={() => setMenu("root")} />
                    {!subsAvailable && providerTracks.length === 0 && (
                      <p className="px-4 pb-2 text-[11px] leading-snug text-white/50">No subtitle tracks on this server — switch servers from the Servers row to get subs.</p>
                    )}
                    <MenuItem selected={!subsOn} label="Off" onClick={toggleSubs} />
                    {(hlsInstance?.subtitleTracks || []).map((t) => (
                      <MenuItem
                        key={`hls-${t.id}`}
                        selected={subsOn && hlsInstance?.subtitleTrack === t.id}
                        label={t.name || `Track ${t.id + 1}`}
                        onClick={() => {
                          if (hlsInstance) {
                            setSubsOn(true);
                            setProviderSub(-1);
                            setTranslatedSub(null);
                            hlsInstance.subtitleTrack = t.id;
                            hlsInstance.setSubtitleDisplay?.(true);
                          }
                          setMenu("none");
                        }}
                      />
                    ))}
                    {/* provider VTT tracks (per-language, matching titles) */}
                    {providerTracks.map((t, i) => (
                      <MenuItem
                        key={`prov-${i}`}
                        selected={providerSub === i}
                        label={t.label || `Subtitle ${i + 1}`}
                        onClick={() => {
                          setProviderSub(i);
                          setTranslatedSub(null);
                          setSubsOn(true);
                          if (hlsInstance) {
                            hlsInstance.subtitleTrack = -1;
                            hlsInstance.setSubtitleDisplay?.(false);
                          }
                          setMenu("none");
                        }}
                      />
                    ))}
                    {/* EXTERNAL provider — every anime, 20+ languages */}
                    <p className="border-t border-white/10 px-4 pb-1 pt-2.5 text-[11px] font-medium uppercase tracking-wide text-white/50">Subtitle provider — all languages</p>
                    {providerHits === null && <p className="px-4 pb-2 text-[11px] text-white/60">Searching subtitles for this episode…</p>}
                    {providerHits !== null && bestHits.length === 0 && (
                      <p className="px-4 pb-2 text-[11px] text-white/60">No provider subtitles found for this episode yet.</p>
                    )}
                    {bestHits.map((r) => (
                      <MenuItem
                        key={`hit-${r.id}`}
                        selected={subsOn && providerHitId === r.id && !translatedSub}
                        label={r.display || r.language.toUpperCase()}
                        onClick={() => void applyProviderHit(r)}
                      />
                    ))}
                    {providerHitId && appliedHitRef ? (
                      <>
                        <p className="border-t border-white/10 px-4 pb-1 pt-2.5 text-[11px] font-medium uppercase tracking-wide text-white/50">Translate the provider subtitle</p>
                        {TRANSLANGS.map((l) => (
                          <MenuItem
                            key={`ptl-${l.code}`}
                            selected={subsOn && !!translatedSub && translatedSub.label.endsWith(l.code.toUpperCase())}
                            label={l.label}
                            onClick={() => {
                              const hit = bestHits.find((h) => h.id === providerHitId) || null;
                              if (hit) void applyProviderHit(hit, l.code);
                            }}
                          />
                        ))}
                      </>
                    ) : null}
                    {/* real translated subtitles — same timing, new language */}
                    {providerTracks.length > 0 && settings.subTranslateTo !== "off" && (
                      <MenuItem
                        selected={!!translatedSub}
                        label={translatedBusy ? "Translating…" : `Translated → ${settings.subTranslateTo.toUpperCase()}`}
                        onClick={() => void selectTranslatedSub(settings.subTranslateTo)}
                      />
                    )}
                  </>
                )}
              </div>
            )}
          </div>
          <button
            {...tapProps(toggleFullscreen)}
            className="rounded-full p-2 hover:bg-white/10"
            aria-label={fullscreen ? "Exit fullscreen (f)" : "Fullscreen (f)"}
          >
            {fullscreen ? <Minimize size={20} /> : <Maximize size={20} />}
          </button>
        </div>
      </div>
    </div>
  );
}

function e_isMouse() {
  return true; // pointerleave with mouse only; touch hides via tap toggle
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
