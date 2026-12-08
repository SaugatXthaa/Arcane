"use client";

import { Suspense, useCallback, useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { BookOpen, Download, History, Library, Loader2, Search, Settings, Sparkles, X, Bell } from "lucide-react";
import { browseSource, searchAllSources, searchSource, fetchDetails, fetchCatalog, type MangaCard, type MangaSourceRow, type MangaDetails, type MangaApiError, type MangaChapterRow } from "@/lib/manga/client";
import { getMangaHistory, getMangaLibrary, getMangaDownloadedChapters, getMangaStats, type MangaHistoryEntry, type MangaLibEntry, type MangaDownloadedChapter, type MangaStatEntry } from "@/lib/db";
import { subscribeMangaDownloads, hydrateMangaQueue, queueMangaChapters, type MangaDownloadTask } from "@/lib/manga/downloads";
import { useSettings, useUI } from "@/lib/stores";
import { tFor } from "@/lib/i18n";
import { haptic } from "@/lib/format";
import { DEFAULT_SOURCE } from "@/lib/manga/client";

type Tab = "explore" | "history" | "library" | "suggestions" | "updates";

function Cover({ m, onClick, badge }: { m: MangaCard; onClick: () => void; badge?: string }) {
  return (
    <button onClick={onClick} className="group block min-w-0 text-left">
      <div className="relative aspect-[2/3] w-full overflow-hidden rounded-xl bg-surface2">
        {m.cover ? (
          // eslint-disable-next-line @next/next/no-img-element
          <img src={m.cover} alt={m.title} loading="lazy" className="absolute inset-0 h-full w-full object-cover transition-transform duration-300 group-hover:scale-[1.03]" draggable={false} />
        ) : (
          <div className="absolute inset-0 flex items-center justify-center"><BookOpen size={22} className="text-txt2" /></div>
        )}
        {m.rating != null && m.rating > 0 && (
          <span className="absolute right-1 top-1 flex items-center gap-0.5 rounded bg-black/70 px-1 py-0.5 text-[10px] font-semibold text-white">
            ★ {m.rating.toFixed(1)}
          </span>
        )}
        {badge && (
          <span className="absolute bottom-1 right-1 rounded bg-brand px-1.5 py-0.5 text-[10px] font-bold text-bg">{badge}</span>
        )}
      </div>
      <p className="mt-1.5 line-clamp-2-fix text-[13px] font-medium leading-snug">{m.title}</p>
      {m.latestChapter ? <p className="text-[11px] text-txt2">Ch. {m.latestChapter}</p> : m.year ? <p className="text-xs text-txt2">{m.year}</p> : null}
    </button>
  );
}

function MangaPageInner() {
  const lang = useSettings((s) => s.settings.language);
  const t = useMemo(() => tFor(lang), [lang]);
  const { settings, update } = useSettings();
  const showToast = useUI((s) => s.showToast);
  const params = useSearchParams();
  const detailId = params.get("id");
  const preSource = params.get("s") || "";

  const [tab, setTab] = useState<Tab>("explore");
  const [catalog, setCatalog] = useState<MangaSourceRow[]>([]);
  const [order, setOrder] = useState<"popular" | "latest" | "rating">("popular");
  const [sourceId, setSourceId] = useState(DEFAULT_SOURCE);
  const [items, setItems] = useState<MangaCard[] | null>(null);
  const [hasMore, setHasMore] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);
  const [query, setQuery] = useState("");
  const [searching, setSearching] = useState(false);
  const [multiResults, setMultiResults] = useState<Array<{ source: MangaSourceRow; rows: MangaCard[]; error?: string; challenge?: boolean }> | null>(null);
  const [altResults, setAltResults] = useState<Array<{ source: MangaSourceRow; row: MangaCard }> | null>(null);
  const [sourcePickerOpen, setSourcePickerOpen] = useState(false);
  const [history, setHistory] = useState<MangaHistoryEntry[]>([]);
  const [lib, setLib] = useState<MangaLibEntry[]>([]);
  const [stats, setStats] = useState<MangaStatEntry[]>([]);
  const [dlChapters, setDlChapters] = useState<MangaDownloadedChapter[]>([]);
  const [dlTasks, setDlTasks] = useState<MangaDownloadTask[]>([]);
  const adult = settings.adultEcchi;
  const incognito = settings.mangaIncognito;

  const langFilter = settings.mangaLangFilter;
  const catalogForLang = useMemo(() => {
    const pool = catalog.filter((s) => adult || !s.nsfw);
    if (langFilter === "all") return pool;
    return pool.filter((s) => s.lang === langFilter || (langFilter === "en" && s.lang.startsWith("en")));
  }, [catalog, adult, langFilter]);

  /* catalog + local shelves */
  useEffect(() => {
    // origin-aware client call (raw /api/... 404s inside the packaged shells)
    fetchCatalog(adult)
      .then(setCatalog)
      .catch(() => setCatalog([]));
    getMangaHistory().then(setHistory);
    getMangaLibrary().then(setLib);
    getMangaStats().then(setStats);
    getMangaDownloadedChapters().then(setDlChapters);
    void hydrateMangaQueue();
    const un = subscribeMangaDownloads(setDlTasks);
    const onShow = () => {
      getMangaHistory().then(setHistory);
      getMangaLibrary().then(setLib);
      getMangaStats().then(setStats);
      getMangaDownloadedChapters().then(setDlChapters);
    };
    window.addEventListener("focus", onShow);
    return () => {
      un();
      window.removeEventListener("focus", onShow);
    };
  }, [detailId]);

  /* browse the active source */
  const activeSource = catalogForLang.find((s) => s.id === sourceId) || catalog.find((s) => s.id === DEFAULT_SOURCE);
  // PAGE-TRACKED pagination (the "only some manga show" bug): the old loadMore
  // guessed the next page from items.length/20 — but sources return 24-60 rows
  // per page, so every page after the second SKIPPED a batch (32-row pages:
  // 64 items → page 4, page 3 never fetched). Track the real page instead.
  const pageRef = useRef(1);
  const load = useCallback(async () => {
    // one silent retry, then a graceful MangaDex fallback so a single broken
    // source never leaves the Explore grid blank (the "returned nothing" bug)
    let rows: MangaCard[] | null = null;
    let lastErr: MangaApiError | null = null;
    for (let attempt = 0; attempt < 2 && !rows; attempt++) {
      try {
        rows = await browseSource(sourceId, order, 1, adult);
      } catch (e) {
        lastErr = e as MangaApiError;
        await new Promise((r) => setTimeout(r, 500));
      }
    }
    if (rows && rows.length) {
      pageRef.current = 1;
      setItems(rows);
      setHasMore(rows.length >= 20);
      return;
    }
    if (rows) {
      // source answered but has nothing — surface it honestly
      setItems([]);
      setHasMore(false);
      if (sourceId !== DEFAULT_SOURCE) showToast(`${activeSource?.name || sourceId} has nothing to show`);
      return;
    }
    const err = lastErr;
    if (sourceId !== DEFAULT_SOURCE) {
      // fall back to the flagship source instead of a blank page
      showToast(`${activeSource?.name || sourceId} unavailable — showing MangaDex`);
      try {
        const fallback = await browseSource(DEFAULT_SOURCE, order, 1, adult);
        pageRef.current = 1;
        setSourceId(DEFAULT_SOURCE);
        setItems(fallback);
        setHasMore(fallback.length >= 20);
        return;
      } catch {
        /* MangaDex itself failed — show the error state below */
      }
    }
    setItems([]);
    setHasMore(false);
    if (err?.challenge) showToast("Cloudflare challenge — open the source site once to solve it");
    else if (err?.message) showToast(`Source failed: ${err.message}`);
  }, [adult, order, showToast, sourceId, activeSource?.name]);

  const loadMore = useCallback(async () => {
    if (!items || loadingMore || searching) return;
    setLoadingMore(true);
    try {
      const next = pageRef.current + 1;
      pageRef.current = next;
      const rows = await browseSource(sourceId, order, next, adult);
      const ids = new Set(items.map((i) => i.id));
      const fresh = rows.filter((r) => !ids.has(r.id));
      setItems([...items, ...fresh]);
      setHasMore(rows.length >= 20 && fresh.length > 0);
    } catch {
      setHasMore(false);
    } finally {
      setLoadingMore(false);
    }
  }, [adult, items, loadingMore, order, searching, sourceId]);

  useEffect(() => {
    if (detailId) return;
    // eslint-disable-next-line react-hooks/set-state-in-effect -- browse keys changed; clear the grid before the async reload
    setItems(null);
    if (tab === "explore") void load();
  }, [load, detailId, tab]);

  /* multi-source search ("Search everything at once") */
  const doSearch = async () => {
    const q = query.trim();
    if (!q) return;
    setSearching(true);
    setAltResults(null);
    try {
      const results = await searchAllSources(q, catalogForLang.slice(0, 24), 1, adult);
      setMultiResults(results);
      const total = results.reduce((n, r) => n + r.rows.length, 0);
      if (total === 0) {
        // Alternatives pass — find the title elsewhere
        const alts = await searchAllSources(q, catalogForLang.slice(24, 60), 1, adult);
        const withHits = alts.filter((r) => r.rows.length > 0);
        if (withHits.length) {
          setMultiResults(withHits);
          setAltResults(withHits.flatMap((r) => r.rows.slice(0, 3).map((row) => ({ source: r.source, row }))));
        } else {
          const rest = catalogForLang.slice(0, 24);
          void rest;
        }
      }
    } catch {
      setMultiResults([]);
    } finally {
      setSearching(false);
    }
  };

  const pinnedIds = settings.mangaSourcesPinned || [];
  const pinnedSources = catalogForLang.filter((s) => pinnedIds.includes(s.id));
  const unpinnedSources = catalogForLang.filter((s) => !pinnedIds.includes(s.id));

  /* detail view */
  if (detailId) return <Detail sourceId={preSource || sourceId} id={detailId} onBack={() => window.location.assign(`/manga`)} />;

  const TABS: Array<{ id: Tab; label: string; icon: typeof BookOpen }> = [
    { id: "explore", label: "Explore", icon: BookOpen },
    { id: "history", label: "History", icon: History },
    { id: "library", label: "Favorites", icon: Library },
    { id: "suggestions", label: "Suggestions", icon: Sparkles },
    { id: "updates", label: "Updates", icon: Bell },
  ];

  return (
    <div className="mx-auto max-w-[1300px] px-2 pb-8 pt-1 sm:px-4 md:px-6">
      {/* header + manga settings gear (top-right, manga-only settings) */}
      <div className="mb-2 flex items-center justify-between">
        <h1 className="text-2xl font-bold">{t("manga_title")}</h1>
        <div className="flex items-center gap-1.5">
          {incognito && <span className="rounded-full bg-surface px-2.5 py-1 text-[11px] font-medium text-txt2">Incognito</span>}
          {activeMangaDownloading(dlTasks) > 0 && (
            <span className="flex items-center gap-1 rounded-full bg-surface px-2.5 py-1 text-[11px] font-medium text-txt2">
              <Loader2 size={12} className="animate-spin" /> {activeMangaDownloading(dlTasks)} ↓
            </span>
          )}
          <Link
            href="/settings/manga"
            className="rounded-full p-2.5 hover:bg-surface2"
            aria-label="Manga settings"
            onClick={() => haptic()}
          >
            <Settings size={20} />
          </Link>
        </div>
      </div>

      {/* five-tab experience (Yomou parity) */}
      <div className="no-scrollbar -mx-2 mb-4 flex gap-1.5 overflow-x-auto px-2 sm:mx-0 sm:px-0">
        {TABS.map((tb) => {
          const Icon = tb.icon;
          return (
            <button
              key={tb.id}
              onClick={() => {
                haptic();
                setTab(tb.id);
              }}
              className={`flex shrink-0 items-center gap-1.5 rounded-full px-4 py-1.5 text-[13px] font-medium ${tab === tb.id ? "bg-txt text-bg" : "bg-surface text-txt hover:bg-surface2"}`}
            >
              <Icon size={14} /> {tb.label}
            </button>
          );
        })}
      </div>

      {/* pinned sources quick-switch row */}
      {tab === "explore" && pinnedSources.length > 0 && (
        <div className="no-scrollbar -mx-2 mb-3 flex gap-2 overflow-x-auto px-2 pb-1 sm:mx-0 sm:px-0">
          {pinnedSources.map((s) => (
            <button
              key={s.id}
              onClick={() => {
                haptic();
                setSourceId(s.id);
                setMultiResults(null);
                setQuery("");
              }}
              className={`flex shrink-0 items-center gap-1.5 rounded-full border px-3 py-1.5 text-[12px] font-medium ${sourceId === s.id ? "border-txt bg-surface2" : "border-line bg-surface"}`}
            >
              {/* eslint-disable-next-line @next/next/no-img-element */}
              {s.icon ? <img src={s.icon} alt="" className="h-4 w-4 rounded" referrerPolicy="no-referrer" /> : <BookOpen size={12} />}
              {s.name}
            </button>
          ))}
        </div>
      )}

      {/* ------------------------------ EXPLORE ------------------------------ */}
      {tab === "explore" && (
        <>
          <form
            className="mb-4 flex h-10 items-center rounded-full border border-line bg-surface pl-4"
            onSubmit={(e) => {
              e.preventDefault();
              void doSearch();
            }}
          >
            <Search size={16} className="mr-2 shrink-0 text-txt2" />
            <input
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Search every source at once"
              className="h-full w-full bg-transparent text-base outline-none placeholder:text-txt2"
            />
            {query && (
              <button
                type="button"
                onClick={() => {
                  setQuery("");
                  setMultiResults(null);
                  setAltResults(null);
                  void load();
                }}
                className="mr-2 rounded-full p-1 hover:bg-surface2"
                aria-label="Clear"
              >
                <X size={16} />
              </button>
            )}
            <button type="submit" className="h-full rounded-r-full border-l border-line px-5 text-sm font-medium hover:bg-surface2">
              Search
            </button>
          </form>

          {/* source switcher */}
          <div className="no-scrollbar -mx-2 mb-3 flex items-center gap-2 overflow-x-auto px-2 pb-1 sm:mx-0 sm:px-0">
            <button
              onClick={() => setSourcePickerOpen((o) => !o)}
              className="flex shrink-0 items-center gap-1.5 rounded-full bg-txt px-4 py-1.5 text-[13px] font-semibold text-bg"
            >
              {activeSource?.name || "MangaDex"} ▾
            </button>
            {(["popular", "latest", "rating"] as const).map((o) => (
              <button
                key={o}
                onClick={() => setOrder(o)}
                className={`shrink-0 rounded-full px-4 py-1.5 text-[13px] font-medium ${order === o ? "bg-surface2" : "bg-surface text-txt hover:bg-surface2"}`}
              >
                {o === "popular" ? t("manga_popular") : o === "latest" ? t("manga_latest") : t("manga_rating")}
              </button>
            ))}
          </div>

          {sourcePickerOpen && (
            <div className="mb-4 max-h-[320px] overflow-y-auto rounded-2xl bg-surface p-3">
              <p className="mb-2 text-[12px] font-semibold text-txt2">All sources ({catalogForLang.length}) — manage in Manga settings</p>
              <div className="grid grid-cols-2 gap-1.5 sm:grid-cols-3 lg:grid-cols-4">
                {catalogForLang.slice(0, 80).map((s) => (
                  <button
                    key={s.id}
                    onClick={() => {
                      haptic();
                      setSourceId(s.id);
                      setSourcePickerOpen(false);
                      setMultiResults(null);
                    }}
                    className={`flex items-center gap-1.5 rounded-xl px-2.5 py-2 text-left text-[12px] ${sourceId === s.id ? "bg-surface2 font-semibold" : "hover:bg-surface2"}`}
                  >
                    {/* eslint-disable-next-line @next/next/no-img-element */}
                    {s.icon ? <img src={s.icon} alt="" className="h-4 w-4 shrink-0 rounded" referrerPolicy="no-referrer" /> : <BookOpen size={12} className="shrink-0" />}
                    <span className="min-w-0 flex-1 truncate">{s.name}</span>
                    <span className="shrink-0 text-[10px] uppercase text-txt2">{s.lang}</span>
                  </button>
                ))}
              </div>
              {catalogForLang.length > 80 && (
                <p className="mt-2 text-[11px] text-txt2">+ {catalogForLang.length - 80} more in Manga settings → Extensions</p>
              )}
            </div>
          )}

          {multiResults ? (
            /* search results grouped per source */
            <div className="flex flex-col gap-6">
              {searching && <LoadingGrid />}
              {multiResults.filter((r) => r.rows.length > 0).map((r) => (
                <section key={r.source.id}>
                  <h2 className="mb-2 flex items-center gap-2 text-[15px] font-bold">
                    {/* eslint-disable-next-line @next/next/no-img-element */}
                    {r.source.icon ? <img src={r.source.icon} alt="" className="h-5 w-5 rounded" referrerPolicy="no-referrer" /> : null}
                    {r.source.name}
                    <span className="text-[11px] font-normal text-txt2">{r.rows.length} results</span>
                  </h2>
                  <div className="grid grid-cols-3 gap-x-3 gap-y-5 sm:grid-cols-4 md:grid-cols-6 lg:grid-cols-8">
                    {r.rows.slice(0, 12).map((m) => (
                      <Cover
                        key={`${r.source.id}:${m.id}`}
                        m={{ ...m, sourceId: r.source.id }}
                        onClick={() => window.location.assign(`/manga?s=${r.source.id}&id=${encodeURIComponent(m.id)}`)}
                      />
                    ))}
                  </div>
                </section>
              ))}
              {altResults && altResults.length > 0 && (
                <section>
                  <h2 className="mb-2 flex items-center gap-2 text-[15px] font-bold">
                    <Sparkles size={16} className="text-brand" /> Alternatives found elsewhere
                  </h2>
                  <div className="grid grid-cols-3 gap-x-3 gap-y-5 sm:grid-cols-4 md:grid-cols-6 lg:grid-cols-8">
                    {altResults.map(({ source, row }) => (
                      <Cover
                        key={`alt:${source.id}:${row.id}`}
                        m={{ ...row, sourceId: source.id }}
                        badge={source.name}
                        onClick={() => window.location.assign(`/manga?s=${source.id}&id=${encodeURIComponent(row.id)}`)}
                      />
                    ))}
                  </div>
                </section>
              )}
              {!searching && multiResults.every((r) => r.rows.length === 0) && !altResults && (
                <p className="py-12 text-center text-sm text-txt2">No results in {catalogForLang.slice(0, 24).length} sources — try fewer words or another language filter.</p>
              )}
            </div>
          ) : items === null || searching ? (
            <LoadingGrid />
          ) : items.length === 0 ? (
            <div className="py-12 text-center">
              <p className="text-sm text-txt2">{activeSource?.name || sourceId} has nothing to show right now.</p>
              <p className="mt-1 text-xs text-txt2">The source may be offline or blocked — MangaDex stays available.</p>
              {sourceId !== DEFAULT_SOURCE && (
                <button
                  onClick={() => {
                    setSourceId(DEFAULT_SOURCE);
                    setMultiResults(null);
                  }}
                  className="mt-2 rounded-full bg-surface px-4 py-2 text-sm font-medium"
                >
                  Back to MangaDex
                </button>
              )}
            </div>
          ) : (
            <>
              <div className="grid grid-cols-3 gap-x-3 gap-y-5 sm:grid-cols-4 md:grid-cols-6 lg:grid-cols-8">
                {items.map((m) => (
                  <Cover key={m.id} m={m} onClick={() => window.location.assign(`/manga?s=${sourceId}&id=${encodeURIComponent(m.id)}`)} />
                ))}
              </div>
              {hasMore && (
                <div className="mt-6 flex justify-center">
                  <button onClick={loadMore} disabled={loadingMore} className="rounded-full bg-surface px-6 py-2.5 text-sm font-medium hover:bg-surface2 disabled:opacity-60">
                    {loadingMore ? "Loading…" : "Load more"}
                  </button>
                </div>
              )}
            </>
          )}
        </>
      )}

      {/* ------------------------------ HISTORY ------------------------------ */}
      {tab === "history" && (
        <div className="flex flex-col gap-3">
          <h2 className="text-[15px] font-bold">Continue Reading</h2>
          {history.length === 0 ? (
            <p className="py-10 text-center text-sm text-txt2">Nothing read yet — chapters you open appear here with the exact page you stopped on.</p>
          ) : (
            history.map((h) => (
              <Link key={h.id} href={`/manga/read?s=${h.sourceId || DEFAULT_SOURCE}&m=${h.id}&c=${h.chapterId}`} className="flex items-center gap-3 rounded-2xl bg-surface p-3 hover:bg-surface2">
                <div className="relative h-16 w-12 shrink-0 overflow-hidden rounded-lg bg-surface2">
                  {h.cover && (
                    // eslint-disable-next-line @next/next/no-img-element
                    <img src={h.cover} alt="" className="absolute inset-0 h-full w-full object-cover" />
                  )}
                </div>
                <div className="min-w-0 flex-1">
                  <p className="truncate text-[14px] font-medium">{h.title}</p>
                  <p className="text-xs text-txt2">
                    Chapter {h.chapterNumber} · page {Math.min(h.page + 1, h.total)}/{h.total}
                  </p>
                  <div className="mt-1.5 h-1 w-full max-w-[220px] overflow-hidden rounded bg-txt/15">
                    <div className="h-full bg-brand" style={{ width: `${Math.min(100, (h.page / Math.max(1, h.total)) * 100)}%` }} />
                  </div>
                </div>
                <span className="shrink-0 rounded-full bg-surface2 px-3 py-1.5 text-[12px] font-medium">Resume</span>
              </Link>
            ))
          )}
        </div>
      )}

      {/* ------------------------------ LIBRARY ------------------------------ */}
      {tab === "library" && (
        <div className="flex flex-col gap-5">
          <section>
            <h2 className="mb-2 text-[15px] font-bold">Favorites</h2>
            {lib.length === 0 ? (
              <p className="py-8 text-center text-sm text-txt2">Tap the heart on any manga to keep it here.</p>
            ) : (
              <div className="grid grid-cols-3 gap-x-3 gap-y-5 sm:grid-cols-4 md:grid-cols-6 lg:grid-cols-8">
                {lib.map((e) => (
                  <Cover key={e.id} m={{ id: e.id, title: e.title, cover: e.cover, sourceId: e.sourceId || DEFAULT_SOURCE }} onClick={() => window.location.assign(`/manga?s=${e.sourceId || DEFAULT_SOURCE}&id=${encodeURIComponent(e.id)}`)} />
                ))}
              </div>
            )}
          </section>
          <section>
            <h2 className="mb-2 flex items-center gap-2 text-[15px] font-bold"><Download size={15} /> Downloaded chapters</h2>
            {dlChapters.length === 0 ? (
              <p className="py-8 text-center text-sm text-txt2">Downloaded chapters read offline — multi-select them on any manga page.</p>
            ) : (
              <div className="flex flex-col gap-2">
                {dlChapters.slice(0, 30).map((c) => (
                  <Link key={c.key} href={`/manga/read?s=${c.sourceId}&m=${c.mangaId}&c=${c.chapterId}`} className="flex items-center gap-3 rounded-2xl bg-surface p-3 hover:bg-surface2">
                    <div className="relative h-14 w-10 shrink-0 overflow-hidden rounded-lg bg-surface2">
                      {c.cover && (
                        // eslint-disable-next-line @next/next/no-img-element
                        <img src={c.cover} alt="" className="absolute inset-0 h-full w-full object-cover" />
                      )}
                    </div>
                    <div className="min-w-0 flex-1">
                      <p className="truncate text-[14px] font-medium">{c.mangaTitle}</p>
                      <p className="text-xs text-txt2">Ch. {c.chapter} · {(c.size / 1048576).toFixed(1)} MB · offline</p>
                    </div>
                    <span className="shrink-0 rounded-full bg-surface2 px-3 py-1.5 text-[12px] font-medium">Read</span>
                  </Link>
                ))}
              </div>
            )}
          </section>
        </div>
      )}

      {/* ---------------------------- SUGGESTIONS ---------------------------- */}
      {tab === "suggestions" && (
        <div className="flex flex-col gap-5">
          <h2 className="text-[15px] font-bold">Because you read…</h2>
          {stats.length === 0 && lib.length === 0 ? (
            <p className="py-10 text-center text-sm text-txt2">Read a few chapters and ARCANE will suggest more from your favorite sources.</p>
          ) : (
            <SuggestionsPanel stats={stats} lib={lib} onOpen={(s, id) => window.location.assign(`/manga?s=${s}&id=${encodeURIComponent(id)}`)} />
          )}
        </div>
      )}

      {/* ------------------------------ UPDATES ------------------------------ */}
      {tab === "updates" && (
        <div className="flex flex-col gap-3">
          <h2 className="text-[15px] font-bold">New chapters</h2>
          {lib.length === 0 ? (
            <p className="py-10 text-center text-sm text-txt2">Favorites show their newest chapters here with unread badges.</p>
          ) : (
            <UpdatesPanel lib={lib} catalog={catalogForLang} onOpen={(s, id) => window.location.assign(`/manga?s=${s}&id=${encodeURIComponent(id)}`)} />
          )}
        </div>
      )}
    </div>
  );
}

