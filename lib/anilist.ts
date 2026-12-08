import { cacheGet, cacheGetStale, cacheSet, TTL } from "./db";
import { apiBase, packagedShell, hardFetch } from "./shell";
import type { Media } from "./types";

const ANILIST_ENDPOINT = "https://graphql.anilist.co";

// process-session memory layer — skips the IndexedDB round-trip when the
// same query (home feed, explore rows, detail pages) is re-requested within
// one navigation session, which is what makes page mounts feel instant
const memCache = new Map<string, unknown>();
const MEM_TTL = 3 * 60e3;
const memStamp = new Map<string, number>();

export async function anilistRequest<T>(query: string, variables: Record<string, unknown> = {}): Promise<T> {
  const payload = JSON.stringify({ query, variables });
  const headers = { "Content-Type": "application/json", Accept: "application/json" };
  // 1. RELAY FIRST inside the packaged shells: the deployed origin resolves
  //    AniList with the server's DNS (device networks that block/fail DNS
  //    for graphql.anilist.co are what produced the blank catalog + "DNS
  //    error" states).
  if (packagedShell()) {
    try {
      const res = await hardFetch(`${apiBase()}/api/anilist`, {
        method: "POST",
        headers,
        body: payload,
      }, 30000);
      const json = (await res.json()) as { data?: T; errors?: { message?: string }[]; error?: string };
      if (json.data) return json.data as T;
      // NEVER resolve with the error body: resolving it as "data" poisoned
      // every downstream reader (getMediaDetail crashed with "reading
      // 'characters'", tabs rendered empties). THROW so the direct-endpoint
      // fallback below runs and callers get a real error.
      throw new Error(json.errors?.[0]?.message || json.error || `AniList relay ${res.status}`);
    } catch (relayErr) {
      // fall through to the direct endpoint — but remember WHY
      if (typeof console !== "undefined") console.warn("anilist relay failed:", (relayErr as Error)?.message);
    }
  }
  // 2. direct — the web app and the shell fallback
  let lastStatus = 0;
  for (let attempt = 0; attempt < 3; attempt++) {
    const res = await hardFetch(ANILIST_ENDPOINT, {
      method: "POST",
      headers,
      body: payload,
    }, 20000);
    if (res.ok) {
      const json = (await res.json()) as { data?: T; errors?: { message?: string }[] };
      if (json.errors) throw new Error(json.errors[0]?.message || "AniList error");
      return json.data as T;
    }
    lastStatus = res.status;
    if (res.status === 429) {
      // rate limited — back off per Retry-After (AniList is strict, currently 30 req/min)
      const wait = Number(res.headers.get("Retry-After") || 0) * 1000 || 2500 * (attempt + 1);
      if (attempt < 2) await new Promise((r) => setTimeout(r, Math.min(wait, 8000)));
      continue;
    }
    break;
  }
  throw new Error(`AniList error ${lastStatus}`);
}

// cached request using IndexedDB + stale-while-revalidate:
//  1. memory hit (3 min) — instant
//  2. fresh IndexedDB hit — instant
//  3. stale copy (≤7 days) — renders IMMEDIATELY, refresh runs in background
//  4. miss — full fetch (skeleton shown only on the very first visit)
export async function anilistCached<T>(key: string, query: string, variables: Record<string, unknown>, ttl = TTL.SHORT): Promise<T> {
  const mHit = memCache.get(key);
  if (mHit !== undefined && Date.now() - (memStamp.get(key) || 0) < MEM_TTL) return mHit as T;
  const hit = await cacheGet<T>(key);
  if (hit) {
    memCache.set(key, hit);
    memStamp.set(key, Date.now());
    return hit;
  }
  const stale = await cacheGetStale<T>(key, TTL.VERY_LONG);
  if (stale) {
    memCache.set(key, stale);
    memStamp.set(key, Date.now());
    void anilistRequest<T>(query, variables)
      .then((fresh) => {
        memCache.set(key, fresh);
        memStamp.set(key, Date.now());
        return cacheSet(key, fresh, ttl);
      })
      .catch(() => {});
    return stale;
  }
  const data = await anilistRequest<T>(query, variables);
  memCache.set(key, data);
  memStamp.set(key, Date.now());
  await cacheSet(key, data, ttl);
  return data;
}

const CARD = `
  fragment card on Media {
    id idMal
    title { romaji english native }
    coverImage { extraLarge large color }
    bannerImage
    description(asHtml: false)
    episodes duration genres
    format status season seasonYear
    averageScore popularity
    isAdult
    studios(isMain: true) { nodes { name } }
    nextAiringEpisode { episode timeUntilAiring }
    trailer { id site }
  }
`;

