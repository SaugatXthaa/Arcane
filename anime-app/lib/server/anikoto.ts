/**
 * Anikoto lane (anikototv.to) — HTML scrape → megaplay embed → AES-256-CBC
 * encrypted getSourcesNew payload.
 */
import crypto from "node:crypto";
import { cacheGet2, cacheSet2, similarity, UA, type ResolvedServer } from "./util";
import { cfFetch, cfJson } from "./cfhttp";

const BASE = "https://anikototv.to";
const KEY = Buffer.concat([Buffer.from("i?LMTAx0Q6,:}50U", "utf8"), Buffer.alloc(16)]);
const IV = Buffer.from("W0;27ToaUpl_P%'c", "utf8");

function apiHeaders(): Record<string, string> {
  return { "User-Agent": UA, "X-Requested-With": "XMLHttpRequest", Referer: `${BASE}/` };
}

function decodeEntities(s: string): string {
  return s
    .replace(/&#039;/g, "'")
    .replace(/&quot;/g, '"')
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&amp;/g, "&");
}

function decryptSources(enc: string): string | null {
  try {
    const data = Buffer.from(enc.replace(/-/g, "+").replace(/_/g, "/"), "base64");
    const decipher = crypto.createDecipheriv("aes-256-cbc", KEY, IV);
    const out = Buffer.concat([decipher.update(data), decipher.final()]);
    return (JSON.parse(out.toString("utf8")) as { file?: string }).file || null;
  } catch {
    return null;
  }
}

async function matchShow(titles: string[]): Promise<{ href: string; title: string } | null> {
  for (const t of titles) {
    if (!t) continue;
    try {
      const res = await cfFetch(`${BASE}/filter?keyword=${encodeURIComponent(t)}`, { headers: { "User-Agent": UA }, timeoutMs: 15000 });
      if (!res || res.status >= 400) continue;
      const chunks = res.body.split('<div class="item ');
      let best: { m: { href: string; title: string }; score: number } | null = null;
      for (const chunk of chunks.slice(1)) {
        const m = chunk.match(/<a class="name d-title" href="([^"]+)"[^>]*>([^<]+)<\/a>/);
        if (!m) continue;
        const title = decodeEntities(m[2]).trim();
        const score = Math.max(...titles.map((x) => similarity(x, title)));
        if (!best || score > best.score) best = { m: { href: m[1], title }, score };
      }
      if (best && best.score >= 0.8) return best.m;
    } catch {
      /* next title */
    }
  }
  return null;
}

export async function anikotoServers(titles: string[], episode: number, dub: boolean, _seasonYear?: number | null): Promise<ResolvedServer[]> {
  const cacheKey = `anikoto:${titles.join("|").slice(0, 80)}:${episode}:${dub ? "d" : "s"}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  const servers: ResolvedServer[] = [];
  try {
    const show = await matchShow(titles);
    if (!show) return servers;
    const detail = await cfFetch(new URL(show.href, BASE).toString(), { headers: { "User-Agent": UA }, timeoutMs: 15000 });
    if (!detail || detail.status >= 400) return servers;
    const idMatch = detail.body.match(/id="watch-main"[^>]*?data-id="(\d+)"/);
    if (!idMatch) return servers;
    const watchId = idMatch[1];
    const listHtml = (await cfJson<{ result?: string }>(`${BASE}/ajax/episode/list/${watchId}`, { headers: apiHeaders(), timeoutMs: 15000 }) || { result: "" }).result || "";
    const epAnchor = [...listHtml.matchAll(/<a [^>]*data-num="([^"]*)"[^>]*>/g)]
      .map((m) => ({ attrs: m[0], num: parseInt(m[1], 10) || 0 }))
      .find((a) => a.num === episode);
    if (!epAnchor) return servers;
    const serverIds = (epAnchor.attrs.match(/data-ids="([^"]*)"/) || [])[1] || "";
    if (!serverIds) return servers;
    const serverListHtml = (await cfJson<{ result?: string }>(`${BASE}/ajax/server/list?servers=${encodeURIComponent(serverIds)}`, { headers: apiHeaders(), timeoutMs: 15000 }) || { result: "" }).result || "";
    const section = serverListHtml.match(dub ? /data-type="dub">([\s\S]*?)<\/ul>/ : /data-type="sub">([\s\S]*?)<\/ul>/);
    if (!section) return servers;
    const links = [...section[1].matchAll(/data-link-id="([^"]+)"[^>]*>([^<]+)</g)].slice(0, 4);
    for (const link of links) {
      try {
        const linkId = link[1];
        const name = decodeEntities(link[2]).trim() || "Anikoto";
        const serverInfo = (await cfJson<{ result?: { url?: string } }>(`${BASE}/ajax/server?get=${encodeURIComponent(linkId)}`, { headers: apiHeaders(), timeoutMs: 15000 }) || {});
        const embedUrl = serverInfo.result?.url || "";
        if (!embedUrl.includes("megaplay")) continue;
        const embedPage = await cfFetch(embedUrl, { headers: { "User-Agent": UA, Referer: `${BASE}/` }, timeoutMs: 15000 });
        if (!embedPage || embedPage.status >= 400) continue;
        const dataId = embedPage.body.match(/data-id="(\d+)"/);
        if (!dataId) continue;
        const origin = new URL(embedUrl).origin;
        const sParam = new URL(embedUrl).searchParams.get("s") || "";
        const sources = (await cfJson<{ enc?: string; tracks?: { kind?: string; file?: string; label?: string }[]; intro?: { end?: number } | null; outro?: { end?: number } | null }>(
          `${origin}/stream/getSourcesNew?id=${dataId[1]}${sParam ? `&s=${sParam}` : ""}`,
          { headers: { "User-Agent": UA, "X-Requested-With": "XMLHttpRequest", Referer: embedUrl }, timeoutMs: 15000 }
        ) || {}) as { enc?: string; tracks?: { kind?: string; file?: string; label?: string }[]; intro?: { end?: number } | null; outro?: { end?: number } | null };
        if (!sources.enc) continue;
        const streamUrl = decryptSources(sources.enc);
        if (!streamUrl) continue;
        const subtitles = (sources.tracks || [])
          .filter((tr) => tr.kind === "captions" && tr.file)
          .map((tr) => ({ label: tr.label || "Subtitle", url: tr.file as string }));
        servers.push({
          id: `anikoto:${linkId}:${episode}`,
          label: `${name} ${dub ? "Dub" : "Sub"}`,
          group: "Anikoto",
          quality: "auto",
          url: streamUrl,
          type: "hls",
          headers: { "User-Agent": UA, Referer: `${origin}/` },
          subtitles: subtitles.length ? subtitles : undefined,
          intro: sources.intro && sources.intro.end ? (sources.intro as unknown as { start: number; end: number }) : null,
          outro: sources.outro && sources.outro.end ? (sources.outro as unknown as { start: number; end: number }) : null,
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
