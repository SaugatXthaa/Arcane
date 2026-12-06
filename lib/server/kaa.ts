/**
 * KickAssAnime lane (kaa.lt) — public JSON API + Astro island manifest
 * extraction from the server pages.
 */
import { cacheGet2, cacheSet2, similarity, UA, type ResolvedServer } from "./util";
import { cfFetch, cfJson } from "./cfhttp";

const BASE = "https://kaa.lt";

function apiHeaders(): Record<string, string> {
  return { "User-Agent": UA, Referer: `${BASE}/` };
}

/** Astro island props come HTML-entity encoded as a nested [index, value] tree. */
function hydrateAstroProps(node: unknown): unknown {
  if (Array.isArray(node) && node.length === 2 && ["0", "1", 0, 1].includes(node[0] as string | number)) {
    const value = node[1];
    if (String(node[0]) === "1") return Array.isArray(value) ? value.map(hydrateAstroProps) : value;
    if (value && typeof value === "object" && !Array.isArray(value)) {
      const out: Record<string, unknown> = {};
      for (const [k, v] of Object.entries(value as Record<string, unknown>)) out[k] = hydrateAstroProps(v);
      return out;
    }
    return Array.isArray(value) ? value.map(hydrateAstroProps) : value;
  }
  if (Array.isArray(node)) return node.map(hydrateAstroProps);
  if (node && typeof node === "object") {
    const out: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(node as Record<string, unknown>)) out[k] = hydrateAstroProps(v);
    return out;
  }
  return node;
}

async function matchShow(titles: string[], year: number | null): Promise<string | null> {
  for (const title of titles) {
    if (!title) continue;
    try {
      let items = await cfJson<{ slug?: string; title_en?: string; title?: string; year?: number }[]>(`${BASE}/api/search`, { headers: apiHeaders(), timeoutMs: 15000 });
      if (!Array.isArray(items) || !items.length) {
        const posted = await cfJson<{ slug?: string; title_en?: string; title?: string; year?: number }[]>(`${BASE}/api/search`, {
          method: "POST",
          headers: { ...apiHeaders(), "Content-Type": "application/json" },
          body: JSON.stringify({ query: title }),
          timeoutMs: 15000,
        });
        if (!posted) continue;
        items = posted;
      }
      let best: { slug: string; score: number } | null = null;
      for (const item of items || []) {
        const cand = item.title_en || item.title || "";
        if (!item.slug || !cand) continue;
        let score = Math.max(...titles.map((x) => similarity(x, cand)));
        if (year && item.year === year) score += 0.2;
        else if (year && item.year) score -= 0.15;
        if (!best || score > best.score) best = { slug: item.slug, score };
      }
      if (best && best.score >= 0.85) return best.slug;
    } catch {
      /* next title */
    }
  }
  return null;
}

interface KaaEpisode {
  episode_number: number;
  episode_string?: string;
  slug?: string;
}

export async function kaaServers(titles: string[], episode: number, dub: boolean, seasonYear?: number | null): Promise<ResolvedServer[]> {
  const cacheKey = `kaa:${titles.join("|").slice(0, 80)}:${episode}:${dub ? "d" : "s"}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  const servers: ResolvedServer[] = [];
  try {
    const slug = await matchShow(titles, seasonYear ?? null);
    if (!slug) return servers;
    const wantLang = dub ? "en-US" : "ja-JP";
    const fetchEpisodes = async (lang: string): Promise<KaaEpisode[]> => {
      const first = (await cfJson<{ result?: KaaEpisode[]; pages?: { number?: number }[] }>(`${BASE}/api/show/${slug}/episodes?lang=${lang}&page=1`, { headers: apiHeaders(), timeoutMs: 15000 }) || {}) as { result?: KaaEpisode[]; pages?: { number?: number }[] };
      const eps = [...(first.result || [])];
      for (const page of (first.pages || []).map((p) => p.number).filter((n): n is number => typeof n === "number" && n !== 1).slice(0, 5)) {
        try {
          const more = (await cfJson<{ result?: KaaEpisode[] }>(`${BASE}/api/show/${slug}/episodes?lang=${lang}&page=${page}`, { headers: apiHeaders(), timeoutMs: 15000 }) || {}) as { result?: KaaEpisode[] };
          eps.push(...(more.result || []));
        } catch {
          /* skip page */
        }
      }
      return eps;
    };
    const allEps = await fetchEpisodes("ja-JP");
    const ep = allEps.find((e) => Number(e.episode_number) === episode);
    if (!ep) return servers;
    const epSlug = `ep-${ep.episode_string}-${ep.slug}`;
    const epInfo = (await cfJson<{ language?: string; servers?: { name?: string; src?: string }[] }>(`${BASE}/api/show/${slug}/episode/${epSlug}`, { headers: apiHeaders(), timeoutMs: 15000 }) || {}) as { language?: string; servers?: { name?: string; src?: string }[] };
    if ((epInfo.language || wantLang) !== wantLang) return servers;
    for (const server of epInfo.servers || []) {
      try {
        if (!server.src) continue;
        const serverUrl = new URL(server.src, BASE);
        const page = await cfFetch(serverUrl.toString(), { headers: apiHeaders(), timeoutMs: 15000 });
        if (!page || page.status >= 400) continue;
        const propsMatch = page.body.match(/<astro-island[^>]*props="([^"]*)"/);
        if (!propsMatch) continue;
        const decoded = decodeURIComponent(propsMatch[1].replace(/&#(\d+);/g, (_m, code) => String.fromCharCode(Number(code))));
        const props = hydrateAstroProps(JSON.parse(decoded)) as { manifest?: string; subtitles?: { name?: string; language?: string; src?: string }[] } | null;
        const info = props && typeof props === "object" ? props : ({} as { manifest?: string; subtitles?: { name?: string; language?: string; src?: string }[] });
        if (!info.manifest || !/^https?:|^\/\//.test(info.manifest)) continue;
        const manifest = new URL(info.manifest, serverUrl).toString();
        const subtitles = (info.subtitles || [])
          .filter((s) => s.src)
          .map((s) => ({ label: s.name || s.language || "Subtitle", url: new URL(s.src as string, serverUrl).toString() }));
        servers.push({
          id: `kaa:${server.name || "kaa"}:${episode}:${dub ? "d" : "s"}:${servers.length}`,
          label: `${server.name || "KickAssAnime"} ${dub ? "Dub" : "Sub"}`,
          group: "KickAssAnime",
          quality: "auto",
          url: manifest,
          type: "hls",
          headers: { "User-Agent": UA, Referer: `${serverUrl.origin}/`, Origin: serverUrl.origin },
          subtitles: subtitles.length ? subtitles : undefined,
        });
      } catch {
        /* next server */
      }
    }
    if (servers.length) cacheSet2(cacheKey, servers, 300e3);
    return servers;
  } catch {
    return servers;
  }
}
