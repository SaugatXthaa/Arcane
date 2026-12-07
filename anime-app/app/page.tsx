"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { ChevronRight, Flame, Captions, Loader2 } from "lucide-react";
import ChipBar, { type Chip } from "@/components/ChipBar";
import PullToRefresh from "@/components/PullToRefresh";
import UpdateBanner from "@/components/UpdateBanner";
import { getHome, getEpisodeFeed, getFeedPage, searchMedia, titleOf, currentSeason, type HomeData, type AiringScheduleItem } from "@/lib/anilist";
import type { Media, HistoryEntry } from "@/lib/types";
import { getHistory } from "@/lib/db";
import { useSettings } from "@/lib/stores";
import { tFor } from "@/lib/i18n";
import { compactNumber, timeAgo, formatSeconds, formatLabel, haptic } from "@/lib/format";
import { prefetchServers } from "@/lib/streams";
import { loadHomeSnapshot, saveHomeSnapshot, clearHomeSnapshot } from "@/lib/homeCache";

const BASE_GENRES = ["All", "Action", "Adventure", "Comedy", "Drama", "Fantasy", "Horror", "Romance", "Sci-Fi", "Sports", "Slice of Life", "Supernatural", "Mystery", "Thriller", "Music"];

function shuffle<T>(arr: T[]): T[] {
  const a = [...arr];
  for (let i = a.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [a[i], a[j]] = [a[j], a[i]];
  }
  return a;
}

/** Round channel avatar with the anime's own cover image (YouTube-style). */
function CoverAvatar({ m, size = 36 }: { m: Media; size?: number }) {
  return (
    <span
      className="relative block shrink-0 overflow-hidden rounded-full bg-surface2"
      style={{ width: size, height: size }}
    >
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img src={m.cover} alt="" loading="lazy" className="absolute inset-0 h-full w-full object-cover" draggable={false} />
    </span>
  );
}

function HeroBanner({ item }: { item: AiringScheduleItem }) {
  const m = item.media;
  const s = useSettings((st) => st.settings);
  const ago = Date.now() - item.airingAt * 1000;
  const mins = Math.floor(ago / 60000);
  const agoLabel = mins < 1 ? "just now" : mins < 60 ? `${mins} mins ago` : mins < 24 * 60 ? `${Math.floor(mins / 60)} hour${Math.floor(mins / 60) === 1 ? "" : "s"} ago` : `${Math.floor(mins / 1440)} days ago`;
  return (
    <section className={`mb-5 px-1 ${s.ambientMode ? "ambient" : ""}`}>
      <Link href={`/watch?v=${m.id}&ep=${item.episode}`} onClick={() => { haptic(); prefetchServers(m.id, item.episode); }} className="group block">
        <div className="relative aspect-video w-full overflow-hidden rounded-2xl bg-black">
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img
            src={m.banner || m.cover}
            alt={titleOf(m)}
            className="absolute inset-0 h-full w-full object-cover object-center"
          />
          <div className="absolute inset-0 bg-gradient-to-t from-black/70 via-black/10 to-black/30" />
          <div className="absolute right-3 top-3 flex items-center gap-2">
            <span className="flex items-center gap-1 rounded-full bg-black/70 px-2 py-1 text-xs font-medium text-white">
              <Captions size={13} /> CC
            </span>
          </div>
          <span className="absolute bottom-3 right-3 rounded-full bg-black/70 px-2 py-1 text-xs font-semibold text-white">EP {item.episode}</span>
        </div>
      </Link>
      <div className="mt-3 flex gap-3">
        <Link href={`/anime?id=${m.id}`} aria-label="Series details" className="shrink-0">
          <CoverAvatar m={m} size={38} />
        </Link>
        <div className="min-w-0 flex-1">
          <h2 className="line-clamp-2-fix text-[16px] font-semibold leading-snug">
            {titleOf(m)}: Episode {item.episode}
          </h2>
          <p className="mt-0.5 truncate text-[13px] text-txt2">
            {m.studio || "Unknown studio"} • {compactNumber(m.popularity)} views • {agoLabel}
          </p>
        </div>
      </div>
    </section>
  );
}

