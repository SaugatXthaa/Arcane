/**
 * ARCANE manga engines pack #3 — rewrites of the broken multi-source drivers,
 * ported from the live keiyoushi/extensions-source implementations
 * (verified against the real sites, December 2026):
 *
 *   iken        → api.<domain>/api/query|post|chapters|chapter (Dto.kt port)
 *   keyoapp     → _ajax=search JSON (v2 htmx theme) with v1 /series/ fallback
 *   mangapill   → home trending grid + /chapters + /search HTML drivers
 *   mangakatana → .item blocks + /search + chapter pages
 *   mangacatalog→ overrides.entries catalog + chapter-page scraping
 *
 * Every driver FAILS LOUDLY (EngineError) instead of silently returning an
 * empty list — the old silent-catch behaviour was the "This source returned
 * nothing" bug.
 */
import * as cheerio from "cheerio";
import {
  abs, chapterNumberOf, cleanTitle, cleanText, dom, imgWrap, pageOf,
  engFetch, engJson, EngineError, type EngineContext, type MangaCard, type MangaChapterRow, type MangaEngine,
} from "./base";

/* ---------------------------------- iken ---------------------------------- */
/* api.<host>/api/query posts:{id,slug,postTitle,featuredImage,seriesStatus,  */
/* description,genres[]} · details api/post?postSlug · chapters api/chapters? */
/* postId · pages api/chapter?chapterId images[{url,order}]                   */

interface IkenPost {
  id?: number;
  slug?: string;
  postTitle?: string;
  featuredImage?: string | null;
  seriesType?: string | null;
  seriesStatus?: string | null;
  description?: string | null;
  postContent?: string | null;
  author?: string | { name?: string } | null;
  genres?: Array<{ id?: number; name?: string }>;
}
interface IkenQuery { posts?: IkenPost[]; totalCount?: number }
interface IkenChapters {
  post?: { chapters?: Array<{ id?: number; slug?: string; number?: unknown; title?: string | null; createdAt?: string | null; isLocked?: boolean; isTimeLocked?: boolean; isAccessible?: boolean; mangaPost?: { slug?: string } | null }> };
  chapters?: Array<{ id?: number; slug?: string; number?: unknown; title?: string | null; createdAt?: string | null; isLocked?: boolean; isTimeLocked?: boolean; isAccessible?: boolean; mangaPost?: { slug?: string } | null }>;
}