interface RawMedia {
  id: number;
  idMal: number | null;
  title: { romaji: string; english: string | null; native?: string | null };
  coverImage: { extraLarge: string; large: string; color: string | null };
  bannerImage: string | null;
  description: string | null;
  episodes: number | null;
  duration: number | null;
  genres: string[];
  format: string | null;
  status: string | null;
  season: string | null;
  seasonYear: number | null;
  averageScore: number | null;
  popularity: number | null;
  isAdult?: boolean;
  studios?: { nodes: { name: string }[] };
  nextAiringEpisode: { episode: number; timeUntilAiring: number } | null;
  trailer?: { id: string; site: string } | null;
}

export function normalizeMedia(m: RawMedia): Media {
  return {
    id: m.id,
    idMal: m.idMal,
    title: m.title,
    cover: m.coverImage?.extraLarge || m.coverImage?.large || "",
    coverMedium: m.coverImage?.large || "",
    banner: m.bannerImage,
    description: m.description,
    episodes: m.episodes,
    duration: m.duration,
    genres: m.genres || [],
    format: m.format,
    status: m.status,
    season: m.season,
    seasonYear: m.seasonYear,
    averageScore: m.averageScore,
    popularity: m.popularity,
    studio: m.studios?.nodes?.[0]?.name || null,
    isAdult: !!m.isAdult,
    nextAiringEpisode: m.nextAiringEpisode,
    trailer: m.trailer,
  };
}

export interface HomeData {
  trending: Media[];
  airing: Media[];
  season: Media[];
  upcoming: Media[];
  popular: Media[];
  top: Media[];
}

export function currentSeason(date = new Date()): { season: string; year: number; nextSeason: string; nextYear: number } {
  const m = date.getMonth(); // 0-11
  const year = date.getFullYear();
  const seasons = ["WINTER", "SPRING", "SUMMER", "FALL"];
  const idx = Math.floor(((m + 1) % 12) / 3); // Dec->WINTER
  const nextIdx = (idx + 1) % 4;
  const nextYear = nextIdx === 0 ? year + 1 : year;
  return { season: seasons[idx], year, nextSeason: seasons[nextIdx], nextYear };
}

/**
 * Interleave two lists so adult titles appear TOGETHER with the normal ones
 * (YouTube-style mixed feed) instead of replacing them. Dedupes by id.
 */
function mergeMix(normal: Media[], adult: Media[]): Media[] {
  const seen = new Set<number>(normal.map((m) => m.id));
  const out: Media[] = [];
  const step = Math.max(1, Math.floor(normal.length / Math.max(1, adult.length)));
  let ai = 0;
  for (let i = 0; i < normal.length; i++) {
    out.push(normal[i]);
    if ((i + 1) % step === 0 && ai < adult.length) {
      const a = adult[ai++];
      if (!seen.has(a.id)) out.push(a);
    }
  }
  for (; ai < adult.length; ai++) if (!seen.has(adult[ai].id)) out.push(adult[ai]);
  return out;
}

async function homeOne(adult: boolean): Promise<HomeData> {
  const { season, year, nextSeason, nextYear } = currentSeason();
  const q = `
    query Home($season: MediaSeason, $year: Int, $nextSeason: MediaSeason, $nextYear: Int, $adult: Boolean) {
      trending: Page(perPage: 20) { media(sort: TRENDING_DESC, type: ANIME, isAdult: $adult) { ...card } }
      airing: Page(perPage: 20) { media(status: RELEASING, sort: POPULARITY_DESC, type: ANIME, isAdult: $adult) { ...card } }
      season: Page(perPage: 20) { media(season: $season, seasonYear: $year, sort: POPULARITY_DESC, type: ANIME, isAdult: $adult) { ...card } }
      upcoming: Page(perPage: 20) { media(season: $nextSeason, seasonYear: $nextYear, sort: POPULARITY_DESC, type: ANIME, isAdult: $adult) { ...card } }
      popular: Page(perPage: 20) { media(sort: POPULARITY_DESC, type: ANIME, isAdult: $adult) { ...card } }
      top: Page(perPage: 20) { media(sort: SCORE_DESC, type: ANIME, isAdult: $adult) { ...card } }
    }
    ${CARD}
  `;
  const data = await anilistCached<Record<string, { media: RawMedia[] }>>(`home:${adult}`, q, { season, year, nextSeason, nextYear, adult }, TTL.LONG);
  const map = (k: string) => (data[k]?.media || []).map(normalizeMedia);
  return {
    trending: map("trending"),
    airing: map("airing"),
    season: map("season"),
    upcoming: map("upcoming"),
    popular: map("popular"),
    top: map("top"),
  };
}

