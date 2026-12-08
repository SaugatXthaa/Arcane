"use client";

import { Suspense, useEffect, useMemo, useRef, useState, useCallback } from "react";
import { useSearchParams, useRouter } from "next/navigation";
import Link from "next/link";
import { Loader2 } from "lucide-react";
import { fetchPages, fetchDetails, type MangaChapterRow, type MangaDetails, type MangaApiError } from "@/lib/manga/client";
import { getMangaHistoryEntry, putMangaHistory, getMangaDownloadedChapter, getMangaStat, putMangaStat } from "@/lib/db";
import { useSettings } from "@/lib/stores";
import { tFor } from "@/lib/i18n";
import { haptic } from "@/lib/format";
import { SITE_ORIGIN } from "@/lib/shell";
import CurlReader from "@/components/manga/CurlReader";
import ClassicReader, { type ClassicMode } from "@/components/manga/ClassicReader";
import { useMangaReader } from "@/hooks/useMangaReader";

function ReaderInner() {
  const lang = useSettings((s) => s.settings.language);
  const t = useMemo(() => tFor(lang), [lang]);
  const { settings } = useSettings();
  const params = useSearchParams();
  const router = useRouter();
  const sourceId = params.get("s") || "mangadex:all";
  const mangaId = params.get("m") || "";
  const chapterId = params.get("c") || "";
  const [manga, setManga] = useState<MangaDetails | null>(null);
  const [pages, setPages] = useState<string[]>([]);
  const [chapters, setChapters] = useState<MangaChapterRow[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [challenge, setChallenge] = useState<string | null>(null);
  const [page, setPage] = useState(0);
  const [offline, setOffline] = useState(false);
  const loadedRef = useRef<string>("");
  // eslint-disable-next-line react-hooks/purity -- capture the session start once
  const sessionStart = useRef<number>(Date.now());

  const readerMode = settings.mangaPageTurn;
  const incognito = settings.mangaIncognito;

  // native page-curl reader (APK Compose PageCurl / iOS UIPageViewController)
  // with the in-page CurlReader kept as the web fallback
  const { open: openNativeReader, available: nativeAvailable } = useMangaReader();
  const nativeCurl = nativeAvailable && readerMode === "curl";
  const [nativeFailed, setNativeFailed] = useState(false);

  /* --------------------------- chapter navigation --------------------------- */
  const idx = chapters.findIndex((c) => c.id === chapterId);
  const next = idx >= 0 && idx < chapters.length - 1 ? chapters[idx + 1] : null;

  const gotoChapter = useCallback(
    (c: MangaChapterRow) => {
      router.replace(`/manga/read?s=${sourceId}&m=${mangaId}&c=${c.id}`);
    },
    [mangaId, router, sourceId]
  );

  /* ------------------------------- load phase ------------------------------- */
  useEffect(() => {
    if (!mangaId) return;
    fetchDetails(sourceId, mangaId, false)
      .then((d) => {
        setManga(d);
        setChapters(d.chapters || []);
      })
      .catch(() => {});
  }, [mangaId, sourceId]);

  useEffect(() => {
    if (!chapterId || loadedRef.current === chapterId) return;
    loadedRef.current = chapterId;
    setLoading(true);
    setError(null);
    setChallenge(null);
    setPages([]);
    setPage(0);
    sessionStart.current = Date.now();

    (async () => {
      // 1. offline first — a downloaded chapter needs zero network (3s guard:
      // a wedged IndexedDB must fall through to the network, never hang the reader)
      try {
        const saved = await Promise.race([
          getMangaDownloadedChapter(`${sourceId}:${mangaId}:${chapterId}`),
          new Promise<undefined>((r) => setTimeout(() => r(undefined), 3000)),
        ]);
        if (saved?.pages?.length) {
          setPages(saved.pages);
          setOffline(true);
          setLoading(false);
          return;
        }
      } catch {
        /* fall through to the network */
      }
      setOffline(false);
      // 2. resolve pages (MangaDex ids work without the details payload too)
      try {
        const p = await fetchPages(sourceId, chapterId, false);
        setPages(p);
        setLoading(false);
      } catch (e) {
        const err = e as MangaApiError;
        setLoading(false);
        if (err.challenge) setChallenge(err.challengeUrl || "");
        setError(err.message || "Failed to load chapter");
      }
    })();
  }, [chapterId, mangaId, sourceId]);

  /* -------------------------------- progress -------------------------------- */
  const markProgress = (p: number) => {
    if (!mangaId || !pages.length) return;
    const chapter = chapters.find((c) => c.id === chapterId);
    if (!incognito) {
      putMangaHistory({
        id: mangaId,
        title: manga?.title || mangaId,
        cover: manga?.cover || "",
        chapterId,
        chapterNumber: chapter?.chapter || "",
        page: p,
        total: pages.length,
        updatedAt: Date.now(),
      });
    }
    // reading statistics (chapters read + time spent) — skipped in incognito
    if (!incognito) {
      void (async () => {
        try {
          const stat = await getMangaStat(mangaId);
          const seconds = Math.round((Date.now() - sessionStart.current) / 1000);
          const chaptersRead = stat?.chaptersRead || 0;
          const completed = p >= pages.length - 1 ? 1 : 0;
          await putMangaStat({
            id: mangaId,
            sourceId,
            title: manga?.title || mangaId,
            cover: manga?.cover || "",
            chaptersRead: Math.max(chaptersRead, chaptersRead + completed),
            secondsRead: (stat?.secondsRead || 0) + seconds,
            lastReadAt: Date.now(),
          });
          sessionStart.current = Date.now();
        } catch {
          /* stats are best-effort */
        }
      })();
    }
  };

  /* -------------------------------- resume --------------------------------- */
  const [resume, setResume] = useState<{ chapterId: string; page: number } | null>(null);
  useEffect(() => {
    let alive = true;
    // SAFETY TIMEOUT: the reader mount gate (openReader) waits for this lookup;
    // a wedged IndexedDB must never leave the reader stuck on the spinner.
    const guard = new Promise<undefined>((r) => setTimeout(() => r(undefined), 2500));
    Promise.race([getMangaHistoryEntry(mangaId), guard])
      .then((h) => {
        if (alive) {
          const p = h && h.chapterId === chapterId && h.page > 0 ? Math.min(h.page, 100000) : 0;
          setResume({ chapterId, page: p });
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

  const title2 = manga?.title ? `${manga.title}${chapters[idx] ? ` — Ch. ${chapters[idx].chapter}` : ""}` : chapters[idx] ? `Ch. ${chapters[idx].chapter}` : "";

  /* --------------------------- reader dispatch ------------------------------ */
  const classicMode: ClassicMode | null = readerMode === "paged" ? "paged" : readerMode === "scroll" ? "vertical" : readerMode === "webtoon" ? "webtoon" : null;

  const openReader = pages.length > 0 && resumeLoaded;
  const [readerOpen, setReaderOpen] = useState(false);
  useEffect(() => {
    if (openReader) {
      // eslint-disable-next-line react-hooks/set-state-in-effect -- gates the reader mount until pages+resume are ready
      setReaderOpen(true);
    }
  }, [openReader]);

  // native page-curl launch — runs ONCE per chapter, before any web reader
  // mounts. Page urls are relative /api/... relays on the web layer; the
  // native loaders need absolute https:// urls, so prefix the site origin.
  const launchedRef = useRef<string>("");
  useEffect(() => {
    if (!nativeCurl || nativeFailed || !pages.length || !resumeLoaded) return;
    if (launchedRef.current === chapterId) return;
    launchedRef.current = chapterId;
    const absolute = pages.map((p) => (p.startsWith("/") ? `${SITE_ORIGIN}${p}` : p));
    const startIndex = resumePage > 0 ? Math.min(resumePage, pages.length - 1) : 0;
    openNativeReader({
      pages: absolute,
      startIndex,
      isRTL: settings.mangaReadingDirection === "rtl",
      title: title2,
      autoTurnIntervalSec: settings.mangaAutoTurnSec > 0 ? settings.mangaAutoTurnSec : undefined,
      volumePageTurn: settings.mangaVolumeTurn,
      tapZones: settings.mangaTapZones,
    })
      .then((result) => {
        if (!result) {
          // the hook swallows native failures into null — fall back to the
          // web CurlReader instead of silently returning to the detail page
          setNativeFailed(true);
          return;
        }
        markProgress(result.lastPageIndex);
        // the native modal closed — return to the manga detail like a book
        if (mangaId) router.replace(`/manga?s=${sourceId}&id=${mangaId}`);
        else router.replace("/manga");
      })
      .catch(() => {
        // native bridge unavailable/failed — the web CurlReader renders below
        setNativeFailed(true);
      });
    // eslint-disable-next-line react-hooks/exhaustive-deps -- launch once per chapter
  }, [nativeCurl, nativeFailed, pages.length, chapterId, resumeLoaded]);

  const closeReader = (lastPage: number) => {
    markProgress(lastPage);
    setReaderOpen(false);
    if (mangaId) router.replace(`/manga?s=${sourceId}&id=${mangaId}`);
    else router.replace("/manga");
  };

  return (
    <div className="min-h-screen bg-black pb-16">
      <div className="sticky top-0 z-30 flex items-center justify-between gap-2 bg-black/85 px-3 py-2 text-white backdrop-blur">
        <Link href={mangaId ? `/manga?s=${sourceId}&id=${mangaId}` : "/manga"} className="flex min-w-0 items-center gap-1.5">
          <span className="text-sm">←</span>
          <span className="truncate text-sm font-medium">
            {manga?.title || t("manga_title")}
            {chapters[idx] ? ` — ${t("manga_chapter")} ${chapters[idx].chapter}` : ""}
          </span>
        </Link>
        <span className="shrink-0 text-xs tabular-nums text-white/70">
          {offline ? "offline · " : ""}
          {pages.length ? `${page + 1} / ${pages.length}` : ""}
        </span>
      </div>

      {challenge ? (
        <div className="flex flex-col items-center gap-3 py-24 px-6 text-center">
          <p className="text-sm font-medium text-txt">Cloudflare challenge</p>
          <p className="max-w-md text-[13px] leading-relaxed text-txt2">
            {sourceId.split(":")[0]} is protected by Cloudflare. Open the site once to solve the challenge, then come back — ARCANE replays the clearance automatically after that.
          </p>
          <div className="mt-2 flex gap-2">
            <a href={challenge} target="_blank" rel="noreferrer" className="rounded-full bg-brand px-5 py-2 text-sm font-semibold text-bg">
              Solve now
            </a>
            <button onClick={() => { loadedRef.current = ""; loadedRef.current = ""; setError(null); setChallenge(null); setLoading(true); }} className="rounded-full bg-surface px-5 py-2 text-sm font-medium">
              Retry
            </button>
          </div>
        </div>
      ) : nativeCurl && !nativeFailed && readerOpen && pages.length && !error ? (
        /* the native page-curl reader is presented full screen above this shell */
        <div className="flex flex-col items-center justify-center gap-3 py-32">
          <Loader2 size={26} className="animate-spin text-txt2" />
          <p className="text-sm text-txt2">{t("manga_loading")}</p>
        </div>
      ) : readerOpen && pages.length && !error ? (
        classicMode ? (
          <ClassicReader
            pages={pages}
            startIndex={resumePage > 0 ? Math.min(resumePage, pages.length - 1) : 0}
            mode={classicMode}
            isRTL={settings.mangaReadingDirection === "rtl"}
            title={title2}
            gap={settings.mangaGap}
            crop={settings.mangaCrop}
            fit={settings.mangaFit}
            eInk={settings.mangaEInk}
            tapZones={settings.mangaTapZones}
            onProgress={setPage}
            onClose={closeReader}
          />
        ) : (
          <CurlReader
            pages={pages}
            startIndex={resumePage > 0 ? Math.min(resumePage, pages.length - 1) : 0}
            isRTL={settings.mangaReadingDirection === "rtl"}
            title={title2}
            eInk={settings.mangaEInk}
            tapZones={settings.mangaTapZones}
            autoTurnSec={settings.mangaAutoTurnSec}
            onClose={closeReader}
          />
        )
      ) : loading ? (
        <div className="flex flex-col items-center justify-center gap-3 py-32">
          <Loader2 size={26} className="animate-spin text-txt2" />
          <p className="text-sm text-txt2">{t("manga_loading")}</p>
        </div>
      ) : error ? (
        <div className="flex flex-col items-center gap-3 py-32 px-6 text-center">
          <p className="text-sm text-txt2">{error}</p>
          <div className="flex gap-2">
            <button
              onClick={() => {
                loadedRef.current = "";
                setError(null);
                setLoading(true);
              }}
              className="rounded-full bg-surface px-4 py-2 text-sm font-medium"
            >
              {t("common_retry")}
            </button>
            {next && (
              <button onClick={() => { haptic(); gotoChapter(next); }} className="rounded-full bg-surface px-4 py-2 text-sm font-medium">
                Try next chapter
              </button>
            )}
          </div>
        </div>
      ) : (
        <div className="flex flex-col items-center gap-3 py-32 px-6 text-center">
          <Loader2 size={22} className="animate-spin text-txt2" />
          <p className="text-sm text-txt2">{t("manga_loading")}</p>
        </div>
      )}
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
