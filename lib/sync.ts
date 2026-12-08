import { getList, getListEntry, putListEntry } from "./db";
import { anilistFetchList, anilistSaveEntry, anilistViewer, aliasToAnilist, aliasToMal, malToAlias, type ListStatusAlias } from "./oauth";
import type { ListEntry, Settings } from "./types";
import { anilistRequest, titleOf } from "./anilist";
import { normalizeMedia } from "./anilist";
import { apiBase } from "@/lib/shell";

/**
 * Two-way sync with Connected Apps (AniList / MyAnimeList).
 * Pull merges the remote list into local storage; push forwards local changes.
 */

export interface PullResult { pulled: number; added: number; updated: number }

function toEntryStatus(s: ListStatusAlias): ListEntry["status"] {
  return s === "rewatching" ? "watching" : s;
}

export async function pullAniList(settings: Settings): Promise<PullResult> {
  if (!settings.anilistToken) throw new Error("AniList not connected");
  const viewer = await anilistViewer(settings.anilistToken);
  const remote = await anilistFetchList(settings.anilistToken, viewer.id);
  const local = await getList();
  const localMap = new Map(local.map((e) => [e.mediaId, e]));
  let added = 0;
  let updated = 0;
  for (const [mediaId, r] of Object.entries(remote)) {
    const id = Number(mediaId);
    const cur = localMap.get(id);
    const next: ListEntry = {
      mediaId: id,
      idMal: cur?.idMal ?? null,
      title: cur?.title ?? `Anime #${id}`,
      cover: cur?.cover ?? "",
      episodes: cur?.episodes ?? null,
      status: toEntryStatus(r.status),
      progress: r.progress,
      score: r.score,
      addedAt: cur?.addedAt ?? Date.now(),
      updatedAt: Date.now(),
      source: "anilist",
    };
    if (!cur) added++;
    else updated++;
    await putListEntry(next);
  }
  return { pulled: Object.keys(remote).length, added, updated };
}

export async function fetchAniListUser(settings: Settings): Promise<string> {
  const viewer = await anilistViewer(settings.anilistToken);
  return viewer.name;
}

/** Push a single entry change to connected services (fire-and-forget). */
export function pushEntryChange(entry: ListEntry, settings: Settings): void {
  const status: ListStatusAlias = entry.status === "watching" && entry.progress >= (entry.episodes || Infinity) && entry.episodes ? "completed" : entry.status;
  if (settings.anilistToken) {
    anilistSaveEntry(settings.anilistToken, entry.mediaId, status, entry.progress, entry.score).catch(() => {});
  }
  if (settings.malToken) {
    fetch(`/api/mal/anime/${entry.idMal ?? entry.mediaId}/my_list_status`, {
      method: "PUT",
      headers: { Authorization: `Bearer ${settings.malToken}`, "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({
        status: aliasToMal(status),
        num_watched_episodes: String(entry.progress),
        score: String(entry.score || 0),
      }),
    }).catch(() => {});
  }
}

export function buildLocalEntry(media: { id: number; idMal: number | null; title: { romaji: string; english: string | null }; coverImage?: { extraLarge?: string; large?: string } }, status: ListStatusAlias, progress = 0, score = 0): ListEntry {
  const cover = media.coverImage?.extraLarge || media.coverImage?.large || "";
  return {
    mediaId: media.id,
    idMal: media.idMal,
    title: titleOf(media),
    cover,
    episodes: null,
    status: toEntryStatus(status),
    progress,
    score,
    addedAt: Date.now(),
    updatedAt: Date.now(),
    source: "local",
  };
}

/** Fetch the user's MAL list through the local proxy and map MAL ids to AniList ids. */
export async function pullMalList(settings: Settings): Promise<PullResult> {
  if (!settings.malToken) throw new Error("MyAnimeList not connected");
  const res = await fetch(`${apiBase()}/api/mal/users/@me/animelist?fields=list_status,num_episodes,main_picture&limit=1000`, {
    headers: { Authorization: `Bearer ${settings.malToken}` },
  });
  if (!res.ok) throw new Error(`MAL list fetch failed (${res.status})`);
  const json = (await res.json()) as { data: { node: { id: number; num_episodes: number | null; main_picture?: { large?: string } }; list_status: { status: string; num_episodes_watched: number; score: number } }[] };
  const rows = json.data || [];
  const malIds = rows.map((r) => r.node.id);
  // map MAL ids -> AniList media
  const mapMalToAniList = new Map<number, { id: number; title: string; cover: string; episodes: number | null }>();
  for (let i = 0; i < malIds.length; i += 500) {
    const chunk = malIds.slice(i, i + 500);
    const data = await anilistRequest<{ Page: { media: { id: number; idMal: number | null; title: { romaji: string; english: string | null }; coverImage: { large: string }; episodes: number | null }[] } }>(
      `query ($ids: [Int]) { Page(perPage: 500) { media(idMal_in: $ids, type: ANIME) { id idMal title { romaji english } coverImage { large } episodes } } }`,
      { ids: chunk }
    );
    for (const m of data.Page.media) {
      if (m.idMal) mapMalToAniList.set(m.idMal, { id: m.id, title: m.title.english || m.title.romaji, cover: m.coverImage.large, episodes: m.episodes });
    }
  }
  let added = 0;
  let updated = 0;
  for (const r of rows) {
    const mapped = mapMalToAniList.get(r.node.id);
    if (!mapped) continue;
    const cur = await getListEntry(mapped.id);
    const next: ListEntry = {
      mediaId: mapped.id,
      idMal: r.node.id,
      title: mapped.title,
      cover: mapped.cover,
      episodes: mapped.episodes,
      status: toEntryStatus(malToAlias(r.list_status.status)),
      progress: r.list_status.num_episodes_watched || 0,
      score: r.list_status.score || 0,
      addedAt: cur?.addedAt ?? Date.now(),
      updatedAt: Date.now(),
      source: "mal",
    };
    if (!cur) added++;
    else updated++;
    await putListEntry(next);
  }
  return { pulled: rows.length, added, updated };
}

export { aliasToAnilist, aliasToMal, malToAlias };
