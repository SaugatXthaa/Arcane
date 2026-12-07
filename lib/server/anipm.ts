/**
 * AniPm lane (anipm.pk — the ani.pm successor) — NEW API (the old
 * playback-bootstrap/{routeId} + preview-session chain started answering
 * {"error":"Not found"} in December 2026; the site moved to a segmented
 * bootstrap and a renamed session endpoint).
 *
 * Current chain (verified against the live API):
 *   1. /api/anime/playback-bootstrap/anilist/{anilistId}?ep={n}&lang={sub|dub}&backup=1
 *      → settlarSelection, per-episode channel flags (anipmPackages), skip
 *      timings, availability, backupEmbed
 *   2. /api/anime/settlar/session?selection=…&provider=anipm&ep={n}&channel={channel}
 *      → embedUrl (embed.settlar.io/embed/v1?t=…)
 *   3. https://embed.settlar.io/api/embed/session?t=… → { source (HLS),
 *      subtitles[], audioLang }
 *
 * Channels — every variant the packages flag enables, so the user gets
 * Japanese audio with soft subs AND hardsubs plus the English dub lanes:
 *   sub / subhard / subcr  (Japanese audio)
 *   dub / dubhard / dubcr  (English dub audio)
 *
 * The lane runs in pure Node (no python subprocess) through the Cloudflare
 * cascade (cfhttp) — anipm.pk sits behind Cloudflare for datacenter IPs.
 */

import { cacheGet2, cacheSet2, UA, type ResolvedServer } from "./util";
import { cfFetch, cfJson } from "./cfhttp";

const BASES = ["https://anipm.pk", "https://ani.pm"];
const EMBED_ORIGIN = "https://embed.settlar.io";

interface AniPmBootstrap {
  settlarSelection?: string;
  effectiveLanguage?: string;
  availability?: { sub?: boolean; dub?: boolean };
  skip?: { op?: { start?: number; end?: number }; ed?: { start?: number; end?: number } };
  anipmPackages?: { episodes?: Record<string, { sub?: boolean; dub?: boolean; subhard?: boolean; subhardFirst?: boolean; dubhard?: boolean; subcr?: boolean; dubcr?: boolean; subOwn?: boolean; dubOwn?: boolean }> };
  backupEmbed?: { available?: boolean; episode?: string | number; url?: string };
}

interface EmbedSession {
  source?: string;
  kind?: string;
  audioLang?: string;
  subtitles?: { label?: string; url?: string; srclang?: string }[];
}

interface ChannelServer {
  channel: string;
  label: string;
  source: string;
  subtitles: { label: string; url: string }[];
}

interface SearchItem {
  id?: number;
  slug?: string;
  title?: string;
  native?: string;
  year?: number;
}

/** settlar ids are the site's own — the anilist/{id} bootstrap only covers
 *  the titles their mapping table carries; search picks up the rest. */
async function settlarIdFor(anilistId: number, titles: string[], year?: number | null): Promise<string | null> {
  const key = `anipm2:settlar:${anilistId}`;
  const cached = cacheGet2<string>(key);
  if (cached) return cached;
  for (const t of titles.slice(0, 3)) {
    try {
      const res = await cfJson<{ items?: SearchItem[] }>(
        `${BASES[0]}/api/anime/search?q=${encodeURIComponent(t)}`,
        { headers: { "User-Agent": UA, Referer: `${BASES[0]}/` }, timeoutMs: 20000, accept: "application/json" }
      );
      const items = res?.items || [];
      const exact = items.find((it) => year && Number(it.year) === year);
      const pick = items[0];
      if (exact?.id || pick?.id) {
        cacheSet2(key, String(exact?.id ?? pick?.id), 24 * 60 * 60e3);
        return String(exact?.id ?? pick?.id);
      }
    } catch {
      /* next title */
    }
  }
  return null;
}

async function bootstrap(anilistId: number, ep: number, lang: "sub" | "dub", titles?: string[], year?: number | null): Promise<AniPmBootstrap | null> {
  const key = `anipm2:boot:${anilistId}:${ep}:${lang}`;
  const cached = cacheGet2<AniPmBootstrap>(key);
  if (cached) return cached;
  const sources: string[] = [`anilist/${anilistId}`];
  // their anilist mapping table misses many titles — the search-resolved
  // settlar id is the fallback (verified: JJK resolves only through it)
  if (titles?.length) {
    const settlarId = await settlarIdFor(anilistId, titles, year);
    if (settlarId) sources.push(`settlar/${settlarId}`);
  }
  for (const source of sources) {
    for (const base of BASES) {
      try {
        const res = await cfJson<AniPmBootstrap>(
          `${base}/api/anime/playback-bootstrap/${source}?ep=${ep}&lang=${lang}&backup=1`,
          { headers: { "User-Agent": UA, Referer: `${base}/` }, timeoutMs: 20000, accept: "application/json" }
        );
        if (res?.settlarSelection) {
          cacheSet2(key, res, 4 * 60e3);
          return res;
        }
      } catch {
        /* next base */
      }
    }
  }
  return null;
}

