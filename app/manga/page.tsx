"use client";

import { Suspense, useCallback, useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { BookOpen, ChevronLeft, Heart, Library, Search, X, Star } from "lucide-react";
import { browseManga, getChapters, getManga, searchManga, type MangaChapter, type MangaItem } from "@/lib/mangadex";
import { getMangaHistory, getMangaLibrary, getMangaLibEntry, putMangaLibEntry, removeMangaLibEntry, type MangaHistoryEntry, type MangaLibEntry } from "@/lib/db";
import { useSettings, useUI } from "@/lib/stores";
import { tFor } from "@/lib/i18n";

function Cover({ m, onClick }: { m: MangaItem; onClick?: () => void }) {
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
            <Star size={10} fill="currentColor" /> {m.rating.toFixed(1)}
          </span>
        )}
      </div>
      <p className="mt-1.5 line-clamp-2-fix text-[13px] font-medium leading-snug">{m.title}</p>
      {m.year ? <p className="text-xs text-txt2">{m.year}</p> : null}
    </button>
  );
}

function Detail({ id, onBack }: { id: string; onBack: () => void }) {
  const lang = useSettings((s) => s.settings.language);
  const t = useMemo(() => tFor(lang), [lang]);
  const showToast = useUI((s) => s.showToast);
  const [manga, setManga] = useState<MangaItem | null>(null);
  const [chapters, setChapters] = useState<MangaChapter[]>([]);
  const [chLoading, setChLoading] = useState(true);
  const [inLib, setInLib] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [openCh, setOpenCh] = useState(false);

  useEffect(() => {
    setManga(null);
    setChapters([]);
    setChLoading(true);
    setError(null);
    setOpenCh(false);
    getManga(id)
      .then(setManga)
      .catch((e) => setError(e.message || "Failed to load"));
    getMangaLibEntry(id).then((e) => setInLib(!!e));
    getChapters(id, lang)
      .then(setChapters)
      .catch(() => setChapters([]))
      .finally(() => setChLoading(false));
  }, [id, lang]);

  const toggleLib = async () => {
    if (!manga) return;
    if (inLib) {
      await removeMangaLibEntry(id);
      setInLib(false);
      showToast(t("watch_remove_from_list"));
    } else {
      await putMangaLibEntry({ id, title: manga.title, cover: manga.cover || "", addedAt: Date.now(), al: manga.al ?? undefined });
      setInLib(true);
      showToast(t("manga_in_library"));
    }
  };

  return (
    <div>
      <button onClick={onBack} className="mb-2 flex items-center gap-1 rounded-full p-2 hover:bg-surface2">
        <ChevronLeft size={20} /> <span className="text-sm">{t("manga_title")}</span>
      </button>
      {error ? (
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
              <p className="mt-1 text-xs text-txt2">{[manga.year, ...(manga.tags || []).slice(0, 4)].filter(Boolean).join(" • ")}</p>
              <button
                onClick={toggleLib}
                className={`mt-3 flex items-center gap-1.5 rounded-full px-4 py-2 text-[13px] font-medium ${inLib ? "bg-txt text-bg" : "bg-surface hover:bg-surface2"}`}
              >
                <Heart size={15} fill={inLib ? "currentColor" : "none"} /> {inLib ? t("manga_in_library") : t("manga_add_library")}
              </button>
            </div>
          </div>
          <p className="mt-3 whitespace-pre-line text-[13px] leading-relaxed text-txt2">{(manga.description || "").slice(0, 600)}</p>
          <h2 className="mb-1 mt-5 text-[15px] font-bold">
            {t("manga_chapters")} {chLoading ? "" : `(${chapters.length})`}
          </h2>
          {chLoading ? (
            <div className="flex flex-col gap-2 pt-2">{Array.from({ length: 6 }).map((_, i) => <div key={i} className="skeleton h-12 rounded-xl" />)}</div>
          ) : chapters.length === 0 ? (
            <p className="py-8 text-center text-sm text-txt2">{t("manga_no_results")}</p>
          ) : (
            <>
              <div className="divide-y divide-line">
                {(openCh ? chapters : chapters.slice(0, 10)).map((c) =>
                  c.external ? (
                    <a key={c.id} href={c.external} target="_blank" rel="noreferrer" className="flex items-center justify-between py-3">
                      <span className="min-w-0 flex-1 truncate text-[14px] font-medium">{t("manga_chapter")} {c.chapter || c.title}</span>
                      <span className="shrink-0 text-xs text-txt2">{c.language}{c.scanlator ? ` • ${c.scanlator}` : ""}</span>
                    </a>
                  ) : (
                    <Link key={c.id} href={`/manga/read?m=${id}&c=${c.id}`} className="flex items-center justify-between py-3">
                      <span className="min-w-0 flex-1 truncate text-[14px] font-medium">{t("manga_chapter")} {c.chapter || c.title}</span>
                      <span className="shrink-0 text-xs text-txt2">{c.language}{c.scanlator ? ` • ${c.scanlator}` : ""}</span>
                    </Link>
                  )
                )}
              </div>
              {chapters.length > 10 && (
                <button onClick={() => setOpenCh((o) => !o)} className="mt-2 w-full rounded-full bg-surface py-2.5 text-sm font-medium hover:bg-surface2">
                  {openCh ? t("watch_show_less") : `${t("manga_chapters")} (${chapters.length})`}
                </button>
              )}
            </>
          )}
        </>
      )}
    </div>
  );
}

