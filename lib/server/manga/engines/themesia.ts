/**
 * MangaThemesia engine (WordPress "Themesia" theme) — 114 catalog sites.
 * Ported from keiyoushi/extensions-source lib-multisrc/mangathemesia and the
 * Yomou driver: ?s= search, /manga/?order=popular listing, ts + _wpn page
 * params on the reader, admin-ajax for view counts.
 */
import {
  abs, cleanTitle, cleanText, dom, imgWrap, pageOf,
  type EngineContext, type MangaCard, type MangaChapterRow, type MangaDetails, type MangaEngine,
} from "./base";

const SEL = {
  item: ".listupd .bs .bsx, .listupd .hotSlider .item, div.mrgn > div",
  title: "h2, h3, .tt",
  cover: "img",
  link: "a",
  rating: ".numscore, .rating i",
  chapter: ".eplister li, #chapterlist li",
  chapterLink: "a",
  chapterNum: ".chapternum, .lchx",
  chapterDate: ".chapterdate",
  pageImg: "#readerarea img, .reading-content img, img.ts-post-image",
};

export const themesiaEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    const dir = ctx.src.overrides.mangaUrlDirectory || "/manga";
    const ord = order === "popular" ? "popular" : order === "rating" ? "rating" : "update";
    const url = `${ctx.src.base}${dir}/?page=${p}&order=${ord}`;
    return parseListing(url, ctx, p);
  },

  async search(ctx, q, page) {
    const p = pageOf(page);
    const url = `${ctx.src.base}/?s=${encodeURIComponent(q)}&page=${p}`;
    return parseListing(url, ctx, p);
  },

  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : `${ctx.src.base}/${mangaId.replace(/^\/+/, "")}`;
    const { text } = await engFetchHTML(url, ctx);
    const $ = dom(text);
    const title = cleanTitle($(".entry-title, h1.entry-title").first().text() || $("h1").first().text() || ctx.src.name);
    const cover = abs(ctx.src.base, $(".thumb img, .wp-manga-cover img, img.ts-post-image").first().attr("src") || $(".thumb img").attr("data-src"));
    const description = cleanText($(".entry-content-single, .summary__content, .desc, .entry-content p").first().text());
    const tags = $(".genre, .mgen a, .genres-content a").map((_, el) => cleanText($(el).text())).get().slice(0, 10);
    const status = cleanText($(".imptdt:contains('Status') i, .status i, .imptdt i").first().text());
    const author = cleanText($(".fmed:contains('Author') span, .author-content").first().text());
    const year = Number(cleanText($(".imptdt:contains('Released') i, .year").first().text())) || undefined;
    const chapters = await themesiaEngine.chapters(ctx, mangaId);
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, tags, status, author, year, chapters };
  },

  async chapters(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : `${ctx.src.base}/${mangaId.replace(/^\/+/, "")}`;
    const { text } = await engFetchHTML(url, ctx);
    const $ = dom(text);
    const rows: MangaChapterRow[] = [];
    $(SEL.chapter).each((_, el) => {
      const a = $(el).find(SEL.chapterLink).first();
      const href = abs(ctx.src.base, a.attr("href"));
      if (!href || !/^https?:/.test(href)) return;
      const numText = cleanText($(el).find(".chapternum, .lchx, .chapter-num").first().text() || a.text());
      rows.push({
        id: href.replace(ctx.src.base + "/", ""),
        chapter: chapterNo(numText) || numText,
        title: numText,
        date: cleanText($(el).find(".chapterdate").first().text()),
      });
    });
    // newest first as stored on the page
    return rows.reverse();
  },

  async pages(ctx, chapterId) {
    const url = chapterId.startsWith("http") ? chapterId : `${ctx.src.base}/${chapterId.replace(/^\/+/, "")}`;
    const { text } = await engFetchHTML(url, ctx, false);
    const $ = dom(text);
    const out: string[] = [];
    $(SEL.pageImg).each((_, el) => {
      const src = ($(el).attr("src") || $(el).attr("data-src") || $(el).attr("data-lazy-src") || "").trim();
      if (src && /^https?:|^\/\//.test(src)) out.push(src);
    });
    if (!out.length) {
      // TS reader payload (scripts carry ts_run + reading content)
      $("script").each((_, el) => {
        const t = $(el).html() || "";
        const m = t.match(/ts_reader\.run\((\{[\s\S]*\})\);?/);
        if (m) {
          try {
            const data = JSON.parse(m[1]) as Record<string, unknown>;
            const sources = (data as { sources?: Array<{ images?: string[] }> }).sources || [];
            for (const s of sources) for (const img of s.images || []) out.push(img);
          } catch { /* payload parse failure — fall back to empty */ }
        }
      });
    }
    return [...new Set(out)].map((u) => (u.startsWith("//") ? "https:" + u : u)).map((u) => imgWrap(u, ctx.src.base));
  },
};

async function parseListing(url: string, ctx: EngineContext, page: number): Promise<MangaCard[]> {
  const { text } = await engFetchHTML(url, ctx);
  const $ = dom(text);
  const cards: MangaCard[] = [];
  const seen = new Set<string>();
  const itemSel = ctx.src.overrides.searchMangaSelector || SEL.item;
  $(itemSel).each((_, el) => {
    const root = $(el);
    const a = root.find(SEL.link).first();
    const href = abs(ctx.src.base, a.attr("href"));
    if (!href || !/^https?:/.test(href) || !/\/(manga|series|komik|project)\//.test(href)) return;
    // the site's own "Text Mode / List Mode" toggle links live inside .listupd
    // too — they are UI, not series (the Text-Mode-as-manga bug)
    if (/list-mode|text-mode|mode=|\/mode\//i.test(href)) return;
    const title = cleanTitle(root.find(SEL.title).first().text() || a.attr("title") || a.text());
    if (!title) return;
    const id = href.replace(ctx.src.base + "/", "");
    if (seen.has(id)) return; // hot sliders render the same series twice
    seen.add(id);
    const cover = abs(ctx.src.base, root.find(SEL.cover).attr("src") || root.find(SEL.cover).attr("data-src"));
    const rating = Number(cleanText(root.find(SEL.rating).first().text())) || undefined;
    cards.push({ id, title, cover, sourceId: ctx.src.id, rating });
  });
  return cards;
}

function chapterNo(s: string): string {
  const m = s.match(/(?:chapter|ch\.?|ep\.?)\s*([\d.]+)/i);
  return m ? m[1] : s.replace(/^[^\d]*/, "").trim() || s;
}

import { engFetch as engFetchRaw } from "./base";
async function engFetchHTML(url: string, ctx: EngineContext, retry = true): Promise<{ status: number; text: string }> {
  const r = await engFetchRaw(url, ctx, { accept: "text/html,application/xhtml+xml,*/*" });
  return r;
}
