"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { getGenres, searchMedia } from "@/lib/anilist";
import { Grid, CardSkeleton } from "@/components/Shelf";
import type { Media } from "@/lib/types";

const GENRE_COLORS: Record<string, string> = {
  Action: "#d94141",
  Adventure: "#d99041",
  Comedy: "#d9c341",
  Drama: "#8d6bd9",
  Ecchi: "#d96bb0",
  Fantasy: "#6bd9b1",
  Horror: "#6b2b2b",
  Gourmet: "#d98b41",
  Mystery: "#4166d9",
  Romance: "#d9418a",
  "Sci-Fi": "#41b1d9",
  "Slice of Life": "#8bd96b",
  Sports: "#41d96b",
  Supernatural: "#9241d9",
  Suspense: "#d9b041",
  Thriller: "#2b6b6b",
  Others: "#5f6b7a",
};

export default function ExplorePage() {
  const [genres, setGenres] = useState<string[]>([]);
  const [top, setTop] = useState<Media[] | null>(null);
  const [movies, setMovies] = useState<Media[] | null>(null);

  useEffect(() => {
    getGenres().then(setGenres).catch(() => setGenres([]));
    searchMedia({ sort: "SCORE_DESC", perPage: 12 }).then((r) => setTop(r.media)).catch(() => setTop([]));
    searchMedia({ format: "MOVIE", sort: "POPULARITY_DESC", perPage: 8 }).then((r) => setMovies(r.media)).catch(() => setMovies([]));
  }, []);

  return (
    <div className="px-4 pt-6">
      <h1 className="mb-6 text-3xl font-bold">Explore</h1>

      <section className="mb-10">
        <h2 className="mb-4 text-xl font-bold">Genres</h2>
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-4">
          {(genres.length ? genres : ["Action", "Adventure", "Comedy", "Drama", "Fantasy", "Romance", "Sci-Fi", "Sports"]).map((g) => (
            <Link
              key={g}
              href={`/results?genre=${encodeURIComponent(g)}`}
              className="flex h-20 items-center justify-center rounded-xl text-lg font-bold text-white transition-transform hover:scale-[1.02]"
              style={{ background: GENRE_COLORS[g] || GENRE_COLORS.Others }}
            >
              {g}
            </Link>
          ))}
        </div>
      </section>

      <section className="mb-10">
        <div className="mb-4 flex items-center justify-between">
          <h2 className="text-xl font-bold">Top rated anime</h2>
          <Link href="/results?sort=SCORE_DESC" className="text-sm text-txt2 hover:text-txt">
            View all
          </Link>
        </div>
        {top === null ? <CardSkeleton count={8} /> : <Grid items={top} />}
      </section>

      <section className="mb-10">
        <div className="mb-4 flex items-center justify-between">
          <h2 className="text-xl font-bold">Popular movies</h2>
          <Link href="/results?format=MOVIE" className="text-sm text-txt2 hover:text-txt">
            View all
          </Link>
        </div>
        {movies === null ? <CardSkeleton count={8} /> : <Grid items={movies} />}
      </section>
    </div>
  );
}