function MangaPageInner() {
  const lang = useSettings((s) => s.settings.language);
  const t = useMemo(() => tFor(lang), [lang]);
  const params = useSearchParams();
  const detailId = params.get("id");
  const [order, setOrder] = useState<"followedCount" | "latestUploadedChapter" | "rating">("followedCount");
  const [kind, setKind] = useState<"all" | "jp" | "kr">("all");
  const [items, setItems] = useState<MangaItem[] | null>(null);
  const [hasMore, setHasMore] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);
  const [query, setQuery] = useState("");
  const [searching, setSearching] = useState(false);
  const [lib, setLib] = useState<MangaLibEntry[]>([]);
  const [history, setHistory] = useState<MangaHistoryEntry[]>([]);

  const load = useCallback(async () => {
    try {
      const rows = await browseManga(order, kind, lang, 24, 0);
      setItems(rows);
      setHasMore(rows.length >= 24);
    } catch {
      setItems([]);
      setHasMore(false);
    }
  }, [order, kind, lang]);

  const loadMore = useCallback(async () => {
    if (!items || loadingMore || searching) return;
    setLoadingMore(true);
    try {
      const rows = await browseManga(order, kind, lang, 24, items.length);
      const ids = new Set(items.map((i) => i.id));
      const fresh = rows.filter((r) => !ids.has(r.id));
      setItems([...items, ...fresh]);
      setHasMore(rows.length >= 24 && fresh.length > 0);
    } catch {
      setHasMore(false);
    } finally {
      setLoadingMore(false);
    }
  }, [items, loadingMore, searching, order, kind, lang]);

  useEffect(() => {
    setItems(null);
    load();
  }, [load]);

  useEffect(() => {
    getMangaLibrary().then(setLib);
    getMangaHistory().then(setHistory);
  }, [detailId]);

  const doSearch = async () => {
    if (!query.trim()) return;
    setSearching(true);
    try {
      setItems(await searchManga(query.trim(), lang));
    } catch {
      setItems([]);
    } finally {
      setSearching(false);
    }
  };

  const grid = useMemo(
    () => (
      <div className="grid grid-cols-3 gap-x-3 gap-y-5 sm:grid-cols-4 md:grid-cols-6 lg:grid-cols-8">
        {(items || []).map((m) => (
          <Cover key={m.id} m={m} onClick={() => window.location.assign(`/manga?id=${m.id}`)} />
        ))}
      </div>
    ),
    [items]
  );

  return (
    <div className="mx-auto max-w-[1300px] px-2 pb-8 pt-1 sm:px-4 md:px-6">
      {detailId ? (
        <Detail id={detailId} onBack={() => window.location.assign("/manga")} />
      ) : (
        <>
          <h1 className="mb-3 text-2xl font-bold">{t("manga_title")}</h1>

          <form
            className="mb-4 flex h-10 items-center rounded-full border border-line bg-surface pl-4"
            onSubmit={(e) => {
              e.preventDefault();
              doSearch();
            }}
          >
            <Search size={16} className="mr-2 shrink-0 text-txt2" />
            <input
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder={t("manga_search")}
              className="h-full w-full bg-transparent text-sm outline-none placeholder:text-txt2"
            />
            {query && (
              <button type="button" onClick={() => { setQuery(""); load(); }} className="mr-2 rounded-full p-1 hover:bg-surface2" aria-label={t("common_close")}>
                <X size={16} />
              </button>
            )}
            <button type="submit" className="h-full rounded-r-full border-l border-line px-5 text-sm font-medium hover:bg-surface2">
              {t("manga_search")}
            </button>
          </form>

          {history.length > 0 && (
            <section className="mb-5">
              <h2 className="mb-2 text-[17px] font-bold">{t("manga_continue")}</h2>
              <div className="no-scrollbar flex gap-3 overflow-x-auto pb-1">
                {history.slice(0, 12).map((h) => (
                  <Link key={h.id} href={`/manga/read?m=${h.id}&c=${h.chapterId}`} className="w-[180px] shrink-0">
                    <div className="relative aspect-video overflow-hidden rounded-xl bg-surface2">
                      {h.cover ? (
                        // eslint-disable-next-line @next/next/no-img-element
                        <img src={h.cover} alt="" className="absolute inset-0 h-full w-full object-cover" />
                      ) : null}
                      <span className="absolute bottom-1 right-1 rounded bg-black/80 px-1 py-0.5 text-[10px] font-semibold text-white">
                        {t("manga_chapter")} {h.chapterNumber} • {Math.min(99, Math.round((h.page / Math.max(1, h.total)) * 100))}%
                      </span>
                    </div>
                    <p className="mt-1.5 truncate text-[13px] font-medium">{h.title}</p>
                  </Link>
                ))}
              </div>
            </section>
          )}

          {lib.length > 0 && (
            <section className="mb-5">
              <h2 className="mb-2 flex items-center gap-2 text-[17px] font-bold"><Library size={18} /> {t("manga_library")}</h2>
              <div className="grid grid-cols-3 gap-x-3 gap-y-5 sm:grid-cols-4 md:grid-cols-6 lg:grid-cols-8">
                {lib.slice(0, 16).map((e) => (
                  <Cover key={e.id} m={{ id: e.id, title: e.title, cover: e.cover }} onClick={() => window.location.assign(`/manga?id=${e.id}`)} />
                ))}
              </div>
            </section>
          )}

          <div className="no-scrollbar -mx-2 mb-3 flex gap-2 overflow-x-auto px-2 pb-1 sm:mx-0 sm:px-0">
            {([
              { id: "followedCount", label: t("manga_popular") },
              { id: "latestUploadedChapter", label: t("manga_latest") },
              { id: "rating", label: t("manga_rating") },
            ] as const).map((c) => (
              <button
                key={c.id}
                onClick={() => setOrder(c.id)}
                className={`shrink-0 rounded-full px-4 py-1.5 text-[13px] font-medium ${order === c.id ? "bg-txt text-bg" : "bg-surface text-txt hover:bg-surface2"}`}
              >
                {c.label}
              </button>
            ))}
            <span className="mx-1 w-px shrink-0 bg-line" />
            {([
              { id: "all", label: t("manga_all") },
              { id: "jp", label: t("manga_manga") },
              { id: "kr", label: t("manga_manhwa") },
            ] as const).map((c) => (
              <button
                key={c.id}
                onClick={() => setKind(c.id)}
                className={`shrink-0 rounded-full px-4 py-1.5 text-[13px] font-medium ${kind === c.id ? "bg-txt text-bg" : "bg-surface text-txt hover:bg-surface2"}`}
              >
                {c.label}
              </button>
            ))}
          </div>

          {items === null || searching ? (
            <div className="grid grid-cols-3 gap-x-3 gap-y-5 sm:grid-cols-4 md:grid-cols-6 lg:grid-cols-8">
              {Array.from({ length: 16 }).map((_, i) => (
                <div key={i}>
                  <div className="skeleton aspect-[2/3] w-full rounded-xl" />
                  <div className="skeleton mt-2 h-3.5 w-10/12 rounded" />
                </div>
              ))}
            </div>
          ) : items.length === 0 ? (
            <p className="py-16 text-center text-sm text-txt2">{t("manga_no_results")}</p>
          ) : (
            <>
              {grid}
              {hasMore && (
                <div className="mt-6 flex justify-center">
                  <button
                    onClick={loadMore}
                    disabled={loadingMore}
                    className="rounded-full bg-surface px-6 py-2.5 text-sm font-medium hover:bg-surface2 disabled:opacity-60"
                  >
                    {loadingMore ? "Loading…" : "Load more"}
                  </button>
                </div>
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