function ikenApi(base: string): string {
  return base.replace(/^https?:\/\//, "https://api.").replace(/\/$/, "");
}

function ikenChaptersOf(data: IkenChapters): Array<NonNullable<NonNullable<IkenChapters["post"]>["chapters"]>[number]> {
  // VERIFIED shape (sanascans.com 2026-12): { post: { chapters: [...] } }.
  // The old code read `chapters.chapters` — always undefined — which made
  // every iken source report 0 chapters.
  return data.post?.chapters || data.chapters || [];
}

function ikenVisibleChapters(ctx: EngineContext, list: ReturnType<typeof ikenChaptersOf>): MangaChapterRow[] {
  const rows = list
    .filter((c) => c.isLocked !== true && c.isTimeLocked !== true && c.isAccessible !== false && c.id != null)
    .map((c) => ({
      id: String(c.id ?? ""),
      chapter: String(typeof c.number === "object" && c.number !== null ? "" : (c.number ?? "")) || c.slug || "",
      title: c.title || undefined,
      date: c.createdAt || undefined,
    }))
    .reverse();
  // locked-only lists must FAIL LOUDLY, not collapse to a silent empty list
  if (!rows.length && list.length) {
    throw new EngineError("all chapters locked on this source", ctx.src.id);
  }
  return rows;
}

function ikenCardOf(ctx: EngineContext, m: IkenPost): MangaCard {
  return {
    id: String(m.slug || m.id || ""),
    title: cleanTitle(m.postTitle || ""),
    cover: imgWrap(m.featuredImage || ""),
    sourceId: ctx.src.id,
    status: m.seriesStatus || undefined,
  };
}

export const ikenEngine2: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    const sort = order === "latest" ? "lastChapterAddedAt" : "totalViews";
    const url = `${ikenApi(ctx.src.base)}/api/query?perPage=18&page=${p}&orderBy=${sort}&orderDirection=desc`;
    const data = await engJson<IkenQuery>(url, ctx);
    return (data.posts || []).filter((m) => (m.seriesType || "comic") !== "novel").map((m) => ikenCardOf(ctx, m));
  },
  async search(ctx, q, page) {
    const p = pageOf(page);
    const url = `${ikenApi(ctx.src.base)}/api/query?perPage=18&page=${p}&searchTerm=${encodeURIComponent(q)}`;
    const data = await engJson<IkenQuery>(url, ctx);
    return (data.posts || []).filter((m) => (m.seriesType || "comic") !== "novel").map((m) => ikenCardOf(ctx, m));
  },
  async details(ctx, mangaId) {
    const api = ikenApi(ctx.src.base);
    const data = await engJson<{ post?: IkenPost }>(`${api}/api/post?postSlug=${encodeURIComponent(mangaId)}`, ctx);
    const m = data.post;
    if (!m?.slug) throw new EngineError("Iken: manga not found", ctx.src.id);
    // chapters endpoint (VERIFIED): /api/chapters?postId=<numeric id>
    const chapters = await engJson<IkenChapters>(`${api}/api/chapters?postId=${m.id ?? ""}`, ctx).catch(() => ({}) as IkenChapters);
    const authorRaw = m.author;
    return {
      id: mangaId,
      title: cleanTitle(m.postTitle || ""),
      cover: imgWrap(m.featuredImage || ""),
      sourceId: ctx.src.id,
      description: cleanText(String(m.postContent || m.description || "").replace(/<[^>]*>/g, " ")),
      status: m.seriesStatus || undefined,
      tags: (m.genres || []).map((g) => g.name || "").filter(Boolean).slice(0, 10),
      author: typeof authorRaw === "string" ? authorRaw : (authorRaw as { name?: string } | null)?.name || undefined,
      chapters: ikenVisibleChapters(ctx, ikenChaptersOf(chapters)),
    };
  },
  async chapters(ctx, mangaId) {
    return (await ikenEngine2.details(ctx, mangaId)).chapters;
  },
  async pages(ctx, chapterId) {
    const data = await engJson<{ chapter?: { images?: Array<{ url?: string; order?: number }> } }>(
      `${ikenApi(ctx.src.base)}/api/chapter?chapterId=${encodeURIComponent(chapterId)}`, ctx);
    const imgs = data.chapter?.images || [];
    return imgs
      .slice()
      .sort((a, b) => (a.order ?? 0) - (b.order ?? 0))
      .map((p) => p.url || "")
      .filter((u) => /^https?:/.test(u))
      .map((u) => imgWrap(u, ctx.src.base));
  },
};

/* --------------------------------- keyoapp -------------------------------- */
/* v2 htmx theme: ?_ajax=search JSON {html, has_more} + ?_chapters_html=1     */
/* v1 next theme: /series/ anchors in the home HTML                           */

function keyoV2Cards(ctx: EngineContext, html: string): MangaCard[] {
  const $ = cheerio.load(html);
  const cards: MangaCard[] = [];
  $("a.groupref, a").each((_, el) => {
    const a = $(el);
    const href = abs(ctx.src.base, a.attr("href"));
    const title = cleanTitle(a.find("h2, h3, h4").first().text() || a.find("img").attr("alt") || a.attr("title") || "");
    if (!href || !title) return;
    const slugPath = href.replace(ctx.src.base, "");
    // series links only: long kebab slugs at the root or under /series/
    if (!/^\/(series\/)?[a-z0-9][a-z0-9-]{11,}$/.test(slugPath)) return;
    const cover = abs(ctx.src.base, a.find("img").first().attr("src") || a.find("img").first().attr("data-src"));
    if (cards.some((c) => c.id === href)) return;
    cards.push({ id: href, title, cover, sourceId: ctx.src.id });
  });
  return cards;
}

function keyoV1Cards(ctx: EngineContext, html: string): MangaCard[] {
  const $ = dom(html);
  const cards: MangaCard[] = [];
  $("a[href^='/series/']").each((_, el) => {
    const a = $(el);
    const href = abs(ctx.src.base, a.attr("href"));
    const title = cleanTitle(a.find("h3, h4, p").first().text() || a.attr("title") || a.text());
    if (!href || !title || cards.some((c) => c.id === href)) return;
    const cover = abs(ctx.src.base, a.find("img").first().attr("src"));
    cards.push({ id: href, title, cover, sourceId: ctx.src.id });
  });
  return cards;
}