export async function getHome(adult = false): Promise<HomeData> {
  if (!adult) return homeOne(false);
  // adult ON → normal content and adult content MERGED per section
  const [normal, adultHome] = await Promise.all([homeOne(false), homeOne(true)]);
  return {
    trending: mergeMix(normal.trending, adultHome.trending),
    airing: mergeMix(normal.airing, adultHome.airing),
    season: mergeMix(normal.season, adultHome.season),
    upcoming: mergeMix(normal.upcoming, adultHome.upcoming),
    popular: mergeMix(normal.popular, adultHome.popular),
    top: mergeMix(normal.top, adultHome.top),
  };
}

export interface SearchFilters {
  query?: string;
  genre?: string;
  year?: number | string;
  status?: string;
  format?: string;
  season?: string;
  sort?: string;
  perPage?: number;
  page?: number;
  isAdult?: boolean;
}

export async function searchMedia(filters: SearchFilters): Promise<{ media: Media[]; total: number }> {
  const v: Record<string, unknown> = {
    search: filters.query || undefined,
    genre: filters.genre || undefined,
    year: filters.year ? Number(filters.year) : undefined,
    status: filters.status || undefined,
    format: filters.format || undefined,
    season: filters.season || undefined,
    sort: filters.sort || (filters.query ? "SEARCH_MATCH" : "POPULARITY_DESC"),
    perPage: filters.perPage ?? 24,
    page: filters.page ?? 1,
    adult: filters.isAdult ?? false,
  };
  const q = `
    query Search($search: String, $genre: String, $year: Int, $status: MediaStatus, $format: MediaFormat, $season: MediaSeason, $sort: [MediaSort], $perPage: Int, $page: Int, $adult: Boolean) {
      Page(page: $page, perPage: $perPage) {
        pageInfo { total }
        media(search: $search, type: ANIME, genre: $genre, seasonYear: $year, status: $status, format: $format, season: $season, sort: $sort, isAdult: $adult) { ...card }
      }
    }
    ${CARD}
  `;
  const key = `search:${JSON.stringify(v)}`;
  const data = await anilistCached<{ Page: { pageInfo: { total: number }; media: RawMedia[] } }>(key, q, v);
  return { media: data.Page.media.map(normalizeMedia), total: data.Page.pageInfo?.total ?? 0 };
}

export async function getSuggestions(query: string): Promise<Media[]> {
  if (!query.trim()) return [];
  const v = { search: query, perPage: 8, page: 1, sort: "SEARCH_MATCH" };
  const q = `
    query S($search: String, $perPage: Int, $page: Int, $sort: [MediaSort]) {
      Page(page: $page, perPage: $perPage) { media(search: $search, type: ANIME, sort: $sort, isAdult: false) { ...card } }
    }
    ${CARD}
  `;
  const data = await anilistCached<{ Page: { media: RawMedia[] } }>(`sugg:${query.toLowerCase()}`, q, v, TTL.TINY);
  return data.Page.media.map(normalizeMedia);
}

export interface MediaDetail extends Media {
  synonyms?: string[];
  studiosList: string[];
  producers: string[];
  source: string | null;
  hashtag: string | null;
  favourites: number | null;
  recommendations: Media[];
  characters: { name: string; image: string; role: string; va: string | null }[];
  externalLinks: { site: string; url: string; icon: string | null; color: string | null }[];
  startDate: { year: number | null; month: number | null; day: number | null };
  streamingEpisodes: { title: string; thumbnail: string | null; url: string; site: string }[];
}