/** Episode feed rows: thumbnail + EP badge, title, studio, time ago */
function FeedRow({ item }: { item: AiringScheduleItem }) {
  const m = item.media;
  const s = useSettings((st) => st.settings);
  const ago = Date.now() - item.airingAt * 1000;
  return (
    <Link href={`/watch?v=${m.id}&ep=${item.episode}`} onClick={() => { haptic(); prefetchServers(m.id, item.episode); }} className="flex gap-3 px-1 py-3">
      <div className="relative aspect-video w-[150px] shrink-0 overflow-hidden rounded-xl bg-surface2 sm:w-[180px]">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img src={m.cover} alt={titleOf(m)} loading="lazy" className="absolute inset-0 h-full w-full object-cover" />
        <span className="absolute bottom-1 right-1 rounded bg-black/80 px-1 py-0.5 text-[10px] font-semibold text-white">EP {item.episode}</span>
        {s.hideSpoilers && <span className="absolute inset-0 flex items-center justify-center bg-black/80 text-xs font-medium text-white">Episode {item.episode}</span>}
      </div>
      <div className="min-w-0 flex-1">
        <h3 className="line-clamp-2-fix text-[15px] font-medium leading-snug">
          {s.hideSpoilers ? `${titleOf(m)}: Episode ${item.episode}` : `${titleOf(m)}: Episode ${item.episode}`}
        </h3>
        <p className="mt-1 truncate text-xs text-txt2">{m.studio || "Unknown studio"}</p>
        <p className="text-xs text-txt2">
          {Math.max(1, Math.floor(ago / 60000)) < 60 ? `${Math.max(1, Math.floor(ago / 60000))} mins ago` : Math.floor(ago / 3600000) < 24 ? `${Math.floor(ago / 3600000)} hours ago` : `${Math.floor(ago / 86400000)} days ago`}
          {m.format ? ` • ${formatLabel(m.format)}` : ""}
        </p>
      </div>
    </Link>
  );
}

/** YouTube-style video box: 16:9 thumbnail, then round cover avatar + title + meta */
function VideoCard({ m, rank, href }: { m: Media; rank?: number; href?: string }) {
  return (
    <Link href={href || `/watch?v=${m.id}`} onClick={() => { haptic(); prefetchServers(m.id, 1); }} className="group block min-w-0">
      <div className="relative aspect-video w-full overflow-hidden rounded-xl bg-surface2">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img
          src={m.banner || m.cover}
          alt={titleOf(m)}
          loading="lazy"
          className="absolute inset-0 h-full w-full object-cover object-center transition-transform duration-300 group-hover:scale-[1.03]"
          draggable={false}
        />
        {m.status === "RELEASING" && (
          <span className="absolute left-2 top-2 rounded bg-black/70 px-1.5 py-0.5 text-[10px] font-semibold text-white">AIRING</span>
        )}
        {rank != null && rank < 10 && (
          <span className="absolute left-0 top-0 rounded-br-lg bg-txt px-1.5 py-0.5 text-[10px] font-bold text-bg">#{rank + 1}</span>
        )}
        <span className="absolute bottom-1 right-1 rounded bg-black/80 px-1 py-0.5 text-[10px] font-semibold text-white">
          {m.episodes ? `${m.episodes} EP` : m.format === "MOVIE" ? "Movie" : "Airing"}
        </span>
      </div>
      <div className="mt-2.5 flex gap-3">
        <Link href={`/anime?id=${m.id}`} aria-label="Series details" className="mt-0.5 shrink-0">
          <CoverAvatar m={m} />
        </Link>
        <div className="min-w-0 flex-1">
          <h3 className="line-clamp-2-fix text-[14px] font-medium leading-snug">{titleOf(m)}</h3>
          <p className="mt-0.5 truncate text-xs text-txt2">{m.studio || "Unknown Studio"}</p>
          <p className="text-xs text-txt2">
            {compactNumber(m.popularity)} views
            {m.seasonYear ? ` • ${m.seasonYear}` : ""}
          </p>
        </div>
      </div>
    </Link>
  );
}

