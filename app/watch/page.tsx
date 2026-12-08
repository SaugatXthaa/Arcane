"use client";

import { Suspense, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import Link from "next/link";
import {
  ChevronUp,
  Download,
  Gauge,
  MessageSquareText,
  MoreVertical,
  Share2,
  ThumbsDown,
  ThumbsUp,
  Volume2,
  Antenna,
  X,
} from "lucide-react";
import Player from "@/components/player/Player";
import DesukaPlayer from "@/components/player/DesukaPlayer";
import SaveToList from "@/components/SaveToList";
import { BottomSheet, PillButton } from "@/components/ui";
import { tFor } from "@/lib/i18n";
import { getMediaDetail, getWatchOrder, titleOf, stripHtml, type MediaDetail } from "@/lib/anilist";
import type { Media, StreamSource } from "@/lib/types";
import { resolveServers, pickPreferredServer, nextFallbackServer, downloadableSources, serverMatchesAudio, prefetchServers, type WatchServer, type ResolvedServers } from "@/lib/streams";
import { resolveClientPahe, clientPaheUsable } from "@/lib/clientPahe";
import { startDownload, downloadAllEpisodes, srcMatchesAudio } from "@/lib/downloads";
import { compactNumber, formatLabel, timeAgo, haptic, statusLabel, formatDuration, countdown } from "@/lib/format";
import { getDownload, removeDownload, kvGet, kvPut, getListEntry, putListEntry, removeListEntry, getHistoryEntry } from "@/lib/db";
import { useSettings, useUI, playbackBridge } from "@/lib/stores";
import type { DownloadRecord, ListEntry } from "@/lib/types";

function episodeCount(d: MediaDetail): number {
  if (d.format === "MOVIE") return 1;
  if (d.episodes) return d.episodes;
  if (d.streamingEpisodes?.length) return d.streamingEpisodes.length;
  if (d.nextAiringEpisode) return Math.max(1, d.nextAiringEpisode.episode - 1);
  return d.format === "ONA" || d.format === "TV" ? 12 : 1;
}

function MetaRow({ label, value }: { label: string; value: string }) {
  if (!value) return null;
  return (
    <>
      <p className="py-0.5 text-[13px] text-txt2">{label}</p>
      <p className="py-0.5 text-[13px]">{value}</p>
    </>
  );
}

function startDateLabel(d: { year: number | null; month: number | null; day: number | null }): string {
  if (!d.year) return "";
  const months = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"];
  return `${d.month ? `${months[d.month - 1]} ` : ""}${d.day ? `${d.day}, ` : ""}${d.year}`;
}

/* ---------------- comments (local) ---------------- */
interface Comment {
  id: number;
  text: string;
  at: number;
}

function Comments({ mediaId, ep }: { mediaId: number; ep: number }) {
  const [comments, setComments] = useState<Comment[]>([]);
  const [text, setText] = useState("");
  const key = `comments:${mediaId}:${ep}`;

  useEffect(() => {
    kvGet<Comment[]>(key).then((c) => setComments(c || []));
  }, [key]);

  const add = async () => {
    if (!text.trim()) return;
    const next = [{ id: Date.now(), text: text.trim(), at: Date.now() }, ...comments];
    setComments(next);
    await kvPut(key, next);
    setText("");
  };

  return (
    <div className="mt-5 px-1">
      <h3 className="mb-3 text-[15px] font-semibold">{comments.length} Comments</h3>
      <div className="flex gap-3">
        <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-surface2 text-xs font-bold">G</span>
        <div className="flex-1">
          <input
            value={text}
            onChange={(e) => setText(e.target.value)}
            onKeyDown={(e) => e.key === "Enter" && add()}
            placeholder="Add a comment (stored on this device only)..."
            className="w-full border-b border-line bg-transparent pb-1.5 text-sm outline-none focus:border-txt"
          />
          {text && (
            <div className="mt-2 flex justify-end gap-2">
              <button onClick={() => setText("")} className="rounded-full px-4 py-1.5 text-sm font-medium hover:bg-surface2">
                Cancel
              </button>
              <button onClick={add} className="rounded-full bg-txt px-4 py-1.5 text-sm font-medium text-bg">
                Comment
              </button>
            </div>
          )}
        </div>
      </div>
      <div className="mt-5 flex flex-col gap-4">
        {comments.map((c) => (
          <div key={c.id} className="flex gap-3">
            <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-surface2 text-xs font-bold">G</span>
            <div className="min-w-0">
              <p className="text-[13px] font-medium">
                @guest <span className="font-normal text-txt2">{timeAgo(c.at)}</span>
              </p>
              <p className="mt-0.5 whitespace-pre-wrap text-sm leading-relaxed">{c.text}</p>
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}

/* ---------------- description sheet (YouTube watch-page parity) ---------------- */
function DescriptionSheet({
  open,
  onClose,
  title,
  detail,
  total,
  inList,
  onToggleList,
  tLang,
}: {
  open: boolean;
  onClose: () => void;
  title: string;
  detail: MediaDetail;
  total: number;
  inList: boolean;
  onToggleList: () => void;
  tLang: (k: string) => string;
}) {
  const [expanded, setExpanded] = useState(false);
  const textWrapRef = useRef<HTMLDivElement>(null);
  const [collapsedH, setCollapsedH] = useState<number | null>(null);

  useEffect(() => {
    if (!open) setExpanded(false);
  }, [open]);

  // while the text is clamped, capture its exact 6-line height once so the
  // expand/collapse animates max-height against a real measurement
  useLayoutEffect(() => {
    if (open && !expanded && textWrapRef.current) {
      setCollapsedH(textWrapRef.current.getBoundingClientRect().height);
    }
  }, [open, expanded, detail.id]);

  if (!open) return null;

  const description = stripHtml(detail.description) || "No description available yet.";
  const monthsShort = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
  const sd = detail.startDate;
  const statDateValue = sd?.month ? `${monthsShort[sd.month - 1]}${sd.day ? ` ${sd.day}` : ""}` : sd?.year ? String(sd.year) : "—";
  const statDateLabel = sd?.year ? String(sd.year) : "";

  return (
    <div className="fixed inset-0 z-[70] flex items-end justify-center bg-black/60 md:items-center" onMouseDown={onClose}>
      <div
        className="sheet-up flex max-h-[86vh] w-full flex-col overflow-y-auto rounded-t-3xl bg-bg pb-10 md:max-w-md md:rounded-3xl"
        onMouseDown={(e) => e.stopPropagation()}
        role="dialog"
      >
        {/* header: full title + close */}
        <div className="flex items-start justify-between gap-3 px-4 pt-4">
          <h2 className="line-clamp-2-fix pr-2 text-[17px] font-semibold leading-snug">{title}</h2>
          <button onClick={onClose} className="mt-0.5 shrink-0 rounded-full p-2 hover:bg-surface2" aria-label="Close">
            <X size={20} />
          </button>
        </div>

        {/* channel row (Subscribe analog) */}
        <div className="mt-3 flex items-center gap-3 px-4">
          <Link href={`/anime?id=${detail.id}`} className="shrink-0" aria-label="Series details">
            <span className="relative block h-10 w-10 overflow-hidden rounded-full bg-surface2">
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img src={detail.cover} alt="" className="absolute inset-0 h-full w-full object-cover" draggable={false} />
            </span>
          </Link>
          <div className="min-w-0 flex-1">
            <p className="truncate text-[15px] font-medium">{title}</p>
            <p className="text-xs text-txt2">{compactNumber(detail.popularity)} members</p>
          </div>
          <button
            onClick={() => {
              haptic();
              onToggleList();
            }}
            className={`shrink-0 rounded-full px-4 py-2 text-[13px] font-semibold ${inList ? "bg-surface2 text-txt" : "bg-txt text-bg"}`}
          >
            {inList ? tLang("watch_remove_from_list") : tLang("watch_add_to_list")}
          </button>
        </div>

        {/* stats row: Likes | Views | Aired */}
        <div className="mx-4 mt-4 flex items-stretch divide-x divide-line">
          <div className="flex-1 px-2 text-center">
            <p className="text-[16px] font-semibold">{detail.favourites ? compactNumber(detail.favourites) : "—"}</p>
            <p className="mt-0.5 text-xs text-txt2">Likes</p>
          </div>
          <div className="flex-1 px-2 text-center">
            <p className="text-[16px] font-semibold">{compactNumber(detail.popularity)}</p>
            <p className="mt-0.5 text-xs text-txt2">Views</p>
          </div>
          <div className="flex-1 px-2 text-center">
            <p className="truncate text-[16px] font-semibold">{statDateValue}</p>
            <p className="mt-0.5 text-xs text-txt2">{statDateLabel || "Aired"}</p>
          </div>
        </div>

        {/* description card with See more / Show less */}
        <div className="mx-4 mt-4 rounded-2xl bg-surface px-4 py-3.5">
          <div className="relative">
            <div
              ref={textWrapRef}
              className={!expanded ? "line-clamp-6-fix" : ""}
              style={{
                maxHeight: expanded ? 2800 : collapsedH ?? 150,
                transition: "max-height 0.32s cubic-bezier(0.2, 0.8, 0.3, 1)",
                overflow: "hidden",
              }}
            >
              <p className="whitespace-pre-line text-[14px] leading-relaxed">{description}</p>
            </div>
            {!expanded && <div className="pointer-events-none absolute inset-x-0 bottom-0 h-8 bg-gradient-to-t from-surface to-transparent" />}
          </div>

          {expanded && (
            <div className="mt-3 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1">
              <MetaRow label="Format" value={formatLabel(detail.format)} />
              <MetaRow label="Status" value={statusLabel(detail.status)} />
              <MetaRow
                label="Season"
                value={detail.season ? `${detail.season[0]}${detail.season.slice(1).toLowerCase()} ${detail.seasonYear || ""}`.trim() : detail.seasonYear ? String(detail.seasonYear) : ""}
              />
              <MetaRow
                label="Episodes"
                value={
                  detail.nextAiringEpisode
                    ? `${total} (airing — EP ${detail.nextAiringEpisode.episode} in ${countdown(detail.nextAiringEpisode.timeUntilAiring)})`
                    : String(total)
                }
              />
              <MetaRow label="Duration" value={formatDuration(detail.duration)} />
              <MetaRow label="Source" value={detail.source || ""} />
              <MetaRow label="Studios" value={detail.studiosList.join(", ") || detail.studio || ""} />
              <MetaRow label="Genres" value={detail.genres.join(", ")} />
              <MetaRow label="Start date" value={startDateLabel(detail.startDate)} />
              <MetaRow label="Average score" value={detail.averageScore ? `${detail.averageScore}%` : ""} />
              <MetaRow label="Popularity" value={detail.popularity ? compactNumber(detail.popularity) : ""} />
              <MetaRow label="Favourites" value={detail.favourites ? compactNumber(detail.favourites) : ""} />
              {detail.synonyms && detail.synonyms.length > 0 && <MetaRow label="Synonyms" value={detail.synonyms.join(", ")} />}
              {detail.hashtag && <MetaRow label="Hashtag" value={detail.hashtag} />}
              {detail.externalLinks.length > 0 && (
                <>
                  <p className="py-0.5 text-[13px] text-txt2">Watch on</p>
                  <div className="flex flex-wrap gap-2">
                    {detail.externalLinks.map((l) => (
                      <a
                        key={l.url}
                        href={l.url}
                        target="_blank"
                        rel="noreferrer"
                        className="rounded-full bg-surface2 px-3 py-1 text-xs font-medium hover:opacity-80"
                      >
                        {l.site}
                      </a>
                    ))}
                  </div>
                </>
              )}
            </div>
          )}

          <button
            onClick={() => {
              haptic();
              setExpanded((o) => !o);
            }}
            className="mt-3.5 w-full rounded-full border border-line py-2.5 text-[14px] font-medium hover:bg-surface2"
          >
            {expanded ? tLang("watch_show_less") : tLang("watch_see_more")}
          </button>
        </div>
      </div>
    </div>
  );
}

/* ---------------- watch page ---------------- */
function WatchPageInner() {
  const params = useSearchParams();
  const router = useRouter();
  const mediaId = Number(params.get("v")) || 1;
  const ep = Math.max(1, Number(params.get("ep")) || 1);
  const settings = useSettings((s) => s.settings);
  const showToast = useUI((s) => s.showToast);
  const tLang = useMemo(() => tFor(settings.language), [settings.language]);
  const [detail, setDetail] = useState<MediaDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [liked, setLiked] = useState<"like" | "dislike" | null>(null);
  const [likes, setLikes] = useState(0);
  const [tab, setTab] = useState<"episodes" | "watch-order" | "more">("episodes");
  const [order, setOrder] = useState<Media[]>([]);
  const [orderLoading, setOrderLoading] = useState(false);
  const [progressMap, setProgressMap] = useState<Record<number, { position: number; duration: number }>>({});
  const [kebabEp, setKebabEp] = useState<number | null>(null);
  const [audioSheet, setAudioSheet] = useState(false);
  const [serverSheet, setServerSheet] = useState(false);
  const [dlSheet, setDlSheet] = useState(false);
  const [shareSheet, setShareSheet] = useState(false);
  const [signIn, setSignIn] = useState(false);
  const [downloaded, setDownloaded] = useState<DownloadRecord | null>(null);
  const [showTop, setShowTop] = useState(false);
  const [commentsOpen, setCommentsOpen] = useState(false);
  const [commentCount, setCommentCount] = useState(0);
  // INTERNAL STORAGE IS THE DEFAULT — an offline copy must always just work
  // (plays with zero network); saving to the public external folder
  // (system Downloads/Movies) is the explicit opt-in.
  const [dlStorage, setDlStorage] = useState<"internal" | "external">("internal");
  const [dlQuality, setDlQuality] = useState<string>(settings.dlDefaultQuality || "1080p");
  const [dlQueue, setDlQueue] = useState<"1" | "5" | "season">("1");
  const [dlAudio, setDlAudio] = useState<string>(settings.audioLang || "sub");
  const [dlSubs, setDlSubs] = useState<string>("original");
  const [descOpen, setDescOpen] = useState(false);
  const [listEntry, setListEntry] = useState<ListEntry | null>(null);
  const [dlAllBusy, setDlAllBusy] = useState(false);
  const [dlAllMsg, setDlAllMsg] = useState("");
  const scrollRef = useRef<HTMLDivElement>(null);

  const total = detail ? episodeCount(detail) : 12;
  const [servers, setServers] = useState<WatchServer[]>([]);
  const [offlineSrc, setOfflineSrc] = useState<StreamSource | null>(null);
  const [serverId, setServerId] = useState("");
  const [resolving, setResolving] = useState(false); // PhoeniX primary resolution in flight
  const failedIdsRef = useRef<Set<string>>(new Set());
  const serversRef = useRef<WatchServer[]>([]);
  const lastFallbackAtRef = useRef(0);
  const resumeAtRef = useRef(0);
  const userPickedRef = useRef(false);
  const embedStartedRef = useRef(false);
  const prevSelectedRef = useRef<WatchServer | null>(null);
  // locks the auto-picked server once playback has started, so late-landing
  // server waves (PhoeniX/AniPm/… ) never yank the running stream
  const autoLockRef = useRef<WatchServer | null>(null);
  const audioToastShownRef = useRef(false);
  const selected = useMemo(() => {
    const pinned = serverId ? servers.find((s) => s.id === serverId) || null : null;
    if (pinned) {
      autoLockRef.current = pinned;
      return pinned;
    }
    // auto: honor the audio language, but once playback has started on a
    // server keep it locked — later waves only APPEND choices
    const started = typeof window !== "undefined" && playbackBridge.getVideo().currentTime > 2;
    const locked = autoLockRef.current;
    if (locked && started && servers.some((s) => s.id === locked.id)) return locked;
    const pick = pickPreferredServer(servers, settings);
    autoLockRef.current = pick;
    return pick;
  }, [servers, serverId, settings]);
  // REAL audio metadata of the server that is actually playing — the Audio
  // chip must never claim a lane the running stream does not carry. Labels
  // are exactly Sub / Hardsub / Dub (never "Japanese/English").
  const actualAudio = selected?.audio === "dub" ? "Dub" : selected?.audio === "hardsub" ? "Hardsub" : selected?.audio === "sub" ? "Sub" : settings.audioLang === "dub" ? "Dub" : settings.audioLang === "hardsub" ? "Hardsub" : "Sub";
  const dubAvailable = servers.some((s) => s.audio === "dub");
  const subAvailable = servers.some((s) => s.audio === "sub");
  const hardAvailable = servers.some((s) => s.audio === "hardsub");
  useEffect(() => {
    prevSelectedRef.current = selected || null;
    serversRef.current = servers;
  }, [selected, servers]);
  const altSources = useMemo(
    () => servers.filter((s) => s.kind === "direct").map((s) => s.source as StreamSource),
    [servers]
  );
  const { audioLang, phoenixServers } = settings;

  useEffect(() => {
    setDetail(null);
    setError(null);
    setDescOpen(false);
    setServers([]);
    autoLockRef.current = null;
    audioToastShownRef.current = false;
    getListEntry(mediaId).then((e) => setListEntry(e || null));
    getMediaDetail(mediaId)
      .then(setDetail)
      .catch((e) => setError(e.message || "Failed to load anime"));
    (async () => {
      const { getLikeState } = await import("@/lib/db");
      const st = await getLikeState(mediaId, ep);
      setLiked(st);
      const cnt = await kvGet<number>(`likes:${mediaId}:${ep}`);
      setLikes((cnt || 0) + (st ? 1 : 0));
      const cmts = await kvGet<Comment[]>(`comments:${mediaId}:${ep}`);
      setCommentCount(cmts?.length || 0);
      const dl = await getDownload(mediaId, ep);
      setDownloaded(dl || null);
      // offline playback: internal downloads live in OPFS (Android/web) or
      // IndexedDB blobs (iOS shell) and play with zero network — the episode
      // page works fully offline when downloaded
      if (dl?.storage === "internal" && dl.url.startsWith("opfs://")) {
        try {
          const root = await navigator.storage.getDirectory();
          const fh = await root.getFileHandle(`${mediaId}-${ep}.mp4`);
          const file = await fh.getFile();
          if (file.size > 0) setOfflineSrc({ quality: dl.quality || "auto", url: URL.createObjectURL(file), type: "mp4", label: "Offline" });
        } catch {
          /* download file missing — stream instead */
        }
      } else if (dl?.storage === "internal" && dl.url.startsWith("idb://")) {
        try {
          const { getDownloadBlob } = await import("@/lib/db");
          const blob = await getDownloadBlob(`${mediaId}:${ep}`);
          if (blob && blob.size > 0) setOfflineSrc({ quality: dl.quality || "auto", url: URL.createObjectURL(blob), type: "mp4", label: "Offline" });
        } catch {
          /* blob missing — stream instead */
        }
      } else {
        setOfflineSrc(null);
      }
    })();
    // sync-to-episode toast (matches the player sync behavior)
    showToast(`Sync to episode ${ep}`);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mediaId, ep]);

  useEffect(() => {
    if (tab !== "watch-order" || order.length || orderLoading) return;
    setOrderLoading(true);
    getWatchOrder(mediaId)
      .then(setOrder)
      .catch(() => setOrder([]))
      .finally(() => setOrderLoading(false));
  }, [tab, mediaId, order.length, orderLoading]);

  // resolve the streaming sources for this episode.
  // /api/streams answers the MOMENT the first provider lane yields a server
  // (server-side warm cache makes hot titles instant). Resolution starts
  // immediately from the media id — it does not wait for the detail query —
  // and silent follow-ups pick up the PhoeniX addon's late wave. The user
  // never sees a "finding servers" phase: playback just starts.
  useEffect(() => {
    if (!mediaId) return;
    let cancelled = false;
    failedIdsRef.current = new Set();
    userPickedRef.current = false;
    embedStartedRef.current = false;
    setResolving(true);
    const mediaLiteRef = { id: mediaId };
    const apply = (r: ResolvedServers, allowYank: boolean) => {
      const resolved = r.servers.length || !offlineSrc ? r.servers : [];
      const list: WatchServer[] = [
        ...(offlineSrc ? [{ id: "offline", label: `Offline download ${offlineSrc.quality !== "auto" ? offlineSrc.quality : ""}`.trim(), group: "Offline", kind: "direct" as const, source: offlineSrc }] : []),
        ...resolved,
      ];
      if (cancelled || !list.length) return;
      let added = 0;
      setServers((prev) => {
        if (!prev.length || (allowYank && (prev[0]?.id === "offline" || userPickedRef.current === false))) {
          added = list.length;
          return list;
        }
        // LATE WAVE: append servers we don't have yet (the resolver refreshes
        // its cache as PhoeniX/AniPm/KAA/UniqueStream/Miruro land) — the
        // playing server is never yanked, the list simply grows
        const have = new Set(prev.map((s) => s.id));
        const additions = list.filter((s) => s.id !== "offline" && !have.has(s.id));
        added = additions.length;
        return additions.length ? [...prev, ...additions] : prev;
      });
      // tell the user (once per episode, only on a wave that added servers)
      // when the chosen audio language has no lane — the player falls back to
      // the other language automatically
      const wantEnglish = settings.audioLang === "dub";
      const hasWant = resolved.some((s) => serverMatchesAudio(s, settings.audioLang));
      if (resolved.length && !hasWant && added > 0 && !audioToastShownRef.current) {
        audioToastShownRef.current = true;
        showToast(wantEnglish ? "Dub audio not available — playing Sub" : "Sub audio not available — playing Dub");
      }
    };
    const finish = () => {
      if (!cancelled) setResolving(false);
    };
    resolveServers(mediaLiteRef, ep, settings)
      .then((r) => {
        finish();
        apply(r, true);
        setServerId((cur) => {
          if (cur) return r.servers.some((s) => s.id === cur) ? cur : "";
          // keep the server playback started on — never yank a running stream
          const prev = prevSelectedRef.current;
          const started = prev ? playbackBridge.getVideo().currentTime > 1.5 : false;
          if (prev && started && r.servers.some((s) => s.id === prev.id)) return prev.id;
          return ""; // auto: best available
        });
        // MERGE pickups: the resolver refreshes its cache incrementally as
        // late lanes land (PhoeniX remote wave, AniPm, KAA, UniqueStream,
        // Miruro), so plain re-fetches keep growing the server list for the
        // user — this is what turns "only 1-2 servers" into the full list
        for (const delay of [9000, 22000, 38000]) {
          setTimeout(async () => {
            if (cancelled) return;
            const r2 = await resolveServers(mediaLiteRef, ep, settings);
            if (cancelled) return;
            apply(r2, false);
          }, delay);
        }
        // one hard refetch when the primary PhoeniX lane still hasn't landed
        // (fresh upstream tokens; merged, never yanks the playing server)
        if (r.lanes.phoenix === 0) {
          setTimeout(async () => {
            if (cancelled) return;
            const r2 = await resolveServers(mediaLiteRef, ep, settings, true);
            if (cancelled || !r2.servers.length) return;
            apply(r2, false);
          }, 42000);
        }
        // pre-resolve the NEXT episode in the background — pressing next is
        // instant, exactly like the tap-prefetch on the home feed
        if (r.servers.length && ep < total) prefetchServers(mediaId, ep + 1);
        // nothing yet — keep retrying quietly until servers show up
        if (r.servers.length === 0) {
          for (const delay of [6000, 16000, 30000]) {
            setTimeout(async () => {
              if (cancelled) return;
              const r2 = await resolveServers(mediaLiteRef, ep, settings, delay >= 20000);
              if (cancelled || !r2.servers.length) return;
              finish();
              apply(r2, true);
            }, delay);
          }
        }
        // CLIENT LANES: providers behind a Cloudflare managed challenge
        // (AnimePahe) can never pass from the deploy host — the device's
        // own WebView can (aniview-style harvest). Runs once per episode in
        // the packaged shell when the server lane came back empty; merged
        // as a late wave without yanking the playing server.
        if (detail && r.lanes.animepahe === 0 && clientPaheUsable()) {
          const titles = [titleOf(detail), ...((detail as unknown as { synonyms?: string[] }).synonyms || [])].filter(Boolean) as string[];
          setTimeout(async () => {
            if (cancelled) return;
            try {
              const c = await resolveClientPahe(titles, ep);
              if (cancelled || !c?.servers.length) return;
              apply(
                {
                  servers: c.servers.map((s) => ({
                    id: s.id,
                    label: s.label,
                    group: s.group,
                    kind: "direct" as const,
                    audio: s.audio,
                    source: { quality: s.quality || "auto", url: s.url, type: s.type, label: s.label, audio: s.audio },
                  })),
                  lanes: { ...r.lanes, animepahe: c.animepahe },
                  cached: "none",
                },
                false
              );
            } catch {
              /* client lane is best-effort */
            }
          }, 3500);
        }
      })
      .catch(() => finish());
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mediaId, ep, audioLang, phoenixServers, offlineSrc]);

  // auto-fallback: on a playback failure mark the server and move to the next one
  // (stays inside the user's chosen audio-language pool while any matching server remains)
  const handlePlaybackError = useCallback(
    (_why: string) => {
      const cur = serversRef.current.find((s) => s.id === serverId) || null;
      const current = cur || prevSelectedRef.current;
      if (!current) return;
      failedIdsRef.current.add(current.id);
      resumeAtRef.current = playbackBridge.getVideo().currentTime || 0;
      const next = nextFallbackServer(serversRef.current, failedIdsRef.current, current.id, settings.audioLang);
      const now = Date.now();
      if (next && now - lastFallbackAtRef.current > 1200) {
        lastFallbackAtRef.current = now;
        userPickedRef.current = true; // treat fallback as an explicit pick until re-resolve
        setServerId(next.id);
        showToast(`Server unavailable — switched to ${next.label}`);
      } else if (!next) {
        // every resolved server failed — re-resolve (fresh upstream tokens) after a cooldown
        if (now - lastFallbackAtRef.current > 20000 && detail) {
          lastFallbackAtRef.current = now;
          failedIdsRef.current = new Set();
          setResolving(true);
          resolveServers(detail, ep, settings)
            .then((r) => {
              setResolving(false);
              setServers(r.servers);
              const first = nextFallbackServer(r.servers, failedIdsRef.current, null);
              if (first) {
                userPickedRef.current = true;
                setServerId(first.id);
                showToast(`Retry — trying ${first.label}`);
              }
            })
            .catch(() => setResolving(false));
        } else {
          showToast("All servers failed — try another episode or come back later.");
        }
      }
    },
    [serverId, detail, ep, settings, showToast]
  );

  const pickServer = useCallback((id: string) => {
    userPickedRef.current = true;
    failedIdsRef.current = new Set();
    resumeAtRef.current = 0;
    setServerId(id);
  }, []);

  // audio language changed → back to AUTO so the audio-aware pick applies
  // (an explicitly pinned server would keep the old language playing)
  useEffect(() => {
    setServerId("");
    failedIdsRef.current = new Set();
    autoLockRef.current = null;
    audioToastShownRef.current = false;
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [settings.audioLang]);

  // switch the audio language from the player's settings menu — keeps the
  // playback position and re-resolves servers in the chosen language
  const switchAudio = useCallback(
    (lang: "sub" | "hardsub" | "dub") => {
      if (settings.audioLang === lang) return;
      try {
        const v = playbackBridge.getVideo();
        if (v.currentTime > 3 && v.duration && isFinite(v.duration)) resumeAtRef.current = v.currentTime;
      } catch {
        /* video not ready */
      }
      // YANK SYNCHRONOUSLY. The `selected` memo reads autoLockRef during the
      // render that reacts to the settings change, while the effect below
      // only clears the lock AFTER that render — with playback already
      // started the locked sub-server kept winning and the stream never
      // changed ("menu shows Dub but audio stays Japanese"). Clearing the
      // lock + serverId HERE, before updateAudio triggers the re-render,
      // guarantees the very next render picks a server in the NEW lane.
      autoLockRef.current = null;
      userPickedRef.current = false;
      failedIdsRef.current = new Set();
      setServerId("");
      updateAudio(lang);
    },
    [settings.audioLang]
  );

  useEffect(() => {
    if (!detail) return;
    (async () => {
      const map: Record<number, { position: number; duration: number }> = {};
      for (let i = 1; i <= Math.min(total, 300); i++) {
        const { getHistoryEntry } = await import("@/lib/db");
        const h = await getHistoryEntry(detail.id, i);
        if (h && h.duration > 0) map[i] = { position: h.position, duration: h.duration };
      }
      setProgressMap(map);
    })();
  }, [detail, total]);

  // reaction gating: mirror the "sign in to react" flow, but always allow local-only fallback
  const setLike = async (kind: "like" | "dislike") => {
    haptic();
    const localOk = await kvGet<boolean>("reactionLocalOk");
    const connected = !!(settings.anilistToken || settings.malToken);
    if (!connected && !localOk) {
      setSignIn(true);
      return;
    }
    const { setLikeState } = await import("@/lib/db");
    const next = liked === kind ? null : kind;
    await setLikeState(mediaId, ep, next);
    setLiked(next);
    showToast(next === "like" ? "Liked episode" : next === "dislike" ? "Disliked episode" : "Reaction removed");
  };

  const goEp = useCallback(
    (n: number) => {
      router.push(`/watch?v=${mediaId}&ep=${n}`);
    },
    [router, mediaId]
  );

  const doDownload = async () => {
    if (!detail) return;
    const cands = downloadableSources(servers);
    if (!cands.length) {
      showToast(tLang("dl_queued_toast"));
      return;
    }
    const qualityNum = (q: string) => Number(String(q).replace(/\D/g, "")) || 0;
    // exact audio-language pick: explicit audio tag first ("sub"/"dub" from
    // the lanes), label match second; falls back to whatever exists
    const pickFor = (lang: string, list: StreamSource[]): StreamSource | null => {
      const matching = list.filter((c) => srcMatchesAudio(c, lang));
      const pool = matching.length ? matching : list;
      if (!pool.length) return null;
      let chosen = dlQuality === "auto" ? pool[0] : pool.find((c) => c.quality === dlQuality);
      if (!chosen) chosen = [...pool].sort((a, b) => qualityNum(b.quality) - qualityNum(a.quality))[0]; // highest available
      return chosen;
    };
    const begin = async (src: StreamSource, lang: string, withSuffix?: "dub" | "sub" | "hardsub") => {
      const suffix = withSuffix ? ` - ${withSuffix === "dub" ? "Dub" : withSuffix === "hardsub" ? "Hardsub" : "Sub"}` : "";
      const fileName = `${title.replace(/[\\/:*?"<>|]/g, "")} - EP${ep}${suffix}.mp4`;
      await startDownload({
        media: { id: detail.id, idMal: detail.idMal, title: detail.title, cover: detail.cover, episodes: detail.episodes },
        ep,
        source: src,
        quality: src.quality,
        storage: dlStorage,
        fileName,
        audio: lang,
        subs: dlSubs,
      });
    };
    if (dlAudio === "both") {
      // multi-lane: queue the dub AND the sub when the servers carry both
      const dub = pickFor("dub", cands);
      const sub = pickFor("sub", cands);
      if (dub && sub && dub.url !== sub.url) {
        await begin(dub, "dub", "dub");
        await begin(sub, "sub", "sub");
        showToast("Downloading English (dub) + Japanese (sub)");
      } else {
        const one = dub || sub;
        if (!one) {
          showToast(tLang("dl_queued_toast"));
          return;
        }
        await begin(one, dlAudio);
        showToast("Multi-language unavailable — downloading the available audio");
      }
    } else {
      const chosen = pickFor(dlAudio, cands);
      if (!chosen) {
        showToast(tLang("dl_queued_toast"));
        return;
      }
      await begin(chosen, dlAudio);
      // honest note when the picked file is not in the requested lane
      if (!srcMatchesAudio(chosen, dlAudio)) {
        showToast(dlAudio === "dub" ? "English dub unavailable — downloading Japanese (sub)" : "Sub unavailable — downloading the available audio");
      }
    }
    setDlSheet(false);
    showToast(dlQuality === "auto" ? "Best available" : dlQuality);
  };

  // batch queue: this episode / next 5 / entire season — each episode falls
  // back to the highest quality it actually has when the pick is missing
  const doDownloadBatch = async () => {
    if (!detail) return;
    setDlAllBusy(true);
    setDlAllMsg(tLang("dl_queuing"));
    try {
      const from = dlQueue === "1" ? ep : dlQueue === "5" ? ep : 1;
      const to = dlQueue === "1" ? ep : dlQueue === "5" ? Math.min(total, ep + 4) : total;
      await downloadAllEpisodes(
        { id: detail.id, idMal: detail.idMal, title: detail.title, cover: detail.cover, episodes: detail.episodes },
        total,
        dlQuality,
        dlStorage,
        async (epNum) => {
          const r = await resolveServers({ id: detail.id }, epNum, settings);
          return { sources: r.servers.map((s) => s.source) };
        },
        (done, t, cur) => setDlAllMsg(`${tLang("dl_queuing")} ${done}/${t} (EP${cur})`),
        { from, to, audio: dlAudio, subs: dlSubs }
      );
      showToast(tLang("dl_queued_toast"));
      setDlSheet(false);
    } finally {
      setDlAllBusy(false);
      setDlAllMsg("");
    }
  };

  const markWatched = async (n: number, watched: boolean) => {
    if (!detail) return;
    const { upsertHistory, getHistoryEntry } = await import("@/lib/db");
    if (watched) {
      await upsertHistory({
        key: `${mediaId}:${n}`,
        mediaId,
        idMal: detail.idMal,
        title: titleOf(detail),
        cover: detail.cover,
        ep: n,
        position: 0,
        duration: (detail.duration || 24) * 60,
        watchedAt: Date.now(),
        episodes: total,
      });
      showToast(`Episode ${n} marked as watched`);
    } else {
      const h = await getHistoryEntry(mediaId, n);
      if (h) {
        const { removeHistory } = await import("@/lib/db");
        await removeHistory(h.key);
        showToast(`Episode ${n} marked as unwatched`);
      }
    }
  };

  const addToList = async () => {
    if (!detail) return;
    const existing = listEntry || (await getListEntry(detail.id));
    if (existing) {
      // toggle: remove → button flips back to "Add to list"
      await removeListEntry(detail.id);
      setListEntry(null);
      showToast("Removed from list");
      return;
    }
    const next: ListEntry = {
      mediaId: detail.id,
      idMal: detail.idMal,
      title: titleOf(detail),
      cover: detail.cover,
      episodes: total,
      status: "watching",
      progress: Math.max(0, ep),
      score: 0,
      addedAt: Date.now(),
      updatedAt: Date.now(),
      source: "local",
    };
    await putListEntry(next);
    setListEntry(next);
    showToast("Added to list");
  };

  if (error) {
    return (
      <div className="flex min-h-[60vh] flex-col items-center justify-center gap-3 px-4 text-center">
        <p className="text-lg font-medium">This anime could not be loaded</p>
        <p className="text-sm text-txt2">{error}</p>
        <PillButton onClick={() => router.push("/")}>Back to home</PillButton>
      </div>
    );
  }

  if (!detail) {
    return (
      <div className="mx-auto max-w-[900px] px-2 sm:px-4">
        <div className="skeleton aspect-video w-full rounded-none" />
        <div className="px-3 pt-4">
          <div className="skeleton h-5 w-3/4 rounded" />
          <div className="skeleton mt-2 h-4 w-1/2 rounded" />
        </div>
      </div>
    );
  }

  const title = titleOf(detail);
  const rank = null; // trending rank computed on home only
  const infoHandle = (detail.studiosList[0] || detail.studio || title).toLowerCase().replace(/[^a-z0-9]/g, "");
  const infoDate = detail.startDate?.year ? startDateLabel(detail.startDate) : "recently";

  return (
    <div ref={scrollRef} className="mx-auto max-w-[900px] pb-8" onScroll={() => setShowTop((scrollRef.current?.scrollTop || 0) > 500)}>
      {/* player */}
      <div className="relative">
        {selected ? (
          settings.playerEngine === "desuka" ? (
            <DesukaPlayer
              media={detail}
              ep={ep}
              totalEps={total}
              source={selected.source}
              altSources={altSources}
              theater={false}
              onTheater={() => {}}
              onNextEp={() => ep < total && goEp(ep + 1)}
              onPrevEp={() => ep > 1 && goEp(ep - 1)}
              mobile
              servers={servers}
              serverId={serverId}
              onPickServer={pickServer}
              onPlaybackError={handlePlaybackError}
              onAudioPick={switchAudio}
              onGoEp={goEp}
              intro={selected.intro}
              outro={selected.outro}
              resumeAt={resumeAtRef.current}
              serversLoading={resolving}
            />
          ) : (
            <Player
              media={detail}
              ep={ep}
              totalEps={total}
              source={selected.source}
              altSources={altSources}
              theater={false}
              onTheater={() => {}}
              onNextEp={() => ep < total && goEp(ep + 1)}
              onPrevEp={() => ep > 1 && goEp(ep - 1)}
              mobile
              servers={servers}
              serverId={serverId}
              onPickServer={pickServer}
              onPlaybackError={handlePlaybackError}
              onAudioPick={switchAudio}
              onGoEp={goEp}
              intro={selected.intro}
              outro={selected.outro}
              resumeAt={resumeAtRef.current}
              serversLoading={resolving}
            />
          )
        ) : (
          <div className="relative aspect-video w-full overflow-hidden rounded-none bg-black">
            {detail?.cover && (
              // eslint-disable-next-line @next/next/no-img-element
              <img src={detail.cover} alt="" className="absolute inset-0 h-full w-full object-cover opacity-40" draggable={false} />
            )}
            <div className="absolute inset-0 flex flex-col items-center justify-center gap-3">
              <span className="h-9 w-9 animate-spin rounded-full border-[3px] border-white/25 border-t-white" />
              <p className="text-xs font-medium text-white/80">Starting playback…</p>
            </div>
          </div>
        )}
      </div>

      <div className="px-3 sm:px-4">
        {/* title — tapping opens the description sheet (YouTube watch-page parity) */}
        <button
          onClick={() => {
            haptic();
            setDescOpen(true);
          }}
          className="mt-3 block w-full text-left"
        >
          <h1 className="line-clamp-2-fix text-[17px] font-semibold leading-snug">{title}: Episode {ep}</h1>
        </button>

        {/* single-line info strip: @handle likes views date #tags — more */}
        <button
          onClick={() => {
            haptic();
            setDescOpen(true);
          }}
          className="mt-1 block w-full text-left"
        >
          <p className="truncate text-[13px] leading-snug text-txt2">
            <span className="font-medium text-txt">@{infoHandle}</span> {detail.favourites ? `${compactNumber(detail.favourites)} likes ` : ""}
            {compactNumber(detail.popularity)} views {infoDate} {detail.genres.slice(0, 2).map((g) => `#${g.replace(/\s+/g, "")}`).join(" ")} <span className="font-medium text-txt">{tLang("watch_more_info")}</span>
          </p>
        </button>

        {/* action row: avatar + list pill + icon buttons (YouTube watch-page parity) */}
        <div className="mt-3 flex items-center gap-1">
          <Link href={`/anime?id=${detail.id}`} className="shrink-0 pl-1" aria-label="Series details">
            <span className="relative block h-[38px] w-[38px] overflow-hidden rounded-full bg-surface2">
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img src={detail.cover} alt="" className="absolute inset-0 h-full w-full object-cover" draggable={false} />
            </span>
          </Link>
          <SaveToList media={detail} compact onChange={(e) => setListEntry(e)} />
          <button onClick={() => setLike("like")} className="ml-auto rounded-full p-2.5 hover:bg-surface2" aria-label="Like">
            <ThumbsUp size={20} fill={liked === "like" ? "currentColor" : "none"} />
          </button>
          <button onClick={() => setLike("dislike")} className="rounded-full p-2.5 hover:bg-surface2" aria-label="Dislike">
            <ThumbsDown size={20} fill={liked === "dislike" ? "currentColor" : "none"} />
          </button>
          <button onClick={() => setShareSheet(true)} className="rounded-full p-2.5 hover:bg-surface2" aria-label="Share">
            <Share2 size={20} />
          </button>
          <button
            onClick={() => {
              haptic();
              setDlSheet(true);
            }}
            className="rounded-full p-2.5 hover:bg-surface2"
            aria-label="Download"
          >
            <Download size={20} />
          </button>
          <button onClick={() => setCommentsOpen((c) => !c)} className="rounded-full p-2.5 hover:bg-surface2" aria-label="Comments">
            <MessageSquareText size={20} />
          </button>
        </div>

        {/* functional chips: audio lane + server (anime-specific, YouTube-style pills) */}
        <div className="no-scrollbar mt-2.5 flex gap-2 overflow-x-auto pb-1">
          <button onClick={() => setAudioSheet(true)} className="flex shrink-0 items-center gap-1.5 rounded-full bg-surface px-3.5 py-2 text-[13px] font-medium hover:bg-surface2">
            <Volume2 size={16} /> {tLang("watch_audio")} • {actualAudio}
          </button>
          <button onClick={() => setServerSheet(true)} className="flex shrink-0 items-center gap-1.5 rounded-full bg-surface px-3.5 py-2 text-[13px] font-medium hover:bg-surface2">
            <Antenna size={16} /> {tLang("watch_server")} • {selected?.label || "Auto"}
          </button>
        </div>

        {/* tabs — scroll away with the content (no pinning), like YouTube:
            every action row disappears when you scroll down */}
        <div className="watch-tabs no-scrollbar -mx-3 mt-3 flex gap-2 overflow-x-auto bg-bg px-3 py-2 sm:-mx-4 sm:px-4">
          {(
            [
              { id: "episodes", label: tLang("watch_episodes") },
              { id: "watch-order", label: tLang("watch_watch_order") },
              { id: "more", label: tLang("watch_more") },
            ] as const
          ).map((t) => (
            <button
              key={t.id}
              onClick={() => {
                haptic();
                setTab(t.id);
              }}
              className={`shrink-0 rounded-full px-4 py-1.5 text-[13px] font-medium ${tab === t.id ? "bg-txt text-bg" : "bg-surface text-txt hover:bg-surface2"}`}
            >
              {t.label}
            </button>
          ))}
        </div>

        {/* tab panels */}
        {tab === "episodes" && (
          <div className="mt-1 divide-y divide-line">
            {Array.from({ length: total }, (_, i) => i + 1).map((n) => {
              const p = progressMap[n];
              const epTitle = detail.streamingEpisodes?.[n - 1]?.title?.replace(/^Episode\s+\d+\s*[-–:]?\s*/i, "") || `Episode ${n}`;
              const hidden = settings.hideSpoilers && (!p || p.position / Math.max(1, p.duration) < 0.8) && n !== ep;
              return (
                <div key={n} className="flex items-center gap-3 py-3">
                  <Link href={`/watch?v=${mediaId}&ep=${n}`} onClick={() => haptic()} className="relative aspect-video w-[150px] shrink-0 overflow-hidden rounded-xl bg-surface2 sm:w-[170px]">
                    {/* eslint-disable-next-line @next/next/no-img-element */}
                    {!hidden && (
                      <img
                        src={detail.streamingEpisodes?.[n - 1]?.thumbnail || detail.cover}
                        alt=""
                        loading="lazy"
                        className="absolute inset-0 h-full w-full object-cover"
                      />
                    )}
                    {hidden && (
                      <span className="absolute inset-0 flex items-center justify-center bg-black/85 text-[11px] font-medium text-white">Episode {n}</span>
                    )}
                    <span className="absolute bottom-1 right-1 rounded bg-black/80 px-1 py-0.5 text-[10px] font-semibold text-white">EP {n}</span>
                    {p && p.duration > 0 && (
                      <span className="absolute bottom-0 left-0 right-0 h-[3px] bg-white/30">
                        <span className="block h-full bg-txt" style={{ width: `${Math.min(100, (p.position / p.duration) * 100)}%` }} />
                      </span>
                    )}
                  </Link>
                  <Link href={`/watch?v=${mediaId}&ep=${n}`} className="min-w-0 flex-1">
                    <p className={`line-clamp-2-fix text-[14px] font-medium leading-snug ${n === ep ? "text-txt" : ""}`}>{hidden ? `Episode ${n}` : epTitle}</p>
                    <p className="mt-0.5 text-xs text-txt2">
                      {p ? `${Math.round((p.duration - p.position) / 60)} min left` : n <= ep ? "Watched" : `Episode ${n}`}
                    </p>
                  </Link>
                  <button onClick={() => setKebabEp(n)} className="rounded-full p-2 text-txt2 hover:bg-surface2" aria-label={`Episode ${n} options`}>
                    <MoreVertical size={18} />
                  </button>
                </div>
              );
            })}
          </div>
        )}

        {tab === "watch-order" &&
          (orderLoading ? (
            <div className="flex flex-col gap-3 pt-2">
              {Array.from({ length: 4 }).map((_, i) => (
                <div key={i} className="flex gap-3">
                  <div className="skeleton h-16 w-11 rounded-lg" />
                  <div className="flex-1 py-1">
                    <div className="skeleton h-4 w-3/4 rounded" />
                  </div>
                </div>
              ))}
            </div>
          ) : order.length === 0 ? (
            <p className="py-14 text-center text-sm text-txt2">Watch order is not available for this anime yet.</p>
          ) : (
            <div className="divide-y divide-line">
              {order.map((m, i) => (
                <Link key={m.id} href={`/watch?v=${m.id}&ep=1`} className="flex items-center gap-3 py-3">
                  <span className="w-8 text-lg font-bold text-txt2">#{i + 1}</span>
                  <div className="relative h-16 w-11 shrink-0 overflow-hidden rounded-lg bg-surface2">
                    {/* eslint-disable-next-line @next/next/no-img-element */}
                    <img src={m.cover} alt="" loading="lazy" className="absolute inset-0 h-full w-full object-cover" />
                  </div>
                  <div className="min-w-0 flex-1">
                    <p className="line-clamp-2-fix text-[14px] font-medium leading-snug">{titleOf(m)}</p>
                    <p className="mt-0.5 text-xs text-txt2">
                      {formatLabel(m.format)} • {m.episodes ? `${m.episodes} ep` : "1 Ep"} {m.seasonYear || ""}
                    </p>
                  </div>
                </Link>
              ))}
            </div>
          ))}

        {tab === "more" && (
          <div className="mt-2 grid grid-cols-2 gap-x-3 gap-y-5 sm:grid-cols-3">
            {detail.recommendations.map((m) => (
              <Link key={m.id} href={`/watch?v=${m.id}&ep=1`} className="block">
                <div className="relative aspect-[2/3] overflow-hidden rounded-xl bg-surface2">
                  {/* eslint-disable-next-line @next/next/no-img-element */}
                  <img src={m.cover} alt={titleOf(m)} loading="lazy" className="absolute inset-0 h-full w-full object-cover" />
                </div>
                <p className="mt-1.5 line-clamp-2-fix text-[13px] font-medium leading-snug">{titleOf(m)}</p>
                <p className="text-xs text-txt2">{formatLabel(m.format)} {m.seasonYear || ""}</p>
              </Link>
            ))}
            {detail.recommendations.length === 0 && <p className="col-span-full py-10 text-center text-sm text-txt2">Nothing is available here yet.</p>}
          </div>
        )}

        {commentsOpen && <Comments mediaId={mediaId} ep={ep} />}
      </div>

      {/* go to top */}
      {showTop && (
        <button
          onClick={() => scrollRef.current?.scrollTo({ top: 0, behavior: "smooth" })}
          className="fixed bottom-24 right-4 z-40 flex items-center gap-1.5 rounded-full bg-surface px-4 py-2 text-xs font-medium shadow-lg md:bottom-8"
        >
          <ChevronUp size={16} /> Top
        </button>
      )}

      {/* ---------- sheets & dialogs ---------- */}
      <BottomSheet open={audioSheet} onClose={() => setAudioSheet(false)} title="Audio track">
        <p className="pb-2 text-sm text-txt2">
          Playing {actualAudio} on {selected?.label || "Auto"} • availability per server.
        </p>
        {(["sub", "hardsub", "dub"] as const).map((l) => {
          const available = l === "dub" ? dubAvailable : l === "hardsub" ? hardAvailable : subAvailable;
          const label = l === "sub" ? "Sub (Japanese)" : l === "hardsub" ? "Hardsub (Japanese)" : "Dub (English)";
          return (
            <button
              key={l}
              onClick={() => {
                updateAudio(l);
                setAudioSheet(false);
              }}
              className="flex w-full items-center justify-between px-1 py-3 text-left text-[15px] hover:bg-surface2"
            >
              <span>
                {label}
                {!available && <span className="ml-2 text-xs text-txt2">— not found for this episode, staying on what plays</span>}
              </span>
              {settings.audioLang === l && <span className="font-bold">✓</span>}
            </button>
          );
        })}
      </BottomSheet>

      <BottomSheet open={serverSheet} onClose={() => setServerSheet(false)} title="Server">
        <button
          onClick={() => {
            pickServer("");
            setServerSheet(false);
            showToast("Server: Auto");
          }}
          className="flex w-full items-center justify-between px-1 py-3 text-left text-[15px] hover:bg-surface2"
        >
          {tLang("watch_auto")}
          {!serverId && <span className="font-bold">✓</span>}
        </button>
        {servers.map((s) => (
          <button
            key={s.id}
            onClick={() => {
              pickServer(s.id);
              setServerSheet(false);
              showToast(`Server: ${s.label}`);
            }}
            className="flex w-full items-center justify-between gap-3 px-1 py-3 text-left text-[15px] hover:bg-surface2"
          >
            <span className="block min-w-0 flex-1 truncate">{s.label}</span>
            {selected?.id === s.id && <span className="font-bold">✓</span>}
          </button>
        ))}
        {servers.length === 0 && (
          <div className="px-1 py-3">
            <p className="text-sm text-txt2">{resolving ? tLang("watch_preparing") : tLang("watch_servers_auto")}</p>
          </div>
        )}
      </BottomSheet>

      {/* dark-glass download sheet — batch queue + audio/subtitle picker */}
      <BottomSheet open={dlSheet} onClose={() => setDlSheet(false)} title={`${tLang("dl_title")} — EP ${ep}`} glass>
        {/* queue size */}
        <p className="mb-2 text-[13px] font-medium">{tLang("dl_queue")}</p>
        <div className="flex flex-wrap gap-2">
          {([
            { id: "1", label: tLang("dl_queue_1") },
            { id: "5", label: tLang("dl_queue_5") },
            { id: "season", label: tLang("dl_queue_season") },
          ] as const).map((q) => (
            <button
              key={q.id}
              onClick={() => setDlQueue(q.id)}
              className={`rounded-full px-4 py-2 text-sm font-medium ${dlQueue === q.id ? "bg-txt text-bg" : "bg-surface hover:bg-surface2"}`}
            >
              {q.label}
            </button>
          ))}
        </div>

        {/* storage */}
        <p className="mb-2 mt-4 text-[13px] font-medium">{tLang("dl_storage")}</p>
        <div className="flex gap-2">
          {(["internal", "external"] as const).map((st) => (
            <button
              key={st}
              onClick={() => setDlStorage(st)}
              className={`flex flex-1 items-center justify-center rounded-full px-4 py-2.5 text-sm font-medium capitalize ${dlStorage === st ? "bg-txt text-bg" : "bg-surface hover:bg-surface2"}`}
            >
              {tLang(st === "internal" ? "dl_internal" : "dl_external")}
            </button>
          ))}
        </div>

        {/* quality — 1080p / 720p / 480p / best */}
        <p className="mb-2 mt-4 text-[13px] font-medium">{tLang("dl_quality")}</p>
        <div className="flex flex-wrap gap-2">
          {["1080p", "720p", "480p", "auto"].map((qq) => (
            <button
              key={qq}
              onClick={() => setDlQuality(qq)}
              className={`rounded-full px-4 py-2 text-sm font-medium ${dlQuality === qq ? "bg-txt text-bg" : "bg-surface hover:bg-surface2"}`}
            >
              {qq === "auto" ? tLang("dl_best") : qq}
            </button>
          ))}
        </div>

        {/* audio language */}
        <p className="mb-2 mt-4 text-[13px] font-medium">{tLang("dl_audio_pref")}</p>
        <div className="flex flex-wrap gap-2">
          {([
            { id: "sub", label: "Sub" },
            { id: "hardsub", label: "Hardsub" },
            { id: "dub", label: "Dub" },
            { id: "both", label: tLang("dl_both") },
          ] as const).map((l) => (
            <button
              key={l.id}
              onClick={() => setDlAudio(l.id)}
              className={`rounded-full px-4 py-2 text-sm font-medium ${dlAudio === l.id ? "bg-txt text-bg" : "bg-surface hover:bg-surface2"}`}
            >
              {l.label}
            </button>
          ))}
        </div>
        {dlAudio === "both" && <p className="mt-1.5 text-xs text-txt2">When servers carry both lanes, the dub and the sub are queued together — with the selected subtitles.</p>}

        {/* subtitles */}
        <p className="mb-2 mt-4 text-[13px] font-medium">{tLang("dl_subs_pref")}</p>
        <div className="flex flex-wrap gap-2">
          {([
            { id: "original", label: tLang("dl_sub_orig") },
            { id: "english", label: "English" },
            { id: "japanese", label: "日本語" },
            { id: "off", label: tLang("dl_sub_off") },
          ] as const).map((s2) => (
            <button
              key={s2.id}
              onClick={() => setDlSubs(s2.id)}
              className={`rounded-full px-4 py-2 text-sm font-medium ${dlSubs === s2.id ? "bg-txt text-bg" : "bg-surface hover:bg-surface2"}`}
            >
              {s2.label}
            </button>
          ))}
        </div>

        <div className="mt-5 flex gap-2">
          {downloaded && (
            <PillButton
              className="flex-1"
              onClick={async () => {
                await removeDownload(`${mediaId}:${ep}`);
                setDownloaded(null);
                setDlSheet(false);
                showToast(tLang("dl_removed"));
              }}
            >
              {tLang("dl_delete")}
            </PillButton>
          )}
          <PillButton primary className="flex-1" onClick={() => (dlQueue === "1" ? doDownload() : doDownloadBatch())}>
            {downloaded ? tLang("dl_redownload") : tLang("dl_start")}
          </PillButton>
        </div>
        {dlQueue !== "1" && total > 1 && (
          <div className="mt-3">
            <PillButton className="w-full !py-3" disabled={dlAllBusy} onClick={() => doDownloadBatch()}>
              {dlAllBusy ? dlAllMsg || tLang("dl_queuing") : `${tLang("dl_all")} — ${dlQueue === "5" ? `EP ${ep}–${Math.min(total, ep + 4)}` : `${total} EP`}`}
            </PillButton>
          </div>
        )}
      </BottomSheet>

      {/* share sheet */}
      <BottomSheet open={shareSheet} onClose={() => setShareSheet(false)} title="Sharing text">
        <p className="rounded-xl bg-surface p-3 text-sm leading-relaxed">
          {`Check out this anime on ARCANE: ${typeof window !== "undefined" ? `${window.location.origin}/watch?v=${mediaId}&ep=${ep}` : ""}`}
        </p>
        <PillButton
          primary
          className="mt-3 w-full"
          onClick={async () => {
            const url = `${window.location.origin}/watch?v=${mediaId}&ep=${ep}`;
            const text = `Check out this anime on ARCANE: ${url}`;
            if (navigator.share) {
              try {
                await navigator.share({ title, text, url });
              } catch {
                /* dismissed */
              }
            } else {
              await navigator.clipboard.writeText(text);
              showToast("Address copied to clipboard!");
            }
            setShareSheet(false);
          }}
        >
          Share
        </PillButton>
      </BottomSheet>

      {/* description sheet (YouTube watch-page parity): opens from title or "more" */}
      <DescriptionSheet
        open={descOpen}
        onClose={() => setDescOpen(false)}
        title={title}
        detail={detail}
        total={total}
        inList={!!listEntry}
        onToggleList={async () => {
          if (listEntry) {
            await removeListEntry(detail.id);
            setListEntry(null);
            showToast(tLang("watch_remove_from_list"));
          } else {
            await addToList();
          }
        }}
        tLang={tLang}
      />

      {/* sign-in dialog for reactions */}
      {signIn && (
        <div className="fixed inset-0 z-[80] flex items-center justify-center bg-black/60 p-6">
          <div className="pop-in w-full max-w-sm rounded-3xl bg-surface p-5 text-center">
            <h3 className="text-lg font-semibold">Sign In</h3>
            <p className="mt-2 text-sm text-txt2">Sign in to like or dislike episodes.</p>
            <div className="mt-5 flex justify-center gap-2">
              <PillButton
                onClick={async () => {
                  await kvPut("reactionLocalOk", true);
                  setSignIn(false);
                  showToast("Reactions will be stored on this device");
                }}
              >
                Cancel
              </PillButton>
              <PillButton
                primary
                onClick={() => {
                  setSignIn(false);
                  router.push("/settings/connections");
                }}
              >
                Sign in
              </PillButton>
            </div>
          </div>
        </div>
      )}

      {/* episode kebab menu */}
      <BottomSheet open={kebabEp !== null} onClose={() => setKebabEp(null)} title={`Episode ${kebabEp ?? ""} options`}>
        <button
          onClick={() => {
            if (kebabEp) markWatched(kebabEp, true);
            setKebabEp(null);
          }}
          className="w-full px-1 py-3 text-left text-[15px] hover:bg-surface2"
        >
          {tLang("watch_mark_watched")}
        </button>
        <button
          onClick={() => {
            if (kebabEp) markWatched(kebabEp, false);
            setKebabEp(null);
          }}
          className="w-full px-1 py-3 text-left text-[15px] hover:bg-surface2"
        >
          {tLang("watch_mark_unwatched")}
        </button>
        <button
          onClick={() => {
            setKebabEp(null);
            setDlSheet(true);
          }}
          className="w-full px-1 py-3 text-left text-[15px] hover:bg-surface2"
        >
          Download
        </button>
        <button
          onClick={() => {
            setKebabEp(null);
            setShareSheet(true);
          }}
          className="w-full px-1 py-3 text-left text-[15px] hover:bg-surface2"
        >
          Share
        </button>
      </BottomSheet>
    </div>
  );

  // helpers referenced above (kept after return via closures)
  function updateAudio(lang: "sub" | "hardsub" | "dub") {
    useSettings.getState().update({ audioLang: lang });
    const label = lang === "sub" ? "Sub (Japanese)" : lang === "hardsub" ? "Hardsub (Japanese)" : "Dub (English)";
    showToast(`Audio: ${label}`);
  }
}

export default function WatchPage() {
  return (
    <Suspense fallback={<div className="mx-auto mt-6 px-4"><div className="skeleton aspect-video w-full max-w-[900px] rounded-none" /></div>}>
      <WatchPageInner />
    </Suspense>
  );
}
void Gauge;