async function resolveChannel(selection: string, ep: number, channel: string): Promise<EmbedSession | null> {
  for (const base of BASES) {
    try {
      const session = await cfJson<{ embedUrl?: string }>(
        `${base}/api/anime/settlar/session?selection=${encodeURIComponent(selection)}&provider=anipm&ep=${ep}&channel=${channel}&telemetry=0`,
        { headers: { "User-Agent": UA, Referer: `${base}/` }, timeoutMs: 20000, accept: "application/json" }
      );
      if (!session?.embedUrl) continue;
      const t = new URL(session.embedUrl).searchParams.get("t");
      if (!t) continue;
      const data = await cfJson<EmbedSession>(`${EMBED_ORIGIN}/api/embed/session?t=${encodeURIComponent(t)}`, {
        headers: { "User-Agent": UA, Accept: "application/json", Referer: session.embedUrl },
        timeoutMs: 20000,
        accept: "application/json",
      });
      if (data?.kind === "hls" && data.source) return data;
      return null;
    } catch {
      /* next base */
    }
  }
  return null;
}

/** The full ordered channel list for the requested audio language. */
function channelsFor(lang: "sub" | "dub", flags?: Record<string, boolean>): Array<[string, string]> {
  const all: Array<[string, string]> =
    lang === "dub"
      ? [
          ["dub", "Dub"],
          ["dubhard", "Dub Hardsub"],
          ["dubcr", "CR Dub"],
        ]
      : [
          ["sub", "Sub"],
          ["subhard", "Hardsub"],
          ["subcr", "CR Sub"],
        ];
  return all.filter(([ch]) => (flags ? flags[ch] === true : !ch.endsWith("cr")));
}

export async function anipmServers(anilistId: number, titles: string[], episode: number): Promise<ResolvedServer[]> {
  const cacheKey = `anipm2:${anilistId}:${episode}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;

  // both audio languages resolve IN PARALLEL — sub (Japanese) and dub
  // (English) lanes are collected together so the Audio switcher always
  // has real counterparts to move between
  const rounds = await Promise.all([
    (async (): Promise<ChannelServer[]> => {
      const boot = await bootstrap(anilistId, episode, "sub", titles);
      if (!boot?.settlarSelection) return [];
      const flags = boot.anipmPackages?.episodes?.[String(episode)];
      const wanted = channelsFor("sub", flags);
      const settled = await Promise.all(
        wanted.map(async ([channel, label]): Promise<ChannelServer | null> => {
          const sess = await resolveChannel(boot.settlarSelection as string, episode, channel);
          if (!sess?.source) return null;
          return {
            channel,
            label,
            source: sess.source,
            subtitles: (sess.subtitles || [])
              .filter((s) => s.url)
              .map((s) => ({ label: s.label || s.srclang || "Subtitle", url: s.url as string })),
          };
        })
      );
      return settled.filter(Boolean) as ChannelServer[];
    })(),
    (async (): Promise<ChannelServer[]> => {
      const boot = await bootstrap(anilistId, episode, "dub", titles);
      if (!boot?.settlarSelection) return [];
      const flags = boot.anipmPackages?.episodes?.[String(episode)];
      const wanted = channelsFor("dub", flags);
      const settled = await Promise.all(
        wanted.map(async ([channel, label]): Promise<ChannelServer | null> => {
          const sess = await resolveChannel(boot.settlarSelection as string, episode, channel);
          if (!sess?.source) return null;
          return {
            channel,
            label,
            source: sess.source,
            subtitles: (sess.subtitles || [])
              .filter((s) => s.url)
              .map((s) => ({ label: s.label || s.srclang || "Subtitle", url: s.url as string })),
          };
        })
      );
      return settled.filter(Boolean) as ChannelServer[];
    })(),
  ]);

  const servers: ResolvedServer[] = [];
  const seen = new Set<string>();
  for (const group of rounds) {
    for (const c of group) {
      const k = `${c.channel}|${c.source.slice(-40)}`;
      if (seen.has(k)) continue;
      seen.add(k);
      const isDub = c.channel.startsWith("dub");
      servers.push({
        id: `anipm:${c.channel}`,
        label: `AniPm ${c.label}`,
        group: "AniPm",
        quality: "auto",
        url: c.source,
        type: "hls",
        audio: isDub ? "dub" : "sub",
        headers: { "User-Agent": UA, Referer: `${EMBED_ORIGIN}/` },
        subtitles: c.subtitles.length ? c.subtitles : undefined,
      });
    }
  }
  if (servers.length) cacheSet2(cacheKey, servers, 3 * 60e3);
  return servers;
}