export async function getMediaDetail(id: number): Promise<MediaDetail> {
  const q = `
    query Detail($id: Int) {
      Media(id: $id, type: ANIME) {
        ...card
        synonyms source hashtag favourites
        startDate { year month day }
        allStudios: studios { nodes { name } }
        characters(sort: ROLE, perPage: 12) {
          edges { node { name { full } image { large } } role voiceActors(language: JAPANESE) { name { full } } }
        }
        externalLinks { site url icon color }
        streamingEpisodes { title thumbnail url site }
        recommendations(perPage: 14, sort: RATING_DESC) { nodes { mediaRecommendation { ...card } } }
      }
    }
    ${CARD}
  `;
  const data = await anilistCached<{ Media: Record<string, unknown> & { id: number } }>(`detail:${id}`, q, { id }, TTL.MEDIUM);
  const m = data?.Media as unknown as (RawMedia & {
    characters?: { edges?: { node: { name: { full: string }; image: { large: string } }; role: string; voiceActors: { name: { full: string } }[] }[] };
    recommendations?: { nodes?: { mediaRecommendation: RawMedia | null }[] };
    studios?: { nodes?: { name: string }[] };
    allStudios?: { nodes?: { name: string }[] };
    externalLinks?: { site: string; url: string; icon: string | null; color: string | null }[];
    streamingEpisodes?: { title: string; thumbnail: string | null; url: string; site: string }[];
    synonyms?: string[];
    source?: string;
    hashtag?: string;
    favourites?: number;
    startDate?: { year: number | null; month: null | number; day: number | null };
  }) | undefined;
  // a relay failure / poisoned cache can leave Media undefined — fail CLEAN
  // instead of crashing with "reading 'characters'"
  if (!m) throw new Error("AniList returned no media for this id");
  const chars = (m.characters?.edges || []).map((e) => ({
    name: e.node.name.full,
    image: e.node.image.large,
    role: e.role,
    va: e.voiceActors?.[0]?.name?.full || null,
  }));
  return {
    ...normalizeMedia(m),
    synonyms: m.synonyms || [],
    source: m.source || null,
    hashtag: m.hashtag || null,
    favourites: m.favourites || null,
    studiosList: m.allStudios?.nodes?.map((s) => s.name) || [],
    producers: [],
    startDate: m.startDate || { year: null, month: null, day: null },
    characters: chars,
    externalLinks: (m.externalLinks || []).filter((l) => ["Crunchyroll", "Hulu", "Netflix", "Amazon Prime Video", "HIDIVE", "Disney Plus", "Bilibili TV", "YouTube"].includes(l.site)),
    recommendations: (m.recommendations?.nodes || []).map((r) => r.mediaRecommendation).filter((x): x is RawMedia => !!x).map(normalizeMedia),
    streamingEpisodes: m.streamingEpisodes || [],
  };
}

export interface AiringScheduleItem {
  episode: number;
  airingAt: number;
  timeUntilAiring: number;
  media: Media;
}

export interface RawAiringScheduleItem {
  episode: number;
  airingAt: number;
  timeUntilAiring: number;
  media: RawMedia | null;
}

export async function getScheduleDay(fromUnix: number, toUnix: number): Promise<AiringScheduleItem[]> {
  const q = `
    query Schedule($from: Int, $to: Int, $page: Int) {
      Page(page: $page, perPage: 50) {
        pageInfo { hasNextPage }
        airingSchedules(airingAt_greater: $from, airingAt_lesser: $to, sort: TIME) {
          episode airingAt timeUntilAiring
          media { ...card }
        }
      }
    }
    ${CARD}
  `;
  const key = (page: number) => `sched:${fromUnix}:${toUnix}:p${page}`;
  // A busy weekday can carry 100+ airing entries worldwide — walk pages until
  // exhausted (3 pages ≈ 150 entries is the practical ceiling) so no day is
  // silently truncated at the first 50.
  const merged: RawAiringScheduleItem[] = [];
  for (let page = 1; page <= 3; page++) {
    const data = await anilistCached<{ Page: { airingSchedules: RawAiringScheduleItem[] } }>(key(page), q, { from: fromUnix, to: toUnix, page }, TTL.TINY);
    const batch = data.Page.airingSchedules || [];
    merged.push(...batch);
    if (batch.length < 50) break;
  }
  return merged
    .filter((s) => s.media && s.media.format !== "MUSIC")
    .sort((a, b) => a.airingAt - b.airingAt)
    .map((s) => ({ ...s, media: normalizeMedia(s.media!) }));
}

export async function getNextAiringFor(ids: number[]): Promise<Record<number, { episode: number; timeUntilAiring: number }>> {
  if (!ids.length) return {};
  const q = `
    query NextAiring($ids: [Int]) {
      Page(perPage: 50) { media(id_in: $ids, type: ANIME) { id nextAiringEpisode { episode timeUntilAiring } } }
    }
  `;
  const data = await anilistCached<{ Page: { media: { id: number; nextAiringEpisode: { episode: number; timeUntilAiring: number } | null }[] } }>(
    `nextair:${ids.slice().sort().join(",")}`,
    q,
    { ids },
    TTL.TINY
  );
  const out: Record<number, { episode: number; timeUntilAiring: number }> = {};
  for (const m of data.Page.media) if (m.nextAiringEpisode) out[m.id] = m.nextAiringEpisode;
  return out;
}

export async function getGenres(): Promise<string[]> {
  const q = `query { GenreCollection }`;
  const data = await anilistCached<{ GenreCollection: string[] }>("genres", q, {}, TTL.VERY_LONG);
  return (data.GenreCollection || []).filter((g) => g !== "Hentai");
}