function activeMangaDownloading(tasks: MangaDownloadTask[]): number {
  return tasks.filter((t) => t.status === "queued" || t.status === "downloading").length;
}

function LoadingGrid() {
  return (
    <div className="grid grid-cols-3 gap-x-3 gap-y-5 sm:grid-cols-4 md:grid-cols-6 lg:grid-cols-8">
      {Array.from({ length: 16 }).map((_, i) => (
        <div key={i}>
          <div className="skeleton aspect-[2/3] w-full rounded-xl" />
          <div className="skeleton mt-2 h-3.5 w-10/12 rounded" />
        </div>
      ))}
    </div>
  );
}

function SuggestionsPanel({ stats, lib, onOpen }: { stats: MangaStatEntry[]; lib: MangaLibEntry[]; onOpen: (s: string, id: string) => void }) {
  const [rows, setRows] = useState<MangaCard[]>([]);
  useEffect(() => {
    const seed = stats[0] || lib[0];
    if (!seed) return;
    void (async () => {
      const r = await searchSource(DEFAULT_SOURCE, seed.title.split(":")[0].slice(0, 30), 1, false).catch(() => []);
      setRows(r.slice(1, 13));
    })();
  }, [stats, lib]);
  if (!rows.length) return <LoadingGrid />;
  return (
    <div className="grid grid-cols-3 gap-x-3 gap-y-5 sm:grid-cols-4 md:grid-cols-6 lg:grid-cols-8">
      {rows.map((m) => (
        <Cover key={m.id} m={m} onClick={() => onOpen(m.sourceId || DEFAULT_SOURCE, m.id)} />
      ))}
    </div>
  );
}

