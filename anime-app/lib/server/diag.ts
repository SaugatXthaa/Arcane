/**
 * Lane diagnostics for /api/streams?debug=1.
 *
 * Logs the exact steps of the primary PhoeniX lane (Fribb mapping, TMDB
 * search, addon bases, whitelist) into the disk cache so the deployment
 * environment's reachability can be verified from the outside. Diagnostics
 * run in the background — they never slow the response down.
 */

import { cacheGet2, cacheSet2, UA } from "./util";
import { animeSourceMeta, animeWhitelistQuery, phoenixFetch, phoenixPaths, isAnimeProviderStream, addonInternalOrigin } from "./phoenix";

export interface DiagEntry {
  at: number;
  steps: { name: string; ms: number; ok: boolean; detail: string }[];
}

export async function laneDiagnostics(anilistId: number, episode: number, origin: string): Promise<void> {
  const steps: DiagEntry["steps"] = [];
  const step = async (name: string, fn: () => Promise<string>) => {
    const t0 = Date.now();
    let ok = true;
    let detail = "";
    try {
      detail = await fn();
    } catch (e) {
      ok = false;
      detail = (e as Error).message || "error";
    }
    steps.push({ name, ms: Date.now() - t0, ok, detail: detail.slice(0, 300) });
  };

  // 1. can we reach the addon's sources.json through our own public origin?
  await step("origin-sources.json", async () => {
    const res = await fetch(`${origin}/sources.json`, { signal: AbortSignal.timeout(12000), cache: "no-store" });
    const n = (await res.json()).length;
    return `HTTP ${res.status}, ${n} sources`;
  });

  // 2. Fribb mapping dataset
  await step("fribb-fetch", async () => {
    const res = await fetch("https://raw.githubusercontent.com/Fribb/anime-lists/master/anime-list-mini.json", {
      signal: AbortSignal.timeout(20000),
      cache: "no-store",
    });
    if (!res.ok) return `HTTP ${res.status}`;
    const list = (await res.json()) as unknown[];
    return `HTTP ${res.status}, ${list.length} entries`;
  });

  // 3. TMDB API (used for titles the Fribb list misses)
  await step("tmdb-search", async () => {
    const res = await fetch(
      `https://api.themoviedb.org/3/search/tv?query=attack%20on%20titan&api_key=439c478a771f35c05022f9feabcca01c`,
      { signal: AbortSignal.timeout(12000), cache: "no-store" }
    );
    const j = (await res.json()) as { results?: unknown[] };
    return `HTTP ${res.status}, ${j.results?.length ?? 0} results`;
  });

  // 4. integrated addon stream call (whitelisted, tmdb path for AoT ep1)
  await step("addon-origin-stream", async () => {
    const res = await fetch(`${origin}/stream/series/tmdb:1429:1:1.json?source_anikoto=on`, {
      signal: AbortSignal.timeout(40000),
      cache: "no-store",
    });
    const j = (await res.json()) as { streams?: unknown[] };
    return `HTTP ${res.status}, ${j.streams?.length ?? 0} streams`;
  });

  // 4b. direct internal listener (what the lane now prefers)
  await step("addon-internal-stream", async () => {
    const res = await fetch(`${addonInternalOrigin()}/stream/series/tmdb:1429:1:1.json?source_anikoto=on`, {
      signal: AbortSignal.timeout(40000),
      cache: "no-store",
      headers: { "User-Agent": UA },
    });
    const raw = await res.text();
    let detail = "";
    try {
      const j = JSON.parse(raw) as { streams?: unknown[] };
      detail = `${j.streams?.length ?? 0} streams`;
    } catch {
      detail = `non-JSON: ${raw.slice(0, 80)}`;
    }
    return `HTTP ${res.status}, ${detail}`;
  });

  // 5. EXACT replication of the lane: paths + whitelist + fetch + filter
  await step("lane-replication", async () => {
    const media = {
      id: 16498,
      idMal: 16498,
      format: "TV",
      title: { romaji: "Shingeki no Kyojin", english: "Attack on Titan", native: "進撃の巨人" },
      seasonYear: 2013,
    };
    const paths = await phoenixPaths(media, 1);
    const wl = await animeWhitelistQuery(origin);
    const meta = await animeSourceMeta(origin);
    const res = await fetch(`${addonInternalOrigin()}/stream/${paths[0] || "series/tmdb:1429:1:1"}.json?${wl}`, {
      signal: AbortSignal.timeout(40000),
      cache: "no-store",
      headers: { "User-Agent": UA },
    });
    const raw = await res.text();
    let parsed = "";
    let kept = -1;
    try {
      const j = JSON.parse(raw) as { streams?: { name?: string }[] };
      const streams = j.streams || [];
      kept = streams.filter((s) => isAnimeProviderStream(s.name || "", meta.labels)).length;
      parsed = `${streams.length} streams (${kept} anime) first=${(streams[0]?.name || "none").slice(0, 40)}`;
    } catch {
      parsed = `non-JSON: ${raw.slice(0, 120)}`;
    }
    return `paths=${paths.join(",")} wl=${wl.length}b HTTP ${res.status} → ${parsed}`;
  });

  const entry: DiagEntry = { at: Date.now(), steps };
  cacheSet2("diag:latest", entry, 10 * 60e3);
}

export function latestDiagnostics(): DiagEntry | null {
  return cacheGet2<DiagEntry>("diag:latest");
}
