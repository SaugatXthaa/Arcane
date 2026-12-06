import { cacheGet, cacheSet, TTL } from "./db";

/**
 * Minimal MyAnimeList metadata via the public Jikan v4 API.
 * Used for MAL cross-reference (scores, ids) — the primary catalog is AniList.
 */

const BASE = "https://api.jikan.moe/v4";

async function jikan<T>(path: string): Promise<T | null> {
  const key = `jikan:${path}`;
  const hit = await cacheGet<T>(key);
  if (hit) return hit;
  try {
    const res = await fetch(`${BASE}${path}`);
    if (!res.ok) return null;
    const json = (await res.json()) as T;
    await cacheSet(key, json, TTL.MEDIUM);
    return json;
  } catch {
    return null;
  }
}

export interface MalAnime {
  mal_id: number;
  title: string;
  images?: { jpg?: { image_url?: string } };
  score?: number | null;
  rank?: number | null;
  members?: number | null;
}

export async function malAnimeById(idMal: number): Promise<MalAnime | null> {
  const data = await jikan<{ data: MalAnime }>(`/anime/${idMal}`);
  return data?.data || null;
}

export async function malSearchByTitle(title: string): Promise<MalAnime | null> {
  const data = await jikan<{ data: MalAnime[] }>(`/anime?q=${encodeURIComponent(title)}&limit=1`);
  return data?.data?.[0] || null;
}