function UpdatesPanel({ lib, catalog, onOpen }: { lib: MangaLibEntry[]; catalog: MangaSourceRow[]; onOpen: (s: string, id: string) => void }) {
  const [updates, setUpdates] = useState<Array<{ lib: MangaLibEntry; latest: string }>>([]);
  useEffect(() => {
    void (async () => {
      const out: Array<{ lib: MangaLibEntry; latest: string }> = [];
      for (const e of lib.slice(0, 12)) {
        const src = e.sourceId || DEFAULT_SOURCE;
        if (!catalog.some((c) => c.id === src)) continue;
        try {
          const d = await fetchDetails(src, e.id, false);
          const newest = d.chapters?.[0];
          out.push({ lib: e, latest: newest ? newest.chapter : "" });
        } catch {
          /* favorite source is down — skip it */
        }
      }
      setUpdates(out);
    })();
  }, [lib, catalog]);
  if (!updates.length) return <LoadingGrid />;
  return (
    <div className="flex flex-col gap-2">
      {updates.map(({ lib: e, latest }) => (
        <button key={e.id} onClick={() => onOpen(e.sourceId || DEFAULT_SOURCE, e.id)} className="flex items-center gap-3 rounded-2xl bg-surface p-3 text-left hover:bg-surface2">
          <div className="relative h-14 w-10 shrink-0 overflow-hidden rounded-lg bg-surface2">
            {e.cover && (
              // eslint-disable-next-line @next/next/no-img-element
              <img src={e.cover} alt="" className="absolute inset-0 h-full w-full object-cover" />
            )}
          </div>
          <div className="min-w-0 flex-1">
            <p className="truncate text-[14px] font-medium">{e.title}</p>
            <p className="text-xs text-txt2">New chapter {latest || "?"} available</p>
          </div>
          <span className="h-2.5 w-2.5 shrink-0 rounded-full bg-brand" aria-hidden />
        </button>
      ))}
    </div>
  );
}

