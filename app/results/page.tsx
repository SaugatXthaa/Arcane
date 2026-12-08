"use client";

import { Suspense, useCallback, useEffect, useRef, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { BookOpen, Search as SearchIcon, Star } from "lucide-react";
import { searchMedia, titleOf } from "@/lib/anilist";
import { searchMangaEx, type MangaItem } from "@/lib/mangadex";
import { useSettings } from "@/lib/stores";
import type { Media, UI_LANGUAGE } from "@/lib/types";
import { compactNumber, formatLabel, statusLabel } from "@/lib/format";
import { CardSkeleton } from "@/components/Shelf";

const SORTS = [
  { id: "SEARCH_MATCH", label: "Best match" },
  { id: "TRENDING_DESC", label: "Trending" },
  { id: "POPULARITY_DESC", label: "Most popular" },
  { id: "SCORE_DESC", label: "Top rated" },
  { id: "START_DATE_DESC", label: "Newest" },
];
const FORMATS = [
  { id: "", label: "Any type" },
  { id: "TV", label: "TV Series" },
  { id: "MOVIE", label: "Movie" },
  { id: "OVA", label: "OVA" },
  { id: "ONA", label: "ONA" },
  { id: "SPECIAL", label: "Special" },
];
const STATUSES = [
  { id: "", label: "Any status" },
  { id: "RELEASING", label: "Airing" },
  { id: "FINISHED", label: "Finished" },
  { id: "NOT_YET_RELEASED", label: "Upcoming" },
];
const GENRES = [
  "Action", "Adventure", "Comedy", "Drama", "Fantasy", "Horror", "Mahou Shoujo", "Mecha",
  "Music", "Mystery", "Psychological", "Romance", "Sci-Fi", "Slice of Life", "Sports",
  "Supernatural", "Thriller",
];
const MANGA_SORTS = [
  { id: "relevance", label: "Best match" },
  { id: "followedCount", label: "Most followed" },
  { id: "rating", label: "Top rated" },
  { id: "latestUploadedChapter", label: "Latest" },
];

/** Search scopes — every library is reachable from one search page
 *  (anime + manga + manhwa, YTKACE tab parity). */
const SCOPES = [
  { id: "all", label: "All" },
  { id: "anime", label: "Anime" },
  { id: "manga", label: "Manga" },
  { id: "manhwa", label: "Manhwa" },
] as const;
type Scope = (typeof SCOPES)[number]["id"];

function Select({ value, onChange, options, label }: { value: string; onChange: (v: string) => void; options: { id: string; label: string }[]; label: string }) {
  return (
    <label className="mb-4 block">
      <span className="mb-1 block text-sm text-txt2">{label}</span>
      <select
        value={value}
        onChange={(e) => onChange(e.target.value)}
        className="w-full rounded-lg border border-line bg-bg px-3 py-2 text-sm outline-none focus:border-txt"
      >
        {options.map((o) => (
          <option key={o.id} value={o.id}>
            {o.label}
          </option>
        ))}
      </select>
    </label>
  );
}

function MangaCard({ m }: { m: MangaItem }) {
  const router = useRouter();
  return (
    <button onClick={() => router.push(`/manga?id=${m.id}`)} className="group block min-w-0 text-left">
      <div className="relative aspect-[2/3] w-full overflow-hidden rounded-xl bg-surface2">
        {m.cover ? (
          // eslint-disable-next-line @next/next/no-img-element
          <img src={m.cover} alt={m.title} loading="lazy" className="absolute inset-0 h-full w-full object-cover transition-transform duration-300 group-hover:scale-[1.03]" draggable={false} />
        ) : (
          <div className="absolute inset-0 flex items-center justify-center">
            <BookOpen size={22} className="text-txt2" />
          </div>
        )}
        {m.rating != null && m.rating > 0 && (
          <span className="absolute right-1 top-1 flex items-center gap-0.5 rounded bg-black/70 px-1 py-0.5 text-[10px] font-semibold text-white">
            <Star size={10} fill="currentColor" /> {m.rating.toFixed(1)}
          </span>
        )}
      </div>
      <p className="mt-1.5 line-clamp-2-fix text-[13px] font-medium leading-snug">{m.title}</p>
      <p className="text-xs text-txt2">
        {m.year ? `${m.year}` : ""}
        {m.followed ? `${m.year ? " • " : ""}${compactNumber(m.followed)} readers` : ""}
      </p>
    </button>
  );
}

function ResultsInner() {
  const params = useSearchParams();
  const router = useRouter();
  const lang = useSettings((s) => s.settings.language) as UI_LANGUAGE;
  const initialQuery = params.get("search_query") || params.get("q") || "";
  const initialGenre = params.get("genre") || "";
  const [scope, setScope] = useState<Scope>("all");
  const [q, setQ] = useState(initialQuery);
  const [genre, setGenre] = useState(initialGenre);
  const [format, setFormat] = useState("");
  const [status, setStatus] = useState("");
  const [year, setYear] = useState("");
  const [sort, setSort] = useState(initialQuery ? "SEARCH_MATCH" : "POPULARITY_DESC");
  const [mangaSort, setMangaSort] = useState("relevance");
  const [results, setResults] = useState<Media[] | null>(null);
  const [mangaResults, setMangaResults] = useState<MangaItem[] | null>(null);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [loading, setLoading] = useState(false);
  const [filtersOpen, setFiltersOpen] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);

  const isMangaScope = scope === "manga" || scope === "manhwa";

  const load = useCallback(async () => {
    setLoading(true);
    try {
      if (isMangaScope) {
        const items = await searchMangaEx(q, lang, {
          kind: scope === "manhwa" ? "kr" : "jp",
          order: (mangaSort as "relevance" | "followedCount" | "latestUploadedChapter" | "rating"),
          limit: 36,
          offset: (page - 1) * 36,
        });
        setMangaResults(items);
        setTotal(items.length);
        setResults(null);
      } else {
        const res = await searchMedia({
          query: q || undefined,
          genre: genre || undefined,
          format: format || undefined,
          status: status || undefined,
          year: year || undefined,
          sort,
          page,
          perPage: 24,
        });
        setResults(res.media);
        setTotal(res.total);
        setMangaResults(null);
      }
    } catch {
      if (isMangaScope) setMangaResults([]);
      else setResults([]);
    } finally {
      setLoading(false);
    }
  }, [isMangaScope, q, lang, scope, mangaSort, genre, format, status, year, sort, page]);

  useEffect(() => {
    load();
  }, [load]);

  useEffect(() => {
    setQ(initialQuery);
    setGenre(initialGenre);
    setSort(initialQuery ? "SEARCH_MATCH" : "POPULARITY_DESC");
    setPage(1);
  }, [initialQuery, initialGenre]);

  const apply = (setter: (v: string) => void) => (v: string) => {
    setter(v);
    setPage(1);
  };

  const switchScope = (s: Scope) => {
    setScope(s);
    setPage(1);
    setFiltersOpen(false);
    if (s === "manga" || s === "manhwa") setMangaSort(q ? "relevance" : "followedCount");
    else setSort(q ? "SEARCH_MATCH" : "POPULARITY_DESC");
  };

  const years = ["", ...Array.from({ length: 40 }, (_, i) => String(new Date().getFullYear() + 1 - i))];

  return (
    <div className="px-4 pt-4">
      {/* search header */}
      <div className="mb-3 flex items-center gap-3">
        <form
          className="flex flex-1 max-w-2xl"
          onSubmit={(e) => {
            e.preventDefault();
            router.replace(`/results?search_query=${encodeURIComponent(q)}`);
            setPage(1);
          }}
        >
          <input
            ref={inputRef}
            value={q}
            onChange={(e) => setQ(e.target.value)}
            placeholder="Search anime & manga"
            className="h-10 flex-1 rounded-l-full border border-line bg-bg px-4 text-base outline-none focus:border-blue-500"
          />
          <button type="submit" className="flex h-10 w-16 items-center justify-center rounded-r-full border border-l-0 border-line bg-surface hover:bg-surface2" aria-label="Search">
            <SearchIcon size={18} />
          </button>
        </form>
        <button onClick={() => setFiltersOpen((o) => !o)} className="rounded-full bg-surface px-4 py-2 text-sm font-medium hover:bg-surface2 lg:hidden">
          Filters
        </button>
      </div>

      {/* scope tabs — All / Anime / Manga / Manhwa */}
      <div className="no-scrollbar mb-4 flex gap-2 overflow-x-auto pb-1">
        {SCOPES.map((s) => (
          <button
            key={s.id}
            onClick={() => switchScope(s.id)}
            className={`shrink-0 whitespace-nowrap rounded-lg px-3 py-1.5 text-sm font-medium transition-colors ${
              scope === s.id ? "bg-[#0f0f0f] text-white dark:bg-[#f1f1f1] dark:text-[#0f0f0f]" : "bg-chip hover:bg-surface2"
            }`}
          >
            {s.label}
          </button>
        ))}
      </div>

      <div className="flex gap-6">
        {/* filter sidebar */}
        <aside className={`${filtersOpen ? "fixed inset-0 z-50 overflow-y-auto bg-bg p-6" : "hidden"} w-full shrink-0 lg:block lg:static lg:w-56 lg:bg-transparent lg:p-0`}>
          <div className="flex items-center justify-between lg:hidden">
            <p className="text-lg font-bold">Filters</p>
            <button onClick={() => setFiltersOpen(false)} className="rounded-full bg-surface px-4 py-2 text-sm">
              Done
            </button>
          </div>
          <div className="mt-4 lg:mt-0">
            {isMangaScope ? (
              <>
                <Select label="Sort by" value={mangaSort} onChange={apply(setMangaSort)} options={MANGA_SORTS} />
                <p className="text-xs leading-relaxed text-txt2">
                  {scope === "manhwa" ? "Manhwa — Korean webtoons" : "Manga — Japanese originals"} from MangaDex, in your reading languages.
                </p>
              </>
            ) : (
              <>
                <Select label="Sort by" value={sort} onChange={apply(setSort)} options={SORTS} />
                <Select label="Type" value={format} onChange={apply(setFormat)} options={FORMATS} />
                <Select label="Status" value={status} onChange={apply(setStatus)} options={STATUSES} />
                <Select label="Year" value={year} onChange={apply(setYear)} options={years.map((y) => ({ id: y, label: y || "Any year" }))} />
                <p className="mb-1 block text-sm text-txt2">Genre</p>
                <div className="flex flex-wrap gap-2">
                  <button
                    onClick={() => apply(setGenre)("")}
                    className={`rounded-full px-3 py-1 text-xs font-medium ${!genre ? "bg-[#0f0f0f] text-white dark:bg-[#f1f1f1] dark:text-[#0f0f0f]" : "bg-chip hover:bg-surface2"}`}
                  >
                    Any
                  </button>
                  {GENRES.map((g) => (
                    <button
                      key={g}
                      onClick={() => apply(setGenre)(g)}
                      className={`rounded-full px-3 py-1 text-xs font-medium ${genre === g ? "bg-[#0f0f0f] text-white dark:bg-[#f1f1f1] dark:text-[#0f0f0f]" : "bg-chip hover:bg-surface2"}`}
                    >
                      {g}
                    </button>
                  ))}
                </div>
              </>
            )}
          </div>
        </aside>

        {/* results */}
        <div className="min-w-0 flex-1">
          {isMangaScope ? (
            <>
              {mangaResults && <p className="mb-4 text-sm text-txt2">{mangaResults.length} {scope === "manhwa" ? "manhwa" : "manga"} results{q ? ` for “${q}”` : ""}</p>}
              {loading && !mangaResults && <CardSkeleton count={6} />}
              {loading && mangaResults && <p className="text-sm text-txt2">Loading…</p>}
              {mangaResults && mangaResults.length === 0 && !loading && (
                <div className="py-16 text-center">
                  <p className="text-txt">No results found</p>
                  <p className="mt-1 text-sm text-txt2">Try different keywords.</p>
                </div>
              )}
              <div className="grid grid-cols-3 gap-x-3 gap-y-5 sm:grid-cols-4 md:grid-cols-5 lg:grid-cols-6">
                {(mangaResults || []).map((m) => (
                  <MangaCard key={m.id} m={m} />
                ))}
              </div>
            </>
          ) : (
            <>
              {results && <p className="mb-4 text-sm text-txt2">About {compactNumber(total)} results</p>}
              {loading && !results && <CardSkeleton count={6} />}
              {loading && results && <p className="text-sm text-txt2">Loading…</p>}
              <div className="flex flex-col gap-5">
                {(results || []).map((m) => (
                  <div key={m.id} className="flex flex-col gap-3 sm:flex-row sm:gap-4">
                    <button onClick={() => router.push(`/watch?v=${m.id}&ep=1`)} className="relative aspect-video w-full shrink-0 overflow-hidden rounded-xl bg-surface2 sm:w-[360px]">
                      {/* eslint-disable-next-line @next/next/no-img-element */}
                      <img src={m.cover} alt={titleOf(m)} loading="lazy" className="absolute inset-0 h-full w-full object-cover" />
                      {m.duration && <span className="absolute bottom-1 right-1 rounded bg-black/80 px-1 py-0.5 text-xs font-medium text-white">{m.duration}m</span>}
                    </button>
                    <div className="min-w-0 flex-1">
                      <button onClick={() => router.push(`/watch?v=${m.id}&ep=1`)} className="block text-left">
                        <h3 className="line-clamp-2-fix text-lg font-medium leading-snug">{titleOf(m)}</h3>
                      </button>
                      <p className="mt-1 text-sm text-txt2">
                        {compactNumber(m.popularity)} views • {m.averageScore ? `${m.averageScore}% rated • ` : ""}
                        {statusLabel(m.status)} {formatLabel(m.format) && `• ${formatLabel(m.format)}`}
                        {m.seasonYear ? ` • ${m.seasonYear}` : ""}
                      </p>
                      <p className="mt-1 text-sm text-txt2">{m.studio || "Unknown Studio"}</p>
                      <p className="line-clamp-2-fix mt-2 text-sm leading-relaxed text-txt2">{(m.description || "").replace(/<[^>]+>/g, "")}</p>
                      <div className="mt-2 flex flex-wrap gap-2">
                        {m.genres.slice(0, 4).map((g) => (
                          <button key={g} onClick={() => apply(setGenre)(g)} className="rounded-full bg-surface2 px-2.5 py-0.5 text-xs text-txt2 hover:bg-surface">
                            {g}
                          </button>
                        ))}
                      </div>
                    </div>
                  </div>
                ))}
              </div>
              {results && !loading && results.length === 0 && (
                <div className="py-16 text-center">
                  <p className="text-txt">No results found</p>
                  <p className="mt-1 text-sm text-txt2">Try different keywords or remove some filters.</p>
                </div>
              )}
              {results && !loading && total > results.length && (
                <div className="mt-8 flex justify-center">
                  <button onClick={() => setPage((p) => p + 1)} className="rounded-full bg-surface px-6 py-2 text-sm font-medium hover:bg-surface2">
                    Load more
                  </button>
                </div>
              )}
            </>
          )}
        </div>
      </div>
    </div>
  );
}

export default function ResultsPage() {
  return (
    <Suspense fallback={<div className="px-4 pt-6"><CardSkeleton count={6} /></div>}>
      <ResultsInner />
    </Suspense>
  );
}