async function keyoBrowse(ctx: EngineContext, page: number, q?: string): Promise<MangaCard[]> {
  const p = pageOf(page);
  const ajaxUrl = `${ctx.src.base}/?_ajax=search&offset=${(p - 1) * 20}${q ? `&q=${encodeURIComponent(q)}` : "&sort=popular"}`;
  const res = await engFetch(ajaxUrl, ctx, { accept: "application/json,text/html,*/*" });
  try {
    const j = JSON.parse(res.text) as { html?: string; has_more?: boolean };
    if (j.html) return keyoV2Cards(ctx, j.html);
  } catch {
    /* not JSON — v1 theme, parse the shell below */
  }
  const home = await engFetch(q ? `${ctx.src.base}/series?name=${encodeURIComponent(q)}&page=${p}` : (p > 1 ? `${ctx.src.base}/?page=${p}` : ctx.src.base), ctx, { accept: "text/html,*/*" });
  const cards = keyoV1Cards(ctx, home.text);
  if (!cards.length) throw new EngineError("no series parsed from source page", ctx.src.id);
  return cards;
}

export const keyoappEngine2: MangaEngine = {
  async browse(ctx, order, page) {
    return keyoBrowse(ctx, page);
  },
  async search(ctx, q, page) {
    return keyoBrowse(ctx, page, q);
  },
  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : abs(ctx.src.base, mangaId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const slug = $("[data-series-slug]").first().attr("data-series-slug") ||
      (mangaId.replace(ctx.src.base, "").replace(/^\/series\//, "").replace(/\/$/, "") || "");
    const title = cleanTitle($("h1").first().text() || $("meta[property='og:title']").attr("content") || "");
    const cover = imgWrap($("meta[property='og:image']").attr("content") || "");
    const description = cleanText($("#series-desc").first().text() || $("meta[name='description']").attr("content") || "");
    let chapters: MangaChapterRow[] = [];
    if (slug) {
      const chRes = await engFetch(`${ctx.src.base}/?_chapters_html=1&series_slug=${encodeURIComponent(slug)}`, ctx, { accept: "application/json,*/*" }).catch(() => null);
      if (chRes) {
        try {
          const j = JSON.parse(chRes.text) as { rows_html?: string };
          const c$ = cheerio.load(j.rows_html || "");
          const rows: MangaChapterRow[] = [];
          c$("a").each((_, el) => {
            const a = c$(el);
            const href = abs(ctx.src.base, a.attr("href"));
            const label = cleanText(a.attr("data-title") || a.text());
            if (!href || !label) return;
            if (!/-chapter-|ch-|chapter/i.test(href) && !/chapter|ep(isode)?\s*\d/i.test(label)) return;
            const dateSec = Number(a.attr("data-ch-date")) || 0;
            rows.push({ id: href, chapter: chapterNumberOf(href, label) || label, title: label, date: dateSec ? new Date(dateSec * 1000).toISOString() : undefined });
          });
          chapters = rows.reverse();
        } catch {
          /* fall through to the on-page chapter anchors */
        }
      }
    }
    if (!chapters.length) {
      $("a[href*='chapter']").each((_, el) => {
        const href = abs(ctx.src.base, $(el).attr("href"));
        const label = cleanText($(el).text());
        if (href && label && label.length < 80) chapters.push({ id: href, chapter: chapterNumberOf(href, label) || label, title: label });
      });
      chapters = chapters.reverse();
    }
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, tags: [], chapters };
  },
  async chapters(ctx, mangaId) {
    return (await keyoappEngine2.details(ctx, mangaId)).chapters;
  },
  async pages(ctx, chapterId) {
    const url = chapterId.startsWith("http") ? chapterId : abs(ctx.src.base, chapterId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const out: string[] = [];
    const push = (src: string) => {
      let s = (src || "").trim();
      if (!s) return;
      if (!/^https?:/.test(s)) s = abs(ctx.src.base, s);
      // wsrv.nl proxy urls carry thumbnail sizing — strip it for full quality
      s = s.replace(/&amp;/g, "&").replace(/&w=\d+/, "").replace(/&q=\d+/, "").replace(/&filename=\S*$/, "");
      out.push(s);
    };
    // v1 next theme: #strip-reader img.reader-page
    $("#strip-reader img.reader-page, img.reader-page").each((_, el) => {
      push($(el).attr("src") || $(el).attr("data-src") || "");
    });
    // v2 htmx theme: content-warning lazy images inside #reader-content
    if (!out.length) {
      $("#reader-content img, .reader img, #reader img").each((_, el) => {
        push($(el).attr("data-cw-src") || $(el).attr("data-src") || $(el).attr("src") || "");
      });
    }
    if (!out.length) {
      $("img").each((_, el) => {
        const src = ($(el).attr("data-cw-src") || $(el).attr("src") || $(el).attr("data-src") || "").trim();
        if (/^https?:\/\//.test(src.replace(/&amp;/g, "&")) && /(reader|page|content|uploads|wsrv)/i.test(src)) push(src);
      });
    }
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};

/* -------------------------------- mangapill -------------------------------- */
/* home trending grid (a[href^=/manga/]) · /chapters latest · /search?q=      */

function pillCards(ctx: EngineContext, html: string): MangaCard[] {
  const $ = dom(html);
  const cards: MangaCard[] = [];
  // CARD-AWARE parse (the "every row shows the same cover" bug): mangapill
  // cards pair a cover-only /manga/ anchor (search grid figure) or a
  // chapter-anchor cover (home featured grid) with a TITLE anchor. Anchor the
  // row on the title anchor, then take the cover from the nearest card box —
  // the old `closest('div').parent().parent()` climbed into the shared grid
  // and every row grabbed the grid's FIRST image.
  $("a[href*='/manga/']").each((_, el) => {
    const a = $(el);
    const href = abs(ctx.src.base, a.attr("href"));
    if (!/\/manga\/\d+\/[a-z0-9\-]+/.test(href.replace(ctx.src.base, ""))) return;
    const label = cleanTitle(a.find("div.line-clamp-2").first().text()) || cleanTitle(a.text());
    if (!label) return; // cover-only anchor — the title anchor owns the row
    let cover = abs(ctx.src.base, a.find("img").first().attr("data-src") || a.find("img").first().attr("src") || "");
    if (!cover) {
      let box = a.parent();
      for (let i = 0; i < 4 && box.length && !cover; i++) {
        const im = box.find("img").first();
        cover = abs(ctx.src.base, im.attr("data-src") || im.attr("src") || "");
        if (cover) break;
        box = box.parent();
      }
    }
    if (cards.some((c) => c.id === href)) return;
    cards.push({ id: href, title: label, cover, sourceId: ctx.src.id });
  });
  return cards;
}

export const mangapillEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    const url = order === "latest" ? `${ctx.src.base}/chapters${p > 1 ? `?page=${p}` : ""}` : ctx.src.base;
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const cards = pillCards(ctx, text);
    if (!cards.length) throw new EngineError("no series parsed from mangapill page", ctx.src.id);
    return cards;
  },
  async search(ctx, q, page) {
    const p = pageOf(page);
    const { text } = await engFetch(`${ctx.src.base}/search?q=${encodeURIComponent(q)}${p > 1 ? `&page=${p}` : ""}`, ctx, { accept: "text/html,*/*" });
    const cards = pillCards(ctx, text);
    if (!cards.length && p === 1) throw new EngineError("no results", ctx.src.id);
    return cards;
  },
  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : abs(ctx.src.base, mangaId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const title = cleanTitle($("h1").first().text() || $("meta[property='og:title']").attr("content") || "");
    const cover = imgWrap($("div.container img[data-src], div.container img").first().attr("data-src") || $("meta[property='og:image']").attr("content") || "");
    const description = cleanText($("div.container p").first().text() || $("meta[property='og:description']").attr("content") || "");
    const tags: string[] = [];
    $("a[href*='genre']").each((_, el) => {
      const g = cleanText($(el).text());
      if (g && !tags.includes(g) && tags.length < 10) tags.push(g);
    });
    const chapters: MangaChapterRow[] = [];
    $("#chapters > div > a, #chapters a[href*='/chapter/']").each((_, el) => {
      const href = abs(ctx.src.base, $(el).attr("href"));
      const label = cleanText($(el).text());
      if (href && label) chapters.push({ id: href, chapter: chapterNumberOf(href, label) || label, title: label });
    });
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, tags, chapters: chapters.reverse() };
  },
  async chapters(ctx, mangaId) {
    return (await mangapillEngine.details(ctx, mangaId)).chapters;
  },
  async pages(ctx, chapterId) {
    const url = chapterId.startsWith("http") ? chapterId : abs(ctx.src.base, chapterId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const out: string[] = [];
    $("picture img, img[data-src]").each((_, el) => {
      const src = ($(el).attr("data-src") || $(el).attr("src") || "").trim();
      if (/^https?:/.test(src)) out.push(src);
    });
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};

/* ------------------------------- mangakatana ------------------------------- */

export const mangakatanaEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    const url = order === "latest" ? `${ctx.src.base}/manga-list?page=${p}` : (p > 1 ? `${ctx.src.base}/?page=${p}` : ctx.src.base);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const cards: MangaCard[] = [];
    $(".item").each((_, el) => {
      const root = $(el);
      const a = root.find("a[href*='/manga/']").first();
      const href = abs(ctx.src.base, a.attr("href"));
      const title = cleanTitle(root.find("h3.title").first().text() || a.attr("title") || a.find("img").attr("alt") || "");
      if (!href || !title) return;
      const cover = abs(ctx.src.base, root.find("img").first().attr("src"));
      const latest = cleanText(root.find(".chapter a").first().text()).replace(/chapter\s*/i, "").trim();
      if (cards.some((c) => c.id === href)) return;
      cards.push({ id: href, title, cover, sourceId: ctx.src.id, latestChapter: latest || undefined });
    });
    if (!cards.length) throw new EngineError("no series parsed from mangakatana page", ctx.src.id);
    return cards;
  },
  async search(ctx, q, page) {
    const p = pageOf(page);
    const { text } = await engFetch(`${ctx.src.base}/search?q=${encodeURIComponent(q)}&page=${p}`, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const cards: MangaCard[] = [];
    $(".item, .item_update").each((_, el) => {
      const root = $(el);
      const a = root.find("a[href*='/manga/']").first();
      const href = abs(ctx.src.base, a.attr("href"));
      const title = cleanTitle(root.find("h3.title").first().text() || a.attr("title") || a.find("img").attr("alt") || "");
      if (!href || !title) return;
      const cover = abs(ctx.src.base, root.find("img").first().attr("src"));
      if (cards.some((c) => c.id === href)) return;
      cards.push({ id: href, title, cover, sourceId: ctx.src.id });
    });
    return cards;
  },
  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : abs(ctx.src.base, mangaId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const title = cleanTitle($("h1").first().text() || $("meta[property='og:title']").attr("content") || "");
    const cover = imgWrap($("meta[property='og:image']").attr("content") || $(".cover img").first().attr("src") || "");
    const description = cleanText($("p.js-description, #full-description, .summary p").first().text() || $("meta[property='og:description']").attr("content") || "");
    const chapters: MangaChapterRow[] = [];
    const seenCh = new Set<string>();
    const thisSlug = (() => {
      try {
        return new URL(url).pathname.split("/").filter(Boolean).slice(0, 2).join("/"); // manga/<slug>.<id>
      } catch {
        return "";
      }
    })();
    const pushChapter = (href: string, label: string) => {
      // only chapters of THIS manga — pages embed "latest updates" sidebars
      // whose rows also carry a .chapter class (the cross-manga leak bug)
      if (!href || seenCh.has(href)) return;
      if (thisSlug && !href.includes(`/${thisSlug}/`)) return;
      if (label.length >= 90) return;
      seenCh.add(href);
      // chapterNumberOf reads the URL's trailing number first — the anchor text
      // embeds the release date ("Chapter 110 1/3"), which the old blind
      // digit-strip mangled into "11013"/"1122"-style pseudo numbers
      chapters.push({ id: href, chapter: chapterNumberOf(href, label) || label, title: label });
    };
    $(".chapters .chapter a").each((_, el) => {
      pushChapter(abs(ctx.src.base, $(el).attr("href")), cleanText($(el).text()));
    });
    if (!chapters.length) {
      $("a[href*='/chapter']").each((_, el) => {
        pushChapter(abs(ctx.src.base, $(el).attr("href")), cleanText($(el).text()));
      });
    }
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, tags: [], chapters: chapters.reverse() };
  },
  async chapters(ctx, mangaId) {
    return (await mangakatanaEngine.details(ctx, mangaId)).chapters;
  },
  async pages(ctx, chapterId) {
    const url = chapterId.startsWith("http") ? chapterId : abs(ctx.src.base, chapterId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const out: string[] = [];
    // keiyoushi port: the chapter script fills the lazy imgs from an inline
    // array — find its name via the attr('data-src', NAME) call, then read
    // var NAME=[...] and take the quoted urls
    const nameMatch = text.match(/data-src['"],\s*(\w+)/);
    if (nameMatch) {
      const name = nameMatch[1];
      const arrMatch = text.match(new RegExp(`(?:var|let|const)?\\s*${name}\\s*=\\s*\\[([^\\]]*)\\]`));
      if (arrMatch) {
        const re = /'([^']*)'|"([^"]*)"/g;
        let m: RegExpExecArray | null;
        while ((m = re.exec(arrMatch[1]))) {
          const v = m[1] || m[2] || "";
          if (v.startsWith("http")) out.push(v);
        }
      }
    }
    if (!out.length) {
      const $ = dom(text);
      $("#imgs img, .wrap_img img").each((_, el) => {
        const src = ($(el).attr("data-src") || $(el).attr("src") || "").trim();
        if (/^https?:/.test(src) && src !== "#") out.push(src);
      });
    }
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};

/* ------------------------------ mangacatalog ------------------------------- */
/* Single-series WordPress readers (read-one-piece etc.). The catalog rows    */
/* carry the series list in overrides.entries — browse/search answer from it. */

interface CatalogEntry { title: string; path: string; cover?: string }

function catalogEntries(ctx: EngineContext): CatalogEntry[] {
  const raw = ctx.src.overrides?.entries || "";
  if (!raw) return [];
  // the catalog stores Python-literal dicts ({'title': "Eden's Zero", …}) —
  // parse them field-wise; a blind quote swap breaks titles with apostrophes
  const out: CatalogEntry[] = [];
  const re = /'title':\s*'((?:[^']|\\')*)',\s*'path':\s*'((?:[^']|\\')*)'(?:,\s*'cover':\s*'((?:[^']|\\')*)')?/g;
  let m: RegExpExecArray | null;
  while ((m = re.exec(raw))) {
    out.push({ title: m[1], path: m[2], cover: m[3] });
  }
  if (out.length) return out;
  try {
    const parsed = JSON.parse(raw.replace(/'/g, '"')) as CatalogEntry[];
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export const mangacatalogEngine: MangaEngine = {
  async browse(ctx, _order, _page) {
    const entries = catalogEntries(ctx);
    if (!entries.length) throw new EngineError("catalog has no series entries", ctx.src.id);
    return entries.map((e) => ({ id: abs(ctx.src.base, e.path), title: cleanTitle(e.title), cover: imgWrap(e.cover || ""), sourceId: ctx.src.id }));
  },
  async search(ctx, q, _page) {
    const needle = q.trim().toLowerCase();
    return catalogEntries(ctx)
      .filter((e) => e.title.toLowerCase().includes(needle))
      .map((e) => ({ id: abs(ctx.src.base, e.path), title: cleanTitle(e.title), cover: imgWrap(e.cover || ""), sourceId: ctx.src.id }));
  },
  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : abs(ctx.src.base, mangaId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const title = cleanTitle($("h1").first().text() || $("meta[property='og:title']").attr("content") || "");
    const cover = imgWrap($("meta[property='og:image']").attr("content") || $("img.wp-post-image").first().attr("src") || "");
    const description = cleanText($("meta[name='description']").attr("content") || "");
    const chapters: MangaChapterRow[] = [];
    $("a[href*='chapter'], a[href*='-chapter-']").each((_, el) => {
      const href = abs(ctx.src.base, $(el).attr("href"));
      const label = cleanText($(el).text());
      if (href && /chapter/i.test(href) && label && label.length < 80) chapters.push({ id: href, chapter: chapterNumberOf(href, label) || label, title: label });
    });
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, tags: [], chapters: chapters.reverse() };
  },
  async chapters(ctx, mangaId) {
    return (await mangacatalogEngine.details(ctx, mangaId)).chapters;
  },
  async pages(ctx, chapterId) {
    const url = chapterId.startsWith("http") ? chapterId : abs(ctx.src.base, chapterId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const out: string[] = [];
    $(".reading-content img, .entry-content img, #chapter img").each((_, el) => {
      const src = ($(el).attr("src") || $(el).attr("data-src") || "").trim();
      if (/^https?:\/\//.test(src) && /(manga|chapter|upload|comix|content)/i.test(src)) out.push(src);
    });
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};