/** Watch history horizontal card with progress bar + minutes left */
function HistoryCard({ h }: { h: HistoryEntry }) {
  const pct = Math.min(100, (h.position / (h.duration || 1)) * 100);
  const minsLeft = Math.max(1, Math.round((h.duration - h.position) / 60));
  return (
    <Link href={`/watch?v=${h.mediaId}&ep=${h.ep}`} onClick={() => haptic()} className="w-[200px] shrink-0 sm:w-[240px]">
      <div className="relative">
        <div className="relative aspect-video overflow-hidden rounded-xl bg-surface2">
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img src={h.cover} alt={h.title} loading="lazy" className="absolute inset-0 h-full w-full object-cover" />
          <span className="absolute bottom-1 right-1 rounded bg-black/80 px-1 py-0.5 text-xs font-medium text-white">{formatSeconds(h.duration || 0)}</span>
          <span className="absolute bottom-0 left-0 right-0 h-[3px] bg-white/30">
            <span className="block h-full bg-txt" style={{ width: `${pct}%` }} />
          </span>
        </div>
      </div>
      <h3 className="mt-2 truncate text-sm font-medium">{h.ep > 1 ? `Episode ${h.ep}` : h.title}</h3>
      <p className="truncate text-xs text-txt2">{h.title}</p>
      <p className="text-xs text-txt2">Episode {h.ep} • {minsLeft} min left</p>
    </Link>
  );
}

function SectionHeader({ title, href, flame }: { title: string; href?: string; flame?: boolean }) {
  return (
    <div className="mb-2 flex items-center justify-between px-1">
      <h2 className="flex items-center gap-2 text-[17px] font-bold">
        {flame && <Flame size={18} className="text-txt" />}
        {title}
      </h2>
      {href && (
        <Link href={href} className="flex items-center text-xs font-medium text-txt2 hover:text-txt">
          View all <ChevronRight size={14} />
        </Link>
      )}
    </div>
  );
}

