"use client";

import { Suspense, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useSearchParams, useRouter } from "next/navigation";
import Link from "next/link";
import { ChevronLeft, ChevronRight, Loader2, X } from "lucide-react";
import { getChapterPages, getChapters, getManga, type MangaChapter, type MangaItem } from "@/lib/mangadex";
import { getMangaHistoryEntry, putMangaHistory } from "@/lib/db";
import { useSettings } from "@/lib/stores";
import { tFor } from "@/lib/i18n";
import { haptic } from "@/lib/format";
import { useMangaReader } from "@/hooks/useMangaReader";
import WebCurlReader from "@/components/manga/WebCurlReader";

function ReaderInner() {
  const lang = useSettings((s) => s.settings.language);
  const t = useMemo(() => tFor(lang), [lang]);
  const params = useSearchParams();
  const router = useRouter();
  const mangaId = params.get("m") || "";
  const chapterId = params.get("c") || "";
  const [manga, setManga] = useState<MangaItem | null>(null);
  const [pages, setPages] = useState<string[]>([]);
  const [chapters, setChapters] = useState<MangaChapter[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [page, setPage] = useState(0);
  const topRef = useRef<HTMLDivElement>(null);
  const loadedRef = useRef<string>("");

  // native page-curl reader (Tachimanga parity) + its settings
  const { open: openNativeReader, available: nativeAvailable } = useMangaReader();
  const pageTurnStyle = useSettings((s) => s.settings.mangaPageTurn);
  const readingDirection = useSettings((s) => s.settings.mangaReadingDirection);
  const autoTurnSec = useSettings((s) => s.settings.mangaAutoTurnSec);
  const volumeTurn = useSettings((s) => s.settings.mangaVolumeTurn);
  const tapZones = useSettings((s) => s.settings.mangaTapZones);
  const nativeCurl = nativeAvailable && pageTurnStyle === "curl";
  // iOS shell / desktop web: the native plugin bridge does not exist there —
  // the page-curl experience runs as an in-page web reader instead (this is
  // why page flip "did not work" on iOS: the old code silently fell back to
  // the vertical scroll reader).
  const webCurl = !nativeAvailable && pageTurnStyle === "curl";
  const [webCurlOpen, setWebCurlOpen] = useState(false);
  const launchedRef = useRef<string>("");

  // locate the chapter index for prev/next navigation
  const idx = chapters.findIndex((c) => c.id === chapterId);
  const prev = idx > 0 ? chapters[idx - 1] : null;
  const next = idx >= 0 && idx < chapters.length - 1 ? chapters[idx + 1] : null;

  useEffect(() => {
    if (!mangaId) return;
    getManga(mangaId).then(setManga).catch(() => {});
    getChapters(mangaId, lang).then(setChapters).catch(() => setChapters([]));
  }, [mangaId, lang]);

  const ch = chapters.find((c) => c.id === chapterId);

  // track the deepest page reached and persist progress
  const markProgress = useCallback(
    (p: number) => {
      if (!mangaId || !pages.length || !manga) return;
      const chapter = chapters.find((c) => c.id === chapterId);
      putMangaHistory({
        id: mangaId,
        title: manga.title,
        cover: manga.cover || "",
        chapterId,
        chapterNumber: chapter?.chapter || "",
        page: p,
        total: pages.length,
        updatedAt: Date.now(),
      });
    },
    [mangaId, pages.length, manga, chapters, chapterId]
  );

  useEffect(() => {
    if (!chapterId || loadedRef.current === chapterId) return;
    loadedRef.current = chapterId;
    setLoading(true);
    setError(null);
    setPages([]);
    setPage(0);
    getChapterPages(chapterId)
      .then((p) => {
        setPages(p);
        setLoading(false);
        topRef.current?.scrollIntoView();
      })
      .catch((e) => {
        setError(e.message || "Failed to load chapter");
        setLoading(false);
      });
  }, [chapterId]);

  // resume page (used by both the native reader and the web reader) —
  // state rides the async callbacks only, keyed to the chapter it belongs to
  const [resume, setResume] = useState<{ chapterId: string; page: number } | null>(null);
  useEffect(() => {
    let alive = true;
    getMangaHistoryEntry(mangaId)
      .then((h) => {
        if (alive) {
          const page = h && h.chapterId === chapterId && h.page > 0 ? Math.min(h.page, 100000) : 0;
          setResume({ chapterId, page });
        }
      })
      .catch(() => {
        if (alive) setResume({ chapterId, page: 0 });
      });
    return () => {
      alive = false;
    };
  }, [chapterId, mangaId]);
  const resumePage = resume?.chapterId === chapterId ? resume.page : 0;
  const resumeLoaded = !!resume && resume.chapterId === chapterId;

  // ---------- web page-curl reader (iOS shell / desktop) ----------
  // opens once the chapter pages + resume point are ready
  useEffect(() => {
    if (!webCurl || !pages.length || !resumeLoaded || launchedRef.current === chapterId) return;
    launchedRef.current = chapterId;
    setWebCurlOpen(true);
  }, [webCurl, pages.length, resumeLoaded, chapterId]);

  // ---------- launch the native page-curl reader ----------
  useEffect(() => {
    if (!nativeCurl || !pages.length || !resumeLoaded || launchedRef.current === chapterId) return;
    launchedRef.current = chapterId;
    const startIndex = resumePage > 0 ? Math.min(resumePage, pages.length - 1) : 0;
    openNativeReader({
      pages,
      startIndex,
      isRTL: readingDirection === "rtl",
      title: manga?.title ? `${manga.title}${ch ? ` — Ch. ${ch.chapter}` : ""}` : (ch ? `Ch. ${ch.chapter}` : ""),
      autoTurnIntervalSec: autoTurnSec > 0 ? autoTurnSec : undefined,
      volumePageTurn: volumeTurn,
      tapZones,
    })
      .then((result) => {
        if (result) markProgress(result.lastPageIndex);
        // the native modal is closed — return to the manga detail like a book
        if (mangaId) router.replace(`/manga?id=${mangaId}`);
        else router.back();
      })
      .catch(() => {
        // native failure: fall back to the web scroll reader below
      });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [nativeCurl, pages.length, chapterId]);

  // track the deepest page reached (web reader) and persist progress
  useEffect(() => {
    const onScroll = () => {
      const els = document.querySelectorAll("[data-manga-page]");
      let current = 0;
      els.forEach((el, i) => {
        if ((el as HTMLElement).getBoundingClientRect().top < window.innerHeight * 0.6) current = i;
      });
      setPage(current);
    };
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  }, []);

  useEffect(() => {
    if (pages.length) markProgress(page);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [page, pages.length]);

  // resume the web reader by scrolling to the saved page (no cascading setState)
  useEffect(() => {
    if (nativeCurl || !pages.length || resumePage <= 0) return;
    const raf = requestAnimationFrame(() => {
      const el = document.querySelectorAll("[data-manga-page]")[Math.min(resumePage, pages.length - 1)];
      el?.scrollIntoView();
    });
    return () => cancelAnimationFrame(raf);
  }, [pages.length, nativeCurl, resumePage]);

  return (
    <div className="min-h-screen bg-black pb-16" ref={topRef}>
      {/* top bar */}
      <div className="sticky top-0 z-30 flex items-center justify-between gap-2 bg-black/85 px-3 py-2 text-white backdrop-blur">
        <Link href={mangaId ? `/manga?id=${mangaId}` : "/manga"} className="flex min-w-0 items-center gap-1.5">
          <ChevronLeft size={20} />
          <span className="truncate text-sm font-medium">
            {manga?.title || t("manga_title")}
            {ch ? ` — ${t("manga_chapter")} ${ch.chapter}` : ""}
          </span>
        </Link>
        <span className="shrink-0 text-xs tabular-nums text-white/70">
          {pages.length ? `${page + 1} / ${pages.length}` : ""}
        </span>
      </div>

      {webCurlOpen && !error ? (
        /* the in-page page-curl reader (iOS shell / desktop web) */
        <WebCurlReader
          pages={pages}
          startIndex={resumePage > 0 ? Math.min(resumePage, pages.length - 1) : 0}
          isRTL={readingDirection === "rtl"}
          title={manga?.title ? `${manga.title}${ch ? ` — Ch. ${ch.chapter}` : ""}` : ch ? `Ch. ${ch.chapter}` : ""}
          onClose={(lastPage) => {
            markProgress(lastPage);
            setWebCurlOpen(false);
          }}
        />
      ) : loading ? (
        <div className="flex flex-col items-center justify-center gap-3 py-32">
          <Loader2 size={26} className="animate-spin text-txt2" />
          <p className="text-sm text-txt2">{t("manga_loading")}</p>
        </div>
      ) : error ? (
        <div className="flex flex-col items-center gap-3 py-32 text-center">
          <p className="text-sm text-txt2">{error}</p>
          <Link href={mangaId ? `/manga?id=${mangaId}` : "/manga"} className="rounded-full bg-surface px-4 py-2 text-sm font-medium">
            {t("common_retry")}
          </Link>
        </div>
      ) : (
        <div className="mx-auto max-w-[860px]">
          {ch?.external ? (
            <div className="flex flex-col items-center gap-4 py-24 text-center">
              <p className="text-sm text-txt2">{t("manga_read")} — external chapter</p>
              <a href={ch.external} target="_blank" rel="noreferrer" className="rounded-full bg-surface px-5 py-2.5 text-sm font-medium">
                {t("manga_read")}
              </a>
            </div>
          ) : (
            pages.map((src, i) => (
              <div key={src} data-manga-page className="relative w-full">
                {/* eslint-disable-next-line @next/next/no-img-element */}
                <img src={src} alt={`${t("manga_page")} ${i + 1}`} loading="lazy" className="block w-full" draggable={false} />
                {i === 0 && (
                  <span className="absolute left-2 top-2 rounded bg-black/70 px-2 py-1 text-[11px] font-medium text-white">
                    {t("manga_chapter")} {ch?.chapter}
                  </span>
                )}
              </div>
            ))
          )}

          {/* chapter navigation */}
          <div className="flex items-center justify-between gap-3 p-4">
            {prev ? (
              <Link href={`/manga/read?m=${mangaId}&c=${prev.id}`} onClick={() => haptic()} className="flex items-center gap-1 rounded-full bg-surface px-4 py-2.5 text-sm font-medium hover:bg-surface2">
                <ChevronLeft size={16} /> {t("manga_prev")}
              </Link>
            ) : <span />}
            {next ? (
              <Link href={`/manga/read?m=${mangaId}&c=${next.id}`} onClick={() => haptic()} className="flex items-center gap-1 rounded-full bg-surface px-4 py-2.5 text-sm font-medium hover:bg-surface2">
                {t("manga_next")} <ChevronRight size={16} />
              </Link>
            ) : <span />}
          </div>
        </div>
      )}
      <button onClick={() => window.history.back()} className="fixed bottom-20 right-4 z-40 rounded-full bg-surface p-3 shadow-lg md:bottom-8" aria-label={t("common_close")}>
        <X size={18} />
      </button>
    </div>
  );
}

export default function MangaReaderPage() {
  return (
    <Suspense fallback={<div className="flex min-h-screen items-center justify-center bg-black"><Loader2 size={26} className="animate-spin text-txt2" /></div>}>
      <ReaderInner />
    </Suspense>
  );
}