export function titleOf(m: { title: { romaji: string; english: string | null } }): string {
  return m.title.english || m.title.romaji;
}

export function stripHtml(html: string | null): string {
  if (!html) return "";
  return html
    .replace(/<br\s*\/?>/gi, "\n")
    .replace(/<\/?(?!br)[^>]+>/gi, "")
    .replace(/&quot;/g, '"')
    .replace(/&#039;|&apos;/g, "'")
    .replace(/&amp;/g, "&")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&mdash;/g, "—")
    .replace(/&hellip;/g, "…")
    .replace(/&nbsp;/g, " ")
    .trim();
}

// ---------------------------------------------------------------------------
// Episode feed (home "New episodes" rail) + infinite feed + watch order
// ---------------------------------------------------------------------------

/** Episodes that aired within the last `hours` hours, newest first.
 *  adult OFF → non-adult only; adult ON → everything (mixed). */
export async function getEpisodeFeed(hours: number, adult = false): Promise<AiringScheduleItem[]> {
  const now = Math.floor(Date.now() / 1000);
  const from = now - Math.floor(hours * 3600);
  const q = `
    query Feed($from: Int, $to: Int) {
      Page(perPage: 50) {
        airingSchedules(airingAt_greater: $from, airingAt_lesser: $to, sort: TIME_DESC) {
          episode airingAt timeUntilAiring
          media { ...card }
        }
      }
    }
    ${CARD}
  `;
  const key = `feed:${hours}:${from}`;
  const data = await anilistCached<{ Page: { airingSchedules: RawAiringScheduleItem[] } }>(key, q, { from, to: now }, TTL.TINY);
  return data.Page.airingSchedules
    .filter((s) => s.media && s.media.format !== "MUSIC" && (adult || !s.media.isAdult))
    .map((s) => ({ ...s, media: normalizeMedia(s.media!) }));
}

/** Infinite feed page for the home grid. adult ON → normal + adult merged. */
export async function getFeedPage(page: number, adult = false): Promise<Media[]> {
  const q = `
    query FeedPage($page: Int, $adult: Boolean) {
      Page(page: $page, perPage: 24) {
        media(type: ANIME, sort: TRENDING_DESC, isAdult: $adult) { ...card }
      }
    }
    ${CARD}
  `;
  const mapPage = async (a: boolean) => {
    const key = `feedpage:${page}:${a}`;
    const data = await anilistCached<{ Page: { media: RawMedia[] } }>(key, q, { page, adult: a }, TTL.MEDIUM);
    return data.Page.media.filter((m) => m.format !== "MUSIC").map(normalizeMedia);
  };
  if (!adult) return mapPage(false);
  const [normal, adultPage] = await Promise.all([mapPage(false), mapPage(true)]);
  return mergeMix(normal, adultPage);
}

/** Franchise watch order: walk PREQUEL to the root, then follow SEQUELs. */
export async function getWatchOrder(mediaId: number): Promise<Media[]> {
  const REL = `
    query Relations($id: Int) {
      Media(id: $id) {
        id
        relations {
          edges {
            relationType
            node { ...card }
          }
        }
      }
    }
    ${CARD}
  `;
  const seen = new Set<number>([mediaId]);
  const chain: Media[] = [];

  // walk back through PREQUELs to the story root
  let cur = mediaId;
  for (let i = 0; i < 12; i++) {
    const data = await anilistCached<{ Media: { id: number; relations: { edges: { relationType: string; node: RawMedia | null }[] } } }>(
      `rel:${cur}`,
      REL,
      { id: cur },
      TTL.LONG
    );
    const pre = data.Media.relations.edges.find((e) => e.relationType === "PREQUEL" && e.node && !seen.has(e.node.id));
    if (!pre || !pre.node) break;
    seen.add(pre.node.id);
    chain.unshift(normalizeMedia(pre.node));
    cur = pre.node.id;
  }
  chain.push(await getMediaDetail(mediaId).then((d) => d as Media));

  // follow SEQUELs from the current entry
  cur = mediaId;
  for (let i = 0; i < 40; i++) {
    const data = await anilistCached<{ Media: { id: number; relations: { edges: { relationType: string; node: RawMedia | null }[] } } }>(
      `rel:${cur}`,
      REL,
      { id: cur },
      TTL.LONG
    );
    const seq = data.Media.relations.edges.find((e) => e.relationType === "SEQUEL" && e.node && !seen.has(e.node.id));
    if (!seq || !seq.node) break;
    seen.add(seq.node.id);
    chain.push(normalizeMedia(seq.node));
    cur = seq.node.id;
  }
  return chain;
}