function HomePage() {
  const [home, setHome] = useState<HomeData | null>(null);
  const [feed, setFeed] = useState<AiringScheduleItem[]>([]);
  const [chip, setChip] = useState("All");
  const [filtered, setFiltered] = useState<Media[] | null>(null);
  const [loadingChip, setLoadingChip] = useState(false);
  const [continueEntries, setContinueEntries] = useState<HistoryEntry[]>([]);
  const [more, setMore] = useState<Media[]>([]); // endless feed
  const [feedPage, setFeedPage] = useState(0);
  const [feedLoading, setFeedLoading] = useState(false);
  const sentinelRef = useRef<HTMLDivElement>(null);
  const { settings } = useSettings();
  const adult = settings.adultEcchi;
  const t = tFor(settings.language);

  // YOUTUBE HOME RULE: the feed is assembled ONCE per app session and the
  // exact same snapshot is shown on every tab switch — it re-randomizes only
  // when the app is fully refreshed (sessionStorage is wiped) or when the
  // user pulls down to refresh (refreshHome()).
  useEffect(() => {
    const snap = loadHomeSnapshot();
    // A snapshot must carry REAL content: failed sessions saved empty arrays
    // and the empty snapshot then short-circuited every later load (all-tab
    // skeletons forever until sessionStorage was wiped by hand).
    const hasContent =
      !!snap &&
      snap.adult === adult &&
      Object.values(snap.home || {}).some((v) => Array.isArray(v) && v.length > 0);
    if (hasContent) {
      setHome(snap.home);
      setFeed(snap.feed);
      setContinueEntries(snap.continueEntries);
      return;
    }
    clearHomeSnapshot();
    refreshHome();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [adult]);

  const refreshHome = useCallback(() => {
    getHome(adult).then((h) => {
      const shuffled = {
        trending: shuffle(h.trending),
        airing: shuffle(h.airing),
        season: shuffle(h.season),
        upcoming: shuffle(h.upcoming),
        popular: shuffle(h.popular),
        top: h.top, // Top 10 keeps its ranking
      };
      setHome(shuffled);
      saveHomeSnapshot({ home: shuffled, feed: feedRef.current, continueEntries: continueRef.current, adult });
    }).catch(() => setHome(null));
    getEpisodeFeed(72, adult)
      .then((items) => {
        // dedupe by media id (keep the latest episode per anime)
        const seen = new Set<number>();
        const next = shuffle(items.filter((i) => (seen.has(i.media.id) ? false : (seen.add(i.media.id), true)))).slice(0, 24);
        setFeed(next);
        feedRef.current = next;
        saveHomeSnapshot({ home: homeRef.current, feed: next, continueEntries: continueRef.current, adult });
      })
      .catch(() => setFeed([]));
    getHistory().then((h) => {
      const next = h.slice(0, 12);
      setContinueEntries(next);
      continueRef.current = next;
      saveHomeSnapshot({ home: homeRef.current, feed: feedRef.current, continueEntries: next, adult });
    });
  }, [adult]);

  // refs keep the snapshot writer consistent across async completions
  const homeRef = useRef<HomeData>({ trending: [], airing: [], season: [], upcoming: [], popular: [], top: [] });
  const feedRef = useRef<AiringScheduleItem[]>([]);
  const continueRef = useRef<HistoryEntry[]>([]);
  useEffect(() => {
    if (home) homeRef.current = home;
  }, [home]);
  useEffect(() => {
    feedRef.current = feed;
  }, [feed]);
  useEffect(() => {
    continueRef.current = continueEntries;
  }, [continueEntries]);

  const loadMore = useCallback(async () => {
    if (feedLoading) return;
    setFeedLoading(true);
    try {
      const next = feedPage + 1;
      const items = await getFeedPage(next, adult);
      setMore((prev) => {
        const seen = new Set(prev.map((m) => m.id));
        return [...prev, ...items.filter((m) => !seen.has(m.id))];
      });
      setFeedPage(next);
    } catch {
      /* stop silently */
    } finally {
      setFeedLoading(false);
    }
  }, [feedLoading, feedPage, adult]);

  // infinite scroll via sentinel
  useEffect(() => {
    const el = sentinelRef.current;
    if (!el) return;
    const io = new IntersectionObserver(
      (entries) => {
        if (entries.some((e) => e.isIntersecting)) loadMore();
      },
      { rootMargin: "800px" }
    );
    io.observe(el);
    return () => io.disconnect();
  }, [loadMore]);

  const hero = useMemo(() => feed[0] || null, [feed]);

  const chips: Chip[] = BASE_GENRES.map((g) => ({ id: g, label: g === "All" ? t("home_all") : g }));

  const selectChip = async (id: string) => {
    setChip(id);
    if (id === "All") {
      setFiltered(null);
      return;
    }
    setLoadingChip(true);
    haptic();
    try {
      // adult ON → normal + adult content merged together (never adult-only)
      const base = { genre: id, sort: "POPULARITY_DESC" } as const;
      if (!adult) {
        const res = await searchMedia({ ...base, isAdult: false });
        setFiltered(res.media);
      } else {
        const [n, a] = await Promise.all([
          searchMedia({ ...base, isAdult: false }),
          searchMedia({ ...base, isAdult: true }),
        ]);
        const seen = new Set<number>();
        setFiltered([...n.media, ...a.media].filter((m) => (seen.has(m.id) ? false : (seen.add(m.id), true))));
      }
    } catch {
      setFiltered([]);
    } finally {
      setLoadingChip(false);
    }
  };

  const top10 = home?.top.slice(0, 10) || [];
  const seasonInfo = currentSeason();
  const seasonLabel = `${seasonInfo.season[0]}${seasonInfo.season.slice(1).toLowerCase()} ${seasonInfo.year}`;

  const onPullRefresh = useCallback(() => {
    // explicit refresh ONLY: wipe the session snapshot, re-fetch + re-shuffle
    clearHomeSnapshot();
    refreshHome();
  }, [refreshHome]);

  return (
    <div className="mx-auto max-w-[1300px] px-2 pt-1 sm:px-4 md:px-6">
      <PullToRefresh onRefresh={onPullRefresh} />
      <ChipBar chips={chips} active={chip} onSelect={selectChip} />
      <UpdateBanner />
      <div className="mt-1">
        {chip !== "All" ? (
          loadingChip ? (
            <GridSkeleton />
          ) : (
            <div className="grid grid-cols-1 gap-x-4 gap-y-7 sm:grid-cols-2 lg:grid-cols-3">
              {(filtered || []).map((m, i) => (
                <VideoCard key={m.id} m={m} />
              ))}
              {(filtered || []).length === 0 && <p className="col-span-full py-10 text-center text-sm text-txt2">{t("home_no_items")}</p>}
            </div>
          )
        ) : !home ? (
          <>
            <div className="skeleton aspect-video w-full rounded-2xl" />
            <GridSkeleton />
          </>
        ) : (
          <div className="flex flex-col gap-6">
            {hero && <HeroBanner item={hero} />}

            {continueEntries.length > 0 && (
              <section className="mb-1">
                <SectionHeader title={t("home_history")} href="/history" />
                <div className="no-scrollbar flex gap-3 overflow-x-auto pb-1">
                  {continueEntries.map((h) => (
                    <HistoryCard key={h.key} h={h} />
                  ))}
                </div>
              </section>
            )}

            <section className="mb-1">
              <SectionHeader title={t("home_trending")} flame />
              <div className="grid grid-cols-1 gap-x-4 gap-y-7 sm:grid-cols-2 lg:grid-cols-3">
                {home.trending.slice(0, 16).map((m, i) => (
                  <VideoCard key={m.id} m={m} />
                ))}
              </div>
            </section>

            {feed.length > 0 && (
              <section className="mb-1">
                <SectionHeader title={t("home_new_episodes")} />
                <div className="divide-y divide-line">
                  {feed.slice(0, 12).map((it) => (
                    <FeedRow key={`${it.media.id}:${it.episode}`} item={it} />
                  ))}
                </div>
              </section>
            )}

            <section className="mb-1">
              <SectionHeader title={t("home_popular")} />
              <div className="grid grid-cols-1 gap-x-4 gap-y-7 sm:grid-cols-2 lg:grid-cols-3">
                {home.popular.slice(0, 16).map((m) => (
                  <VideoCard key={m.id} m={m} />
                ))}
              </div>
            </section>

            <section className="mb-1">
              <SectionHeader title={t("home_top10")} />
              <div className="grid grid-cols-1 gap-x-4 gap-y-7 sm:grid-cols-2 lg:grid-cols-3">
                {top10.map((m, i) => (
                  <VideoCard key={m.id} m={m} rank={i} />
                ))}
              </div>
            </section>

            {/* endless feed: old, new and everything — YouTube-style */}
            <section className="mb-1">
              <SectionHeader title={t("home_discover")} />
              <div className="grid grid-cols-1 gap-x-4 gap-y-7 sm:grid-cols-2 lg:grid-cols-3">
                {more.map((m) => (
                  <VideoCard key={m.id} m={m} />
                ))}
              </div>
              {more.length === 0 && !feedLoading && (
                <div className="grid grid-cols-1 gap-x-4 gap-y-7 sm:grid-cols-2 lg:grid-cols-3">
                  {Array.from({ length: 6 }).map((_, i) => (
                    <div key={i}>
                      <div className="skeleton aspect-video w-full rounded-xl" />
                      <div className="skeleton mt-2 h-4 w-10/12 rounded" />
                    </div>
                  ))}
                </div>
              )}
            </section>

            <div ref={sentinelRef} className="flex items-center justify-center py-8">
              {feedLoading && <Loader2 size={22} className="animate-spin text-txt2" />}
            </div>

            <Footer />
          </div>
        )}
      </div>
    </div>
  );
}

function GridSkeleton() {
  return (
    <div className="grid grid-cols-1 gap-x-4 gap-y-7 sm:grid-cols-2 lg:grid-cols-3">
      {Array.from({ length: 8 }).map((_, i) => (
        <div key={i}>
          <div className="skeleton aspect-video w-full rounded-xl" />
          <div className="mt-2.5 flex gap-3">
            <div className="skeleton h-9 w-9 rounded-full" />
            <div className="flex-1">
              <div className="skeleton h-4 w-11/12 rounded" />
              <div className="skeleton mt-1.5 h-3 w-2/3 rounded" />
            </div>
          </div>
        </div>
      ))}
    </div>
  );
}

function Footer() {
  return (
    <footer className="mb-4 mt-6 border-t border-line px-1 py-6 text-xs leading-relaxed text-txt2">
      <p className="mb-1 font-medium text-txt">ARCANE</p>
      <p>
        ARCANE does not host, upload, or store any video content. Streams come from the providers you configure. Anime titles, artwork, and
        metadata are fetched from the public AniList and MyAnimeList catalogs and belong to their respective owners.
      </p>
      <p className="mt-2">Catalog metadata: AniList API • MyAnimeList — your lists, history and settings stay on this device.</p>
    </footer>
  );
}

export default HomePage;