/* ================================ DETAIL ================================== */

function Detail({ sourceId, id, onBack }: { sourceId: string; id: string; onBack: () => void }) {
  const { settings } = useSettings();
  const showToast = useUI((s) => s.showToast);
  const t = tFor(settings.language);
  const [manga, setManga] = useState<MangaDetails | null>(null);
  const [chapters, setChapters] = useState<MangaChapterRow[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [challenge, setChallenge] = useState<string | null>(null);
  const [inLib, setInLib] = useState(false);
  const [downloads, setDownloads] = useState<MangaDownloadedChapter[]>([]);
  const [dlTasks, setDlTasks] = useState<MangaDownloadTask[]>([]);
  const [selOpen, setSelOpen] = useState(false);
  const [selected, setSelected] = useState<Set<string>>(new Set());

  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- detail key changed; reset before the async fetch
    setLoading(true);
    setError(null);
    setChallenge(null);
    fetchDetails(sourceId, id, settings.adultEcchi)
      .then((d) => {
        setManga(d);
        setChapters(d.chapters || []);
        setLoading(false);
      })
      .catch((e) => {
        const err = e as MangaApiError;
        setLoading(false);
        if (err.challenge) setChallenge(err.challengeUrl || "");
        setError(err.message || "Failed to load");
      });
    void hydrateMangaQueue();
  }, [id, sourceId, settings.adultEcchi]);

  useEffect(() => {
    getMangaDownloadedChapters().then((all) => setDownloads(all.filter((c) => c.mangaId === id)));
    const un = subscribeMangaDownloads(setDlTasks);
    return () => un();
  }, [id, dlTasks.length]);

  const toggleLib = async () => {
    if (!manga) return;
    if (inLib) {
      const { removeMangaLibEntry } = await import("@/lib/db");
      await removeMangaLibEntry(id);
      setInLib(false);
      showToast(t("watch_remove_from_list"));
    } else {
      const { putMangaLibEntry } = await import("@/lib/db");
      // eslint-disable-next-line react-hooks/purity -- event handler timestamp
      await putMangaLibEntry({ id, title: manga.title, cover: manga.cover || "", addedAt: Date.now(), sourceId, al: undefined });
      setInLib(true);
      showToast(t("manga_in_library"));
    }
  };

  useEffect(() => {
    import("@/lib/db").then(({ getMangaLibEntry }) => getMangaLibEntry(id).then((e) => setInLib(!!e)));
  }, [id]);

  /* download queue wiring */
  const queueChapters = (rows: MangaChapterRow[]) => {
    if (!manga) return;
    queueMangaChapters(sourceId, { id, title: manga.title, cover: manga.cover || "" }, rows, settings.mangaDownloadParallel);
    showToast(`${rows.length} ${rows.length === 1 ? "chapter" : "chapters"} downloading — runs in the background`);
  };

  const queuedKeys = new Set(dlTasks.map((x) => x.key));
  const downloadedIds = new Set(downloads.map((d) => d.chapterId));
  const downloadingCount = dlTasks.filter((x) => x.status === "queued" || x.status === "downloading").length;

  return (
    <div>
      <button onClick={onBack} className="mb-2 flex items-center gap-1 rounded-full p-2 hover:bg-surface2">
        ← <span className="text-sm">{t("manga_title")}</span>
      </button>
      {challenge ? (
        <div className="flex flex-col items-center gap-3 py-16 text-center">
          <p className="text-sm font-medium text-txt">Cloudflare challenge</p>
          <p className="max-w-md text-[13px] text-txt2">This source needs a one-time solve in the browser.</p>
          <a href={challenge} target="_blank" rel="noreferrer" className="rounded-full bg-brand px-5 py-2 text-sm font-semibold text-bg">
            Solve now
          </a>
        </div>
      ) : error ? (
        <p className="py-16 text-center text-sm text-txt2">{error}</p>
      ) : !manga ? (
        <div className="flex gap-4">
          <div className="skeleton aspect-[2/3] w-36 rounded-xl" />
          <div className="flex-1 pt-2"><div className="skeleton h-5 w-3/4 rounded" /><div className="skeleton mt-3 h-24 rounded" /></div>
        </div>
      ) : (
        <>
          <div className="flex gap-4">
            <div className="relative aspect-[2/3] w-36 shrink-0 overflow-hidden rounded-xl bg-surface2">
              {manga.cover ? (
                // eslint-disable-next-line @next/next/no-img-element
                <img src={manga.cover} alt={manga.title} className="absolute inset-0 h-full w-full object-cover" />
              ) : null}
            </div>
            <div className="min-w-0 flex-1">
              <h1 className="text-[17px] font-semibold leading-snug">{manga.title}</h1>
              <p className="mt-1 text-xs text-txt2">{[manga.year, manga.status, ...(manga.tags || []).slice(0, 4)].filter(Boolean).join(" • ")}</p>
              <div className="mt-3 flex flex-wrap gap-2">
                <button
                  onClick={toggleLib}
                  className={`flex items-center gap-1.5 rounded-full px-4 py-2 text-[13px] font-medium ${inLib ? "bg-txt text-bg" : "bg-surface hover:bg-surface2"}`}
                >
                  <span>♥</span> {inLib ? t("manga_in_library") : t("manga_add_library")}
                </button>
                <button onClick={() => setSelOpen((o) => !o)} className="flex items-center gap-1.5 rounded-full bg-surface px-4 py-2 text-[13px] font-medium hover:bg-surface2">
                  <Download size={14} /> {selOpen ? "Cancel selection" : "Download"}
                </button>
              </div>
            </div>
          </div>
          {manga.description && <p className="mt-3 whitespace-pre-line text-[13px] leading-relaxed text-txt2">{manga.description.slice(0, 600)}</p>}

          {selOpen && (
            <div className="mt-3 rounded-2xl bg-surface p-3">
              <div className="mb-2 flex items-center justify-between">
                <p className="text-[13px] font-semibold">Select chapters to download</p>
                <div className="flex gap-1.5">
                  <button onClick={() => setSelected(new Set(chapters.map((c) => c.id)))} className="rounded-full bg-surface2 px-3 py-1 text-[12px] font-medium">
                    All ({chapters.length})
                  </button>
                  <button onClick={() => setSelected(new Set(chapters.slice(0, 5).map((c) => c.id)))} className="rounded-full bg-surface2 px-3 py-1 text-[12px] font-medium">
                    First 5
                  </button>
                  <button
                    onClick={() => {
                      const rows = chapters.filter((c) => selected.has(c.id) && !downloadedIds.has(c.id));
                      if (rows.length) queueChapters(rows);
                      setSelOpen(false);
                      setSelected(new Set());
                    }}
                    className="rounded-full bg-brand px-3 py-1 text-[12px] font-semibold text-bg"
                  >
                    Download {selected.size || ""}
                  </button>
                </div>
              </div>
              <div className="max-h-[240px] overflow-y-auto rounded-xl bg-bg p-1">
                {chapters.map((c) => {
                  const done = downloadedIds.has(c.id);
                  const queued = queuedKeys.has(`${sourceId}:${id}:${c.id}`);
                  return (
                    <button
                      key={c.id}
                      disabled={done || queued}
                      onClick={() =>
                        setSelected((prev) => {
                          const n = new Set(prev);
                          if (n.has(c.id)) n.delete(c.id);
                          else n.add(c.id);
                          return n;
                        })
                      }
                      className={`flex w-full items-center justify-between rounded-lg px-3 py-2 text-left text-[13px] ${selected.has(c.id) ? "bg-surface2 font-medium" : "hover:bg-surface2"} ${done || queued ? "opacity-50" : ""}`}
                    >
                      <span className="min-w-0 flex-1 truncate">
                        {t("manga_chapter")} {c.chapter}
                      </span>
                      <span className="shrink-0 text-[11px] text-txt2">{done ? "downloaded ✓" : queued ? "queued" : c.language?.toUpperCase() || ""}</span>
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          {downloadingCount > 0 && (
            <div className="mt-3 rounded-2xl bg-surface p-3">
              <p className="mb-1.5 text-[12px] font-semibold text-txt2">Downloading {downloadingCount} chapters</p>
              {dlTasks
                .filter((x) => x.status === "queued" || x.status === "downloading")
                .slice(0, 4)
                .map((x) => (
                  <div key={x.key} className="mb-1.5">
                    <div className="flex items-center justify-between text-[12px]">
                      <span className="truncate">Ch. {x.chapter}</span>
                      <span className="text-txt2">{x.progress}%</span>
                    </div>
                    <div className="mt-0.5 h-1 overflow-hidden rounded bg-txt/15">
                      <div className="h-full bg-brand transition-[width] duration-300" style={{ width: `${Math.max(2, x.progress)}%` }} />
                    </div>
                  </div>
                ))}
            </div>
          )}

          <h2 className="mb-1 mt-5 text-[15px] font-bold">
            {t("manga_chapters")} {loading ? "" : `(${chapters.length})`}
          </h2>
          {loading ? (
            <div className="flex flex-col gap-2 pt-2">{Array.from({ length: 6 }).map((_, i) => <div key={i} className="skeleton h-12 rounded-xl" />)}</div>
          ) : chapters.length === 0 ? (
            <p className="py-8 text-center text-sm text-txt2">{t("manga_no_results")}</p>
          ) : (
            <>
              <div className="divide-y divide-line">
                {(chapters.length > 30 ? chapters.slice(0, 30) : chapters).map((c) => {
                  const done = downloadedIds.has(c.id);
                  const queued = queuedKeys.has(`${sourceId}:${id}:${c.id}`);
                  const task = dlTasks.find((x) => x.key === `${sourceId}:${id}:${c.id}`);
                  return (
                    <div key={c.id} className="flex items-center justify-between py-3">
                      <Link href={`/manga/read?s=${sourceId}&m=${id}&c=${c.id}`} className="min-w-0 flex-1 truncate text-[14px] font-medium">
                        {t("manga_chapter")} {c.chapter}
                        {done ? <span className="ml-1.5 text-[11px] text-txt2">· offline</span> : null}
                      </Link>
                      {task && (task.status === "downloading" || task.status === "queued") ? (
                        <span className="shrink-0 text-xs text-txt2">{task.progress}%</span>
                      ) : (
                        <span className="shrink-0 text-xs text-txt2">{c.language?.toUpperCase() || ""}{c.scanlator ? ` • ${c.scanlator}` : ""}</span>
                      )}
                    </div>
                  );
                })}
              </div>
              {chapters.length > 30 && (
                <p className="mt-2 text-center text-[12px] text-txt2">Showing first 30 of {chapters.length} chapters</p>
              )}
            </>
          )}
        </>
      )}
    </div>
  );
}

export default function MangaPage() {
  return (
    <Suspense
      fallback={
        <div className="mx-auto max-w-[1300px] px-4 pt-4">
          <div className="skeleton h-8 w-40 rounded" />
          <div className="mt-4 grid grid-cols-3 gap-3 sm:grid-cols-4 md:grid-cols-6 lg:grid-cols-8">
            {Array.from({ length: 8 }).map((_, i) => <div key={i} className="skeleton aspect-[2/3] rounded-xl" />)}
          </div>
        </div>
      }
    >
      <MangaPageInner />
    </Suspense>
  );
}
