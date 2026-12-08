/**
 * Madara engine (WordPress Madara theme) — 91 catalog sites.
 * Ported from keiyoushi lib-multisrc/madara: ?m_orderby= listing, /?s=
 * search, admin-ajax chapter loading, <div class="reading-content"> pages.
 */
import {
  abs, cleanTitle, cleanText, dom, imgWrap, pageOf,
  engFetch, type EngineContext, type MangaCard, type MangaChapterRow, type MangaDetails, type MangaEngine,
} from "./base";

export const madaraEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    const dir = ctx.src.overrides.mangaUrlDirectory || "/manga";
    const ob = order === "popular" ? "popular" : order === "rating" ? "rating" : "latest";
    const url = `${ctx.src.base}${dir}/page/${p}/?m_orderby=${ob}`;
    return parseListing(url, ctx);
  },

  async search(ctx, q, page) {
    const p = pageOf(page);
    const url = `${ctx.src.base}/page/${p}/?s=${encodeURIComponent(q)}&post_type=wp-manga`;
    return parseListing(url, ctx);
  },

  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : `${ctx.src.base}/${mangaId.replace(/^\/+/, "")}`;
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const title = cleanTitle($(".post-title h1, .post-title h3, h1").first().text());
    const cover = abs(ctx.src.base, $(".summary_image img").first().attr("src") || $(".summary_image img").attr("data-src"));
    const description = cleanText($("div.summary__content, .description-summary .summary__content").first().text());
    const tags = $(".genres-content a").map((_, el) => cleanText($(el).text())).get().slice(0, 10);
    const status = cleanText($(".post-status .summary-content:contains('Status')").first().text()) || cleanText($('.post-status_item:contains("Status")').next().text());
    const author = cleanText($(".author-content a").first().text());
    const year = Number(cleanText($(".post-content_item:contains('Released') .summary-content").first().text())) || undefined;
    const chapters = await madaraEngine.chapters(ctx, mangaId);
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, tags, status, author, year, chapters };
  },

  async chapters(ctx, mangaId) {
    const mangaUrl = mangaId.startsWith("http") ? mangaId : `${ctx.src.base}/${mangaId.replace(/^\/+/, "")}`;
    // Madara loads chapters via admin-ajax. MODERN THEMES pass the numeric
    // post id (#manga-chapters-holder[data-id], verified on anikiga.com) —
    // posting the manga URL against them answers HTTP 400 / empty, which was
    // the "0 chapters" bug. The page is fetched once and used both to read
    // the data-id and as the embedded-chapters fallback.
    let pageText = "";
    try {
      const page = await engFetch(mangaUrl, ctx, { accept: "text/html,*/*" });
      pageText = page.text;
    } catch {
      /* unreachable page — the ajax attempt below still runs */
    }
    const idMatch = pageText.match(/manga-chapters-holder[^>]*data-id="(\d+)"/);
    let html = "";
    const ajaxBody = (value: string) =>
      new URLSearchParams({ action: "manga_get_chapters", manga: value }).toString();
    // 1st try: post id (modern themes) — only when the page revealed one
    if (idMatch) {
      try {
        const res = await engFetch(`${ctx.src.base}/wp-admin/admin-ajax.php`, ctx, {
          method: "POST",
          body: ajaxBody(idMatch[1]),
          accept: "text/html,*/*",
          referer: mangaUrl,
          extraHeaders: { "X-Requested-With": "XMLHttpRequest", "Sec-Fetch-Dest": "empty", "Sec-Fetch-Mode": "cors" },
        });
        if (res.text.includes("wp-manga-chapter")) html = res.text;
      } catch {
        /* fall through */
      }
    }
    // 2nd try: manga url (legacy themes)
    if (!html) {
      try {
        const res = await engFetch(`${ctx.src.base}/wp-admin/admin-ajax.php`, ctx, {
          method: "POST",
          body: ajaxBody(mangaUrl),
          accept: "text/html,*/*",
          referer: mangaUrl,
          extraHeaders: { "X-Requested-With": "XMLHttpRequest", "Sec-Fetch-Dest": "empty", "Sec-Fetch-Mode": "cors" },
        });
        if (res.text.includes("wp-manga-chapter")) html = res.text;
      } catch {
        /* fall through to the page */
      }
    }
    // 3rd: themes that embed the chapter list straight into the page
    let $ = dom(html || pageText);
    if ($(".wp-manga-chapter").length === 0 && pageText) {
      $ = dom(pageText);
    }
    const rows: MangaChapterRow[] = [];
    $(".wp-manga-chapter").each((_, el) => {
      const a = $(el).find("a").first();
      const href = abs(ctx.src.base, a.attr("href"));
      if (!href) return;
      const label = cleanText(a.text());
      rows.push({
        id: href.replace(ctx.src.base + "/", ""),
        chapter: chapterNo(label),
        title: label,
        date: cleanText($(el).find(".chapter-release-date i, .chapter-release-date").first().text()),
      });
    });
    return rows;
  },

  async pages(ctx, chapterId) {
    const url = chapterId.startsWith("http") ? chapterId : `${ctx.src.base}/${chapterId.replace(/^\/+/, "")}`;
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const out: string[] = [];
    $(".reading-content img, .read-container img").each((_, el) => {
      const src = ($(el).attr("src") || $(el).attr("data-src") || "").trim();
      if (src && /^https?:|^\/\//.test(src)) out.push(src.startsWith("//") ? "https:" + src : src);
    });
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};

async function parseListing(url: string, ctx: EngineContext): Promise<MangaCard[]> {
  const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
  const $ = dom(text);
  const cards: MangaCard[] = [];
  const itemSel = ctx.src.overrides.searchMangaSelector || "div.page-item-detail, .manga__item, .c-tabs-item__content";
  $(itemSel).each((_, el) => {
    const root = $(el);
    const a = root.find("h3 a, h4 a, .post-title a").first();
    const href = abs(ctx.src.base, a.attr("href"));
    if (!href) return;
    const title = cleanTitle(a.attr("title") || a.text());
    if (!title) return;
    const cover = abs(ctx.src.base, root.find("img").first().attr("src") || root.find("img").first().attr("data-src"));
    const rating = Number(cleanText(root.find(".post-total-rating .score, .score").first().text())) || undefined;
    cards.push({ id: href.replace(ctx.src.base + "/", ""), title, cover, sourceId: ctx.src.id, rating });
  });
  return cards;
}

function chapterNo(s: string): string {
  const m = s.match(/(?:chapter|ch\.?|episode|épisode)\s*([\d.]+)/i);
  return m ? m[1] : s.trim();
}
