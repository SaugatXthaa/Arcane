"use client";

import { useEffect, useState } from "react";
import { useParams, useRouter, useSearchParams } from "next/navigation";
import { getMediaDetail, titleOf, stripHtml } from "@/lib/anilist";
import { Grid } from "@/components/Shelf";
import SaveToList from "@/components/SaveToList";
import { compactNumber, formatLabel, statusLabel } from "@/lib/format";
import { getListEntry } from "@/lib/db";

function episodeCount(d: { format: string | null; episodes: number | null; nextAiringEpisode: { episode: number } | null; streamingEpisodes?: unknown[] }): number {
  if (d.format === "MOVIE") return 1;
  if (d.episodes) return d.episodes;
  if (d.streamingEpisodes?.length) return d.streamingEpisodes.length;
  if (d.nextAiringEpisode) return Math.max(1, d.nextAiringEpisode.episode - 1);
  return 12;
}

export function AnimeDetailBody({ id }: { id: number }) {
  const router = useRouter();
  const [detail, setDetail] = useState<Awaited<ReturnType<typeof getMediaDetail>> | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [nextEp, setNextEp] = useState(1);

  useEffect(() => {
    if (!id) return;
    setDetail(null);
    setError(null);
    getMediaDetail(id)
      .then(async (d) => {
        setDetail(d);
        // find first unwatched episode
        const entry = await getListEntry(d.id);
        if (entry) setNextEp(Math.min((entry.episodes || entry.progress + 1), entry.progress + 1) || 1);
      })
      .catch((e) => setError(e.message || "Failed to load"));
  }, [id]);

  if (error)
    return (
      <div className="flex min-h-[60vh] flex-col items-center justify-center gap-3">
        <p className="text-lg font-medium">{error}</p>
      </div>
    );
  if (!detail)
    return (
      <div className="px-4 pt-4">
        <div className="skeleton h-56 w-full rounded-xl" />
        <div className="skeleton mx-auto mt-4 h-10 w-56 rounded-xl" />
        <div className="skeleton mx-auto mt-3 h-4 w-64 rounded" />
        <div className="mt-10 grid grid-cols-2 gap-4 lg:grid-cols-6">
          {Array.from({ length: 6 }).map((_, i) => (
            <div key={i} className="skeleton aspect-video rounded-xl" />
          ))}
        </div>
      </div>
    );

  const total = episodeCount(detail);

  return (
    <div>
      {/* banner */}
      <div className="relative h-[220px] w-full overflow-hidden sm:h-[300px]">
        {detail.banner && (
          // eslint-disable-next-line @next/next/no-img-element
          <img src={detail.banner} alt="" className="absolute inset-0 h-full w-full object-cover" />
        )}
        <div className="absolute inset-0 bg-gradient-to-t from-bg via-transparent to-transparent" />
      </div>

      <div className="relative mx-auto -mt-20 max-w-[1300px] px-4">
        <div className="flex flex-col items-center text-center sm:flex-row sm:items-end sm:text-left">
          <div className="relative aspect-video w-[220px] shrink-0 overflow-hidden rounded-xl bg-surface2 shadow-lg sm:w-[260px]">
            {/* eslint-disable-next-line @next/next/no-img-element */}
            <img src={detail.cover} alt={titleOf(detail)} className="absolute inset-0 h-full w-full object-cover" />
          </div>
          <div className="min-w-0 flex-1 sm:pl-6">
            <h1 className="text-2xl font-bold leading-tight sm:text-3xl">{titleOf(detail)}</h1>
            <p className="mt-1 text-sm text-txt2">
              {statusLabel(detail.status) || "Unknown"} {detail.format && `• ${formatLabel(detail.format)}`} {detail.seasonYear && `• ${detail.seasonYear}`} •{" "}
              {total} {total > 1 ? "episodes" : "episode"}
            </p>
            <div className="mt-4 flex flex-wrap items-center justify-center gap-2 sm:justify-start">
              <button
                onClick={() => router.push(`/watch?v=${detail.id}&ep=${nextEp}`)}
                className="rounded-full bg-brand px-6 py-2.5 text-sm font-semibold text-white hover:opacity-90"
              >
                {total > 1 ? `Play EP ${nextEp}` : "Play"}
              </button>
              <SaveToList media={detail} />
              <button
                onClick={async () => {
                  await navigator.clipboard.writeText(`${window.location.origin}/anime/${detail.id}`);
                }}
                className="rounded-full bg-surface px-4 py-2.5 text-sm font-medium hover:bg-surface2"
              >
                Share
              </button>
            </div>
          </div>
        </div>

        {/* stats */}
        <div className="mt-8 grid grid-cols-2 gap-3 sm:grid-cols-4">
          {[
            { label: "Average score", value: detail.averageScore ? `${detail.averageScore}%` : "—" },
            { label: "Popularity", value: compactNumber(detail.popularity) },
            { label: "Favourites", value: compactNumber(detail.favourites) },
            { label: "Studio", value: detail.studio || "—" },
          ].map((s) => (
            <div key={s.label} className="rounded-xl bg-surface p-4 text-center">
              <p className="text-sm text-txt2">{s.label}</p>
              <p className="mt-1 truncate text-lg font-bold">{s.value}</p>
            </div>
          ))}
        </div>

        {/* description */}
        <div className="mt-8">
          <h2 className="mb-3 text-xl font-bold">Synopsis</h2>
          <p className="whitespace-pre-wrap text-sm leading-relaxed text-txt2">{stripHtml(detail.description) || "No synopsis available."}</p>
          <div className="mt-3 flex flex-wrap gap-2">
            {detail.genres.map((g) => (
              <span key={g} className="rounded-full bg-surface2 px-3 py-1 text-xs text-txt2">
                {g}
              </span>
            ))}
          </div>
        </div>

        {/* characters */}
        {(detail.characters || []).length > 0 && (
          <div className="mt-10">
            <h2 className="mb-4 text-xl font-bold">Characters</h2>
            <div className="grid grid-cols-2 gap-4 sm:grid-cols-4 lg:grid-cols-6">
              {detail.characters.slice(0, 12).map((c, i) => (
                <div key={`${c.name}-${i}`} className="flex items-center gap-3 rounded-xl bg-surface p-3">
                  {/* eslint-disable-next-line @next/next/no-img-element */}
                  <img src={c.image} alt={c.name} loading="lazy" className="h-12 w-12 shrink-0 rounded-full object-cover" />
                  <div className="min-w-0">
                    <p className="truncate text-sm font-medium">{c.name}</p>
                    <p className="truncate text-xs text-txt2">{c.va || c.role}</p>
                  </div>
                </div>
              ))}
            </div>
          </div>
        )}

        {/* external links */}
        {detail.externalLinks.length > 0 && (
          <div className="mt-10">
            <h2 className="mb-4 text-xl font-bold">Where to watch (official)</h2>
            <div className="flex flex-wrap gap-3">
              {detail.externalLinks.map((l) => (
                <a key={l.url} href={l.url} target="_blank" rel="noreferrer" className="rounded-full bg-surface px-4 py-2 text-sm font-medium hover:bg-surface2">
                  {l.site} ↗
                </a>
              ))}
            </div>
          </div>
        )}

        {/* recommendations */}
        {detail.recommendations.length > 0 && (
          <div className="mt-10 pb-16">
            <h2 className="mb-4 text-xl font-bold">More like this</h2>
            <Grid items={detail.recommendations.slice(0, 8)} />
          </div>
        )}
      </div>
    </div>
  );
}

/** /anime?id=… — the same detail body, driven by a query param. */
export default function AnimeDetailPage() {
  const params = useParams<{ id: string }>();
  const sp = useSearchParams();
  const raw = params?.id && params.id !== "0" ? params.id : sp.get("id") || "0";
  return <AnimeDetailBody id={Number(raw)} />;
}
