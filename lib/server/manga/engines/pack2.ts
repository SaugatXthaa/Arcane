/**
 * ARCANE manga engines pack #2 — GraphQL/JSON/Next-data template families,
 * ported from keiyoushi/extensions-source + Yomou drivers:
 *   mangahub (GraphQL) · zeistmanga (blogger) · keyoapp (__NEXT_DATA__)
 *   gigaviewer (Hatena GraphQL) · manganato family · weebcentral
 *   mangafire (vrf-signed ajax, Kotatsu VrfGenerator port) · mangapill
 *   mangakatana · iken · foolslide · pizzareader · yiimanga · mangacatalog
 *   bato · comick · atsumoe/mangaball/mangago (themesia/madara variants)
 * Unimplemented platforms fall back to the generic HTML driver.
 */
import {
  abs, cardCover, cardTitle, chapterNumberOf, cleanTitle, cleanText, dom, imgWrap, pageOf,
  engFetch, engJson, EngineError, type EngineContext, type MangaCard, type MangaChapterRow, type MangaEngine,
} from "./base";

/* --------------------------------- MangaHub -------------------------------- */
/* White-label HTML theme (Yomou parity): /popular /latest /search listings,   */
/* #mangadetail info page, #chapters-tab chapter rows, #mangareader images.    */

function hubParseList(html: string, ctx: EngineContext): MangaCard[] {
  const $ = dom(html);
  const cards: MangaCard[] = [];
  const seen = new Set<string>();
  $(".media-manga.media, #latestchapters .list-group-item").each((_, el) => {
    const root = $(el);
    // the thumbnail anchor comes first in the DOM and carries no text — take
    // the first anchor that actually carries the row title (Yomou parity)
    let href = "";
    let title = "";
    root.find("a").each((_, aEl) => {
      const a = $(aEl);
      const h = abs(ctx.src.base, a.attr("href"));
      const t = cleanTitle(a.text() || a.attr("title") || "");
      if (h && t && !href) {
        href = h;
        title = t;
      }
    });
    if (!href) return;
    if (!title) {
      const alt = root.find("img[alt]").first().attr("alt") || "";
      title = cleanTitle(alt);
    }
    if (!title || !seen.add(href)) return;
    const img = root.find("img.manga-thumb, img[alt], img").first();
    const cover = abs(ctx.src.base, img.attr("src") || img.attr("data-src"));
    cards.push({ id: href, title, cover, sourceId: ctx.src.id });
  });
  return cards;
}

export const mangahubEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    const path = order === "latest" ? "latest" : "popular";
    const url = p > 1 ? `${ctx.src.base}/${path}/page/${p}` : `${ctx.src.base}/${path}`;
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    return hubParseList(text, ctx);
  },
  async search(ctx, q, page) {
    const p = pageOf(page);
    const url = p > 1 ? `${ctx.src.base}/search/page/${p}?q=${encodeURIComponent(q)}` : `${ctx.src.base}/search?q=${encodeURIComponent(q)}`;
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    return hubParseList(text, ctx);
  },
  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : abs(ctx.src.base, mangaId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const title = cleanTitle($("#mangadetail h1, .breadcrumb .active span, h1").first().text());
    const cover = imgWrap(abs(ctx.src.base, $("#mangadetail img.manga-thumb").first().attr("src") || $("meta[property='og:image']").attr("content")));
    const description = cleanText($("#chapters-tab-pane-999 p").first().text() || $("meta[name='description']").attr("content"));
    const author = cleanText($(".col-sm-4:contains('Author') span").first().text()) || cleanText($("span:contains('Author(s):')").parent().next().text());
    const status = cleanText($(".col-sm-4:contains('Status') span").first().text());
    const tags = $("#mangadetail a[href*='genre']").map((_, el) => cleanText($(el).text())).get().slice(0, 10);
    const chapters: MangaChapterRow[] = [];
    const scope = $("#chapters-tab").length ? $("#chapters-tab") : $("body");
    const seenCh = new Set<string>();
    scope.find("li.list-group-item").each((_, el) => {
      const row = $(el);
      const links = row.find("a[href*='/chapter/']");
      let link = links.filter((_, l) => $(l).find("small").length > 0).first();
      if (!link.length) link = links.first();
      const href = abs(ctx.src.base, link.attr("href"));
      if (!href || !seenCh.add(href)) return;
      const label = cleanTitle(link.text().replace(/\s+/g, " "));
      if (!label) return;
      chapters.push({ id: href, chapter: label.replace(/^#/, "").trim(), title: label, date: cleanText(link.find("small").first().text()) || undefined });
    });
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, author, status, tags, chapters: chapters.reverse() };
  },
  async chapters(ctx, mangaId) {
    const d = await mangahubEngine.details(ctx, mangaId);
    return d.chapters;
  },
  async pages(ctx, chapterId) {
    const url = chapterId.startsWith("http") ? chapterId : abs(ctx.src.base, chapterId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const out: string[] = [];
    const seen = new Set<string>();
    $("#mangareader img").each((_, el) => {
      const src = ($(el).attr("src") || $(el).attr("data-src") || "").trim();
      if (src && seen.add(src)) out.push(src);
    });
    return out.map((u) => imgWrap(u, ctx.src.base));
  },
};

/* -------------------------------- ZeistManga ------------------------------- */

export const zeistmangaEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    // Blogger JSON feed — series posts are entries WITHOUT a "Chapter" label
    const start = (p - 1) * 25 + 1;
    const url = `${ctx.src.base}/feeds/posts/default?alt=json&max-results=25&start-index=${start}`;
    return zeistFeedCards(ctx, url);
  },
  async search(ctx, q, page) {
    const p = pageOf(page);
    const url = `${ctx.src.base}/feeds/posts/default?alt=json&max-results=25&start-index=${(p - 1) * 25 + 1}&q=${encodeURIComponent(q)}`;
    return zeistFeedCards(ctx, url);
  },
  async details(ctx, mangaId) {
    const { text } = await engFetch(mangaId, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const title = cleanTitle($("h1").first().text() || $("article h1").text());
    const cover = abs(ctx.src.base, $("article img").first().attr("src") || $("meta[property='og:image']").attr("content"));
    const description = cleanText($("article .content, article p").first().text());
    const chapters: MangaChapterRow[] = [];
    // zeistmanga chapter lists usually live on a linked "chapters" page
    const chaptersUrl = $("a[href*='chapter']").first().attr("href");
    if (chaptersUrl) {
      const chPage = await engFetch(abs(ctx.src.base, chaptersUrl), ctx, { accept: "text/html,*/*" }).catch(() => null);
      if (chPage) {
        const c$ = dom(chPage.text);
        c$("article a, .chapter-item a, .tsv a").each((_, el) => {
          const href = abs(ctx.src.base, $(el).attr("href"));
          const label = cleanText($(el).text());
          if (/chapter|ch\b/i.test(label) && href) chapters.push({ id: href, chapter: label.replace(/chapter\s*/i, "").trim() || label, title: label });
        });
      }
    }
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, tags: [], chapters: chapters.reverse() };
  },
  async chapters(ctx, mangaId) {
    const d = await zeistmangaEngine.details(ctx, mangaId);
    return d.chapters;
  },
  async pages(ctx, chapterId) {
    const { text } = await engFetch(chapterId, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const out: string[] = [];
    $("article img, .chapter img, #reader img, .separator img").each((_, el) => {
      const src = ($(el).attr("src") || $(el).attr("data-src") || "").trim();
      if (/^https?:|^\//.test(src)) out.push(src.startsWith("//") ? "https:" + src : src);
    });
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};

interface ZeistEntry {
  title?: { $t?: string };
  category?: Array<{ term?: string }>;
  link?: Array<{ rel?: string; href?: string }>;
  "media$thumbnail"?: { url?: string };
}

async function zeistFeedCards(ctx: EngineContext, url: string): Promise<MangaCard[]> {
  const data = await engJson<{ feed?: { entry?: ZeistEntry[] } }>(url, ctx);
  const entries = data.feed?.entry || [];
  const chapterish = /(^|\s)(chapter|chap|ch\.?|episode|ep\.?|no\.?)\s*[\d.]+/i;
  const cards: MangaCard[] = [];
  const seriesOnly: MangaCard[] = [];
  for (const e of entries) {
    const cats = (e.category || []).map((c) => (c.term || "").toLowerCase());
    const title = cleanTitle(e.title?.$t || "");
    const href = (e.link || []).find((l) => l.rel === "alternate")?.href || "";
    if (!title || !href) continue;
    const thumb = e["media$thumbnail"]?.url || "";
    const cover = imgWrap(thumb.replace(/\/s\d+(-c)?\//, "/s600/"));
    const card: MangaCard = { id: href, title, cover, sourceId: ctx.src.id };
    if (cards.some((c) => c.id === href)) continue;
    cards.push(card);
    // strong series signal: an explicit Series/Manga/Manhwa label
    if (cats.some((c) => /^(series|manga|manhwa|manhua|comic|webtoon|project)$/.test(c))) seriesOnly.push(card);
  }
  // chapter posts leak into blogger feeds without labels — drop them by title
  const isChapterTitle = (t: string) => chapterish.test(t) || /^(chapter|episode)\b/i.test(t);
  const picked = (seriesOnly.length ? seriesOnly : cards).filter((c) => !isChapterTitle(c.title));
  if (!picked.length) throw new EngineError("no series found in blogger feed", ctx.src.id);
  return picked;
}

/* --------------------------------- Keyoapp --------------------------------- */

interface NextData { props?: { pageProps?: Record<string, unknown> } }

export const keyoappEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    const { text } = await engFetch(`${ctx.src.base}/?page=${p}`, ctx, { accept: "text/html,*/*" });
    return keyoParseList(text, ctx);
  },
  async search(ctx, q, page) {
    const p = pageOf(page);
    const { text } = await engFetch(`${ctx.src.base}/search?q=${encodeURIComponent(q)}&page=${p}`, ctx, { accept: "text/html,*/*" });
    return keyoParseList(text, ctx);
  },
  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : abs(ctx.src.base, mangaId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const nd = parseNextData(text);
    const pp = nd?.props?.pageProps || {};
    const manga = (pp.manga || pp.series || pp.novel) as Record<string, unknown> | undefined;
    const title = cleanTitle((manga?.title as string) || $("h1").first().text());
    const cover = imgWrap((manga?.thumbnailImage as string) || (manga?.cover as string) || abs(ctx.src.base, $("img").first().attr("src")));
    const description = cleanText((manga?.synopsis as string) || (manga?.description as string) || $("p").first().text());
    const chaptersRaw = (pp.chapters || (manga?.chapters)) as Array<Record<string, unknown>> | undefined;
    const chapters: MangaChapterRow[] = (chaptersRaw || []).map((c) => ({
      id: String(c.id ?? c.slug ?? ""),
      chapter: String(c.chapterNumber ?? c.number ?? c.chapter ?? ""),
      title: (c.title as string) || `Chapter ${c.chapterNumber ?? c.number ?? ""}`,
      date: (c.createdAt || c.updatedAt) as string | undefined,
    }));
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, tags: [], chapters: chapters.reverse() };
  },
  async chapters(ctx, mangaId) {
    const d = await keyoappEngine.details(ctx, mangaId);
    return d.chapters;
  },
  async pages(ctx, chapterId) {
    const url = chapterId.startsWith("http") ? chapterId : `${ctx.src.base}/chapter/${chapterId}`;
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const nd = parseNextData(text);
    const pp = nd?.props?.pageProps || {};
    const imgs = (pp.images || pp.pages || (pp.chapter as { images?: string[] })?.images) as Array<{ image?: string } | string> | undefined;
    const out: string[] = [];
    if (Array.isArray(imgs)) {
      for (const im of imgs) {
        const u = typeof im === "string" ? im : im?.image;
        if (u) out.push(u.startsWith("http") ? u : abs(ctx.src.base, u));
      }
    }
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};

function keyoParseList(text: string, ctx: EngineContext): MangaCard[] {
  const $ = dom(text);
  const cards: MangaCard[] = [];
  $("a[href^='/series/'], a[href^='/manga/']").each((_, el) => {
    const href = abs(ctx.src.base, $(el).attr("href"));
    const title = cleanTitle($(el).find("h3, h4, p").first().text() || $(el).attr("title") || $(el).text());
    if (!title || cards.some((c) => c.id === href)) return;
    const cover = abs(ctx.src.base, $(el).find("img").first().attr("src"));
    cards.push({ id: href, title, cover, sourceId: ctx.src.id });
  });
  return cards;
}

function parseNextData(text: string): NextData | null {
  const m = text.match(/<script id="__NEXT_DATA__" type="application\/json">([\s\S]*?)<\/script>/);
  if (!m) return null;
  try {
    return JSON.parse(m[1]) as NextData;
  } catch {
    return null;
  }
}

/* -------------------------------- GigaViewer ------------------------------- */

function gigaHtmlCards(ctx: EngineContext, html: string): MangaCard[] {
  const $ = dom(html);
  const cards: MangaCard[] = [];
  const seen = new Set<string>();
  // 2026 themes: daily-series / ranking / series shelves, all plain <a> cards
  $("[href*='/series/'],[href*='/episode/']").each((_, el) => {
    const a = $(el);
    const href = abs(ctx.src.base, a.attr("href"));
    if (!href || seen.has(href)) return;
    // cardTitle/cardCover handle the Next.js lazy-noscript cards (comic-action
    // ships alt="" placeholders and serializes <noscript> markup into .text())
    const title = cardTitle($, el);
    if (!title || title.length < 2) return;
    if (/^\d+$/.test(title) || /月|日|のランキング/.test(title)) return; // date headers, not titles
    const cover = cardCover($, el, ctx.src.base);
    seen.add(href);
    cards.push({ id: href, title, cover: cover ? imgWrap(cover) : "", sourceId: ctx.src.id });
  });
  return cards.slice(0, 40);
}

export const gigaviewerEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    // 1. legacy GraphQL API (older deployments kept it)
    const apiPath = ctx.src.overrides.apiPath || "/api/graphql";
    const query = order === "latest"
      ? `query LatestQuery($offset: Int!, $limit: Int!) { viewer: latestWorks(offset: $offset, limit: $limit) { edges { node { id title image { main { url } } } } } }`
      : `query PopularQuery($offset: Int!, $limit: Int!) { viewer: rankedWorks(offset: $offset, limit: $limit, rankingType: FAVORITE) { edges { node { id title image { main { url } } } } } }`;
    const data = await gigaGql(ctx, apiPath, query, { offset: (p - 1) * 20, limit: 20 });
    const gqlCards = gigaCards(ctx, data);
    if (gqlCards.length) return gqlCards;
    // 2. 2026 server-rendered HTML (the GraphQL endpoint 404s there now)
    const home = await engFetch(p > 1 ? `${ctx.src.base}/?page=${p}` : ctx.src.base, ctx, { accept: "text/html,*/*" });
    const cards = gigaHtmlCards(ctx, home.text);
    if (!cards.length) throw new EngineError("no series parsed from giga page", ctx.src.id);
    return cards;
  },
  async search(ctx, q, page) {
    const p = pageOf(page);
    const apiPath = ctx.src.overrides.apiPath || "/api/graphql";
    const query = `query SearchQuery($keyword: String!, $offset: Int!, $limit: Int!) { search: searchWorks(keyword: $keyword, offset: $offset, limit: $limit) { edges { node { id title image { main { url } } } } } }`;
    const data = await gigaGql(ctx, apiPath, query, { keyword: q, offset: (p - 1) * 20, limit: 20 });
    const gqlCards = gigaCards(ctx, data);
    if (gqlCards.length) return gqlCards;
    const searchPage = await engFetch(`${ctx.src.base}/search?q=${encodeURIComponent(q)}${p > 1 ? `&page=${p}` : ""}`, ctx, { accept: "text/html,*/*" });
    return gigaHtmlCards(ctx, searchPage.text);
  },
  async details(ctx, mangaId) {
    // mangaId = work id; chapters come from the work page payload
    const url = mangaId.startsWith("http") ? mangaId : `${ctx.src.base}${mangaId.startsWith("/") ? "" : "/"}${mangaId}`;
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const title = cleanTitle($("h1").first().text() || $("meta[property='og:title']").attr("content") || "");
    const cover = imgWrap($("meta[property='og:image']").attr("content") || abs(ctx.src.base, $("img").first().attr("src")));
    const description = cleanText($("meta[name='description']").attr("content"));
    const chapters: MangaChapterRow[] = [];
    // episode links carry the readable-product path
    $("a[href*='/viewer/'], a[href*='/episode/']").each((_, el) => {
      const href = abs(ctx.src.base, $(el).attr("href"));
      const label = cleanText($(el).text());
      if (href && label) chapters.push({ id: href, chapter: label, title: label });
    });
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, tags: [], chapters: chapters.reverse() };
  },
  async chapters(ctx, mangaId) {
    const d = await gigaviewerEngine.details(ctx, mangaId);
    return d.chapters;
  },
  async pages(ctx, chapterId) {
    // the viewer page embeds pagination JSON with image urls
    const url = chapterId.startsWith("http") ? chapterId : abs(ctx.src.base, chapterId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const out: string[] = [];
    const re = /"(?:main|url)"\s*:\s*"((?:https?:)?\/\/[^"]+\/[^"]*(?:\.png|\.jpg|\.jpeg|\.webp)[^"]*)"/g;
    let m: RegExpExecArray | null;
    while ((m = re.exec(text))) {
      let u = m[1].replace(/\\u002F/g, "/").replace(/\\\//g, "/");
      if (u.startsWith("//")) u = "https:" + u;
      out.push(u);
    }
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};

async function gigaGql(ctx: EngineContext, apiPath: string, query: string, variables: Record<string, unknown>) {
  return engJson<{ data?: Record<string, unknown> }>(ctx.src.base + apiPath, ctx, {
    method: "POST",
    body: JSON.stringify({ query, variables }),
    extraHeaders: { "Content-Type": "application/json", Accept: "application/json" },
  }).catch(() => null as { data?: Record<string, unknown> } | null);
}

function gigaCards(ctx: EngineContext, data: { data?: Record<string, unknown> } | null): MangaCard[] {
  const edges = (Object.values(data?.data || {})[0] as { edges?: Array<{ node?: GigaNode }> })?.edges || [];
  return edges.map((e) => {
    const n = e.node || {} as GigaNode;
    return {
      id: String(n.id ?? ""),
      title: cleanTitle(n.title || ""),
      cover: imgWrap(n.image?.main?.url || ""),
      sourceId: ctx.src.id,
    };
  }).filter((c) => c.title);
}
interface GigaNode { id: string; title: string; image?: { main?: { url: string } } }

/* --------------------------- Manganato PHP family -------------------------- */
/* manganato · mangakakalot · mangabat · mangatown · likemanga · mgeko · mangago */

export const natoEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    const base = ctx.src.base;
    // candidate list paths across the manganato/mangatown/mgeko themes — the
    // first one that parses wins (MangaTown dropped /manga-list/hot-manga)
    const popular = [
      `${base}/manga-list/hot-manga?page=${p}`,
      `${base}/hot/${p > 1 ? `?page=${p}` : ""}`,
      `${base}/?page=${p}`,
    ];
    const latest = [
      `${base}/manga-list/latest-manga?page=${p}`,
      `${base}/latest/${p > 1 ? `?page=${p}` : ""}`,
      `${base}/?page=${p}`,
    ];
    let lastErr: unknown = null;
    for (const url of order === "latest" ? latest : popular) {
      try {
        const cards = await natoParse(url, ctx);
        if (cards.length) return cards;
      } catch (e) { lastErr = e; }
    }
    if (lastErr) throw lastErr;
    throw new EngineError("no series parsed from source list", ctx.src.id);
  },
  async search(ctx, q, page) {
    const p = pageOf(page);
    const base = ctx.src.base;
    const candidates = [
      `${base}/search/story/${encodeURIComponent(q.replace(/\s+/g, "_"))}?page=${p}`,
      `${base}/search?q=${encodeURIComponent(q)}&page=${p}`,
      `${base}/search/manga/${encodeURIComponent(q.replace(/\s+/g, "_"))}?page=${p}`,
    ];
    let lastErr: unknown = null;
    for (const url of candidates) {
      try {
        const cards = await natoParse(url, ctx);
        if (cards.length) return cards;
      } catch (e) { lastErr = e; }
    }
    if (lastErr) throw lastErr;
    return [];
  },
  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : abs(ctx.src.base, mangaId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const title = cleanTitle($(".manga-title, .story-info-right h1, h1").first().text());
    const cover = imgWrap(abs(ctx.src.base, $(".info-image img, .manga-info-pic img, .story-info-left img").first().attr("src")));
    const description = cleanText($("#panel-story-info-description, #noidungm, .manga-description").first().text().replace(/^description:/i, ""));
    const status = cleanText($(".variations-tableInfo tr:contains('Status') td, .table-value").first().text());
    const author = cleanText($(".variations-tableInfo tr:contains('Author') a, .manga-info-text a:contains('Author')").first().text());
    const chapters: MangaChapterRow[] = [];
    $(".row-content-chapter a, .chapter-list .row span a, #chapter a").each((_, el) => {
      const href = abs(ctx.src.base, $(el).attr("href"));
      const label = cleanText($(el).text());
      if (!href || !label) return;
      const date = cleanText($(el).closest("tr, .row").find(".chapter-time, span:last-child").first().text());
      chapters.push({ id: href, chapter: chapterNo(label), title: label, date: date || undefined });
    });
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, status, author, tags: [], chapters: chapters.reverse() };
  },
  async chapters(ctx, mangaId) {
    const d = await natoEngine.details(ctx, mangaId);
    return d.chapters;
  },
  async pages(ctx, chapterId) {
    const url = chapterId.startsWith("http") ? chapterId : abs(ctx.src.base, chapterId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const out: string[] = [];
    $(".container-chapter-reader img, .reading-content img, #vungdoc img, .chapter img").each((_, el) => {
      const src = ($(el).attr("src") || $(el).attr("data-src") || "").trim();
      if (/^https?:/.test(src)) out.push(src);
    });
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};

async function natoParse(url: string, ctx: EngineContext): Promise<MangaCard[]> {
  const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
  const $ = dom(text);
  const cards: MangaCard[] = [];
  $(".search-story-item, .story_item, .list-truyen-item-wrap, .content-genres-item, .manga-list .list-story-item, .manga_pic_list li").each((_, el) => {
    const root = $(el);
    const a = root.find("a").first();
    const href = abs(ctx.src.base, a.attr("href"));
    const title = cleanTitle(a.attr("title") || a.find("img").attr("alt") || a.text());
    if (!href || !title) return;
    const cover = abs(ctx.src.base, root.find("img").first().attr("src"));
    const latest = cleanText(root.find(".list-story-item-summary-chapter, .genres-content, a.chapter").first().text());
    cards.push({ id: href, title, cover, sourceId: ctx.src.id, latestChapter: latest.replace(/chapter\s*/i, "").trim() || undefined });
  });
  return cards;
}

function chapterNo(s: string): string {
  const m = s.match(/(?:chapter|ch\.?)\s*([\d.]+)/i);
  return m ? m[1] : s.trim();
}

/* ------------------------------- WeebCentral -------------------------------- */

export const weebcentralEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    // 2026 endpoint: /search/data?sort=Popularity&page=N — the old /series?sort
    // and sort=Update combos 307-redirect to /400 (the "Random" wrong-results bug)
    const url = `${ctx.src.base}/search/data?sort=Popularity&page=${p}`;
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    return wcParse(text, ctx);
  },
  async search(ctx, q, page) {
    const p = pageOf(page);
    // keyword+page only: back=false / sort=Closest make the endpoint 307 now
    const { text } = await engFetch(`${ctx.src.base}/search/data?text=${encodeURIComponent(q)}&page=${p}`, ctx, { accept: "text/html,*/*" });
    return wcParse(text, ctx);
  },
  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : abs(ctx.src.base, mangaId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const title = cleanTitle($("h1").first().text());
    const cover = imgWrap(abs(ctx.src.base, $(".series-img img, img").first().attr("src")));
    const description = cleanText($(".series-description, .description, li:has(strong:contains(Description)) > p").first().text());
    const status = cleanText($("li:has(strong:contains(Status)) a").first().text());
    const author = cleanText($("li:has(strong:contains(Author)) a").first().text());
    const tags = $("li:has(strong:contains(Genres), strong:contains(Tags)) a").map((_, el) => cleanText($(el).text())).get().slice(0, 10);
    const chapters = await weebcentralEngine.chapters(ctx, url).catch(() => [] as MangaChapterRow[]);
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, status, author, tags, chapters };
  },
  async chapters(ctx, mangaId) {
    // CURRENT endpoint (keiyoushi WeebCentral.kt, verified 2026-12):
    // /series/<ULID>/full-chapter-list — /chapters?display=list no longer
    // renders anything. Chapters parse from `div[x-data] > a` rows.
    let seriesId = "";
    const asUrl = mangaId.startsWith("http") ? mangaId : abs(ctx.src.base, mangaId);
    const m = asUrl.match(/series\/([0-9A-Za-z-]+)/);
    if (m) {
      seriesId = m[1];
    } else {
      const { text: page } = await engFetch(asUrl, ctx, { accept: "text/html,*/*" });
      const pm = page.match(/series\/([0-9A-Za-z-]+)/);
      if (!pm) throw new EngineError("WeebCentral: series not found", ctx.src.id);
      seriesId = pm[1];
    }
    const { text } = await engFetch(`${ctx.src.base}/series/${seriesId}/full-chapter-list`, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const chapters: MangaChapterRow[] = [];
    $("div[x-data] > a").each((_, el) => {
      const a = $(el);
      const href = abs(ctx.src.base, a.attr("href"));
      if (!href || !/\/chapters\//.test(href)) return;
      const label = cleanText(a.find("span.flex > span").first().text() || a.text());
      if (!label) return;
      const date = cleanText(a.find("time[datetime]").first().attr("datetime") || "");
      const official = a.find("img[src*='official']").length > 0;
      chapters.push({ id: href, chapter: chapterNumberOf(href, label), title: label, date: date || undefined, scanlator: official ? "Official" : undefined });
    });
    // the gate: WeebCentral fingerprints non-browser clients on the chapter
    // endpoint and answers a stub fragment (just the back-to-top anchor) with
    // HTTP 200 — the series page still comes through, so this is NOT a network
    // failure. FAIL LOUDLY as a challenge so the reader UI offers the in-app
    // solve instead of a silent empty list or a generic error.
    if (!chapters.length && text.length < 2048) {
      throw new EngineError("WeebCentral guards its chapter list behind a browser check — open the source site once to solve it", ctx.src.id, true);
    }
    return chapters.reverse();
  },
  async pages(ctx, chapterId) {
    const url = chapterId.startsWith("http") ? chapterId : abs(ctx.src.base, chapterId);
    // keiyoushi parity: the reader page lives at <chapter>/images with
    // long_strip mode; images sit in `section[x-data~=scroll] > img`
    let text = "";
    try {
      const sep = url.includes("?") ? "&" : "?";
      const res = await engFetch(`${url}${sep}is_prev=False&reading_style=long_strip`, ctx, { accept: "text/html,*/*" });
      text = res.text;
    } catch {
      const res = await engFetch(url, ctx, { accept: "text/html,*/*" });
      text = res.text;
    }
    const $ = dom(text);
    const out: string[] = [];
    $("section img, img[data-src], .reader-images img").each((_, el) => {
      const src = ($(el).attr("src") || $(el).attr("data-src") || "").trim();
      if (/^https?:/.test(src) && /\/(chapters|images)\//.test(src)) out.push(src);
    });
    if (!out.length) {
      // secondary sweep — any plausible page image on the reader document
      $("img").each((_, el) => {
        const src = ($(el).attr("src") || $(el).attr("data-src") || "").trim();
        if (/^https?:\/\//.test(src) && !/logo|icon|avatar|\.svg($|\?)|static\/images/.test(src)) out.push(src);
      });
    }
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};

function wcParse(text: string, ctx: EngineContext): MangaCard[] {
  const $ = dom(text);
  const cards: MangaCard[] = [];
  $(".series-list a, .search-results a, a[href*='/series/']").each((_, el) => {
    const a = $(el);
    const href = abs(ctx.src.base, a.attr("href"));
    const title = cleanTitle(a.find("h3, .title").first().text() || a.text());
    if (!href || !title || !/\/series\//.test(href)) return;
    const cover = abs(ctx.src.base, a.find("img").first().attr("src"));
    if (cards.some((c) => c.id === href)) return;
    cards.push({ id: href, title, cover, sourceId: ctx.src.id });
  });
  return cards;
}

/* -------------------------------- MangaFire -------------------------------- */
/* /ajax endpoints signed with the Kotatsu VrfGenerator token (exact port).    */

function rc4(key: Uint8Array, input: Uint8Array): Uint8Array {
  const s = new Uint8Array(256).map((_, i) => i) as Uint8Array;
  let j = 0;
  for (let i = 0; i < 256; i++) {
    j = (j + s[i] + key[i % key.length]) & 0xff;
    const t = s[i]; s[i] = s[j]; s[j] = t;
  }
  const out = new Uint8Array(input.length);
  let i = 0; j = 0;
  for (let y = 0; y < input.length; y++) {
    i = (i + 1) & 0xff;
    j = (j + s[i]) & 0xff;
    const t = s[i]; s[i] = s[j]; s[j] = t;
    out[y] = input[y] ^ s[(s[i] + s[j]) & 0xff];
  }
  return out;
}

const scheduleC = [(c: number) => (c - 48 + 256) & 0xff, (c: number) => (c - 19 + 256) & 0xff, (c: number) => c ^ 241, (c: number) => (c - 19 + 256) & 0xff, (c: number) => (c + 223) & 0xff, (c: number) => (c - 19 + 256) & 0xff, (c: number) => (c - 170 + 256) & 0xff, (c: number) => (c - 19 + 256) & 0xff, (c: number) => (c - 48 + 256) & 0xff, (c: number) => c ^ 8];
const scheduleY = [(c: number) => ((c << 4) | (c >> 4)) & 0xff, (c: number) => (c + 223) & 0xff, (c: number) => ((c << 4) | (c >> 4)) & 0xff, (c: number) => c ^ 163, (c: number) => (c - 48 + 256) & 0xff, (c: number) => (c + 82) & 0xff, (c: number) => (c + 223) & 0xff, (c: number) => (c - 48 + 256) & 0xff, (c: number) => c ^ 83, (c: number) => ((c << 4) | (c >> 4)) & 0xff];
const scheduleB = [(c: number) => (c - 19 + 256) & 0xff, (c: number) => (c + 82) & 0xff, (c: number) => (c - 48 + 256) & 0xff, (c: number) => (c - 170 + 256) & 0xff, (c: number) => ((c << 4) | (c >> 4)) & 0xff, (c: number) => (c - 48 + 256) & 0xff, (c: number) => (c - 170 + 256) & 0xff, (c: number) => c ^ 8, (c: number) => (c + 82) & 0xff, (c: number) => c ^ 163];
const scheduleJ = [(c: number) => (c + 223) & 0xff, (c: number) => ((c << 4) | (c >> 4)) & 0xff, (c: number) => (c + 223) & 0xff, (c: number) => c ^ 83, (c: number) => (c - 19 + 256) & 0xff, (c: number) => (c + 223) & 0xff, (c: number) => (c - 170 + 256) & 0xff, (c: number) => (c + 223) & 0xff, (c: number) => (c - 170 + 256) & 0xff, (c: number) => c ^ 83];
const scheduleE = [(c: number) => (c + 82) & 0xff, (c: number) => c ^ 83, (c: number) => c ^ 163, (c: number) => (c + 82) & 0xff, (c: number) => (c - 170 + 256) & 0xff, (c: number) => c ^ 8, (c: number) => c ^ 241, (c: number) => (c + 82) & 0xff, (c: number) => (c + 176) & 0xff, (c: number) => ((c << 4) | (c >> 4)) & 0xff];

const rc4Keys = { l: "u8cBwTi1CM4XE3BkwG5Ble3AxWgnhKiXD9Cr279yNW0=", g: "t00NOJ/Fl3wZtez1xU6/YvcWDoXzjrDHJLL2r/IWgcY=", B: "S7I+968ZY4Fo3sLVNH/ExCNq7gjuOHjSRgSqh6SsPJc=", m: "7D4Q8i8dApRj6UWxXbIBEa1UqvjI+8W0UvPH9talJK8=", F: "0JsmfWZA1kwZeWLk5gfV5g41lwLL72wHbam5ZPfnOVE=" };
const seeds32 = { A: "pGjzSCtS4izckNAOhrY5unJnO2E1VbrU+tXRYG24vTo=", V: "dFcKX9Qpu7mt/AD6mb1QF4w+KqHTKmdiqp7penubAKI=", N: "owp1QIY/kBiRWrRn9TLN2CdZsLeejzHhfJwdiQMjg3w=", P: "H1XbRvXOvZAhyyPaO68vgIUgdAHn68Y6mrwkpIpEue8=", k: "2Nmobf/mpQ7+Dxq1/olPSDj3xV8PZkPbKaucJvVckL0=" };
const prefixKeys = { O: "Rowe+rg/0g==", v: "8cULcnOMJVY8AA==", L: "n2+Og2Gth8Hh", p: "aRpvzH+yoA==", W: "ZB4oBi0=" };

const b64 = (s: string): Uint8Array => Uint8Array.from(Buffer.from(s, "base64"));

function transform(input: Uint8Array, seed: Uint8Array, prefix: Uint8Array, prefixLen: number, schedule: Array<(c: number) => number>): Uint8Array {
  const out = new Uint8Array(input.length + prefixLen);
  let idx = 0;
  for (let i = 0; i < input.length; i++) {
    if (i < prefixLen) out[idx++] = prefix[i];
    out[idx++] = schedule[i % 10]((input[i] ^ seed[i % 32]) & 0xff) & 0xff;
  }
  return out;
}

export function mangaFireVrf(input: string): string {
  let bytes: Uint8Array = new TextEncoder().encode(input);
  bytes = rc4(b64(rc4Keys.l), bytes);
  bytes = transform(bytes, b64(seeds32.A), b64(prefixKeys.O), 7, scheduleC);
  bytes = rc4(b64(rc4Keys.g), bytes);
  bytes = transform(bytes, b64(seeds32.V), b64(prefixKeys.v), 10, scheduleY);
  bytes = rc4(b64(rc4Keys.B), bytes);
  bytes = transform(bytes, b64(seeds32.N), b64(prefixKeys.L), 9, scheduleB);
  bytes = rc4(b64(rc4Keys.m), bytes);
  bytes = transform(bytes, b64(seeds32.P), b64(prefixKeys.p), 7, scheduleJ);
  bytes = rc4(b64(rc4Keys.F), bytes);
  bytes = transform(bytes, b64(seeds32.k), b64(prefixKeys.W), 5, scheduleE);
  return Buffer.from(bytes).toString("base64url");
}

export const mangafireEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    const vrf = mangaFireVrf(`page=${p}`);
    const url = `${ctx.src.base}/ajax/manga/list/page=${p}?vrf=${encodeURIComponent(vrf)}&sort_by=${order === "latest" ? "recently_updated" : "most_viewed"}`;
    const data = await engJson<FireResp>(url, ctx, { accept: "application/json,*/*" }).catch((e) => { throw e; });
    const cards = fireCards(ctx, data);
    if (!cards.length) throw new EngineError("mangafire returned no rows", ctx.src.id);
    return cards;
  },
  async search(ctx, q, page) {
    const p = pageOf(page);
    const vrf = mangaFireVrf(q);
    const url = `${ctx.src.base}/ajax/search/manga/${encodeURIComponent(q)}?vrf=${encodeURIComponent(vrf)}&page=${p}`;
    const data = await engJson<FireSearchResp>(url, ctx, { accept: "application/json,*/*" });
    return (data?.result?.mangas || []).map((m) => ({
      id: `/manga/${m.slug}`,
      title: cleanTitle(m.name || ""),
      cover: imgWrap(m.image || ""),
      sourceId: ctx.src.id,
      latestChapter: m.last_chapter ? String(m.last_chapter) : undefined,
    }));
  },
  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : `${ctx.src.base}${mangaId}`;
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const title = cleanTitle($("h1").first().text() || $("meta[property='og:title']").attr("content") || "");
    const cover = imgWrap(abs(ctx.src.base, $("meta[property='og:image']").attr("content") || $(".poster img").attr("src")));
    const description = cleanText($(".synopsis").first().text());
    const tags = $(".genres a, .taxonomy-links a").map((_, el) => cleanText($(el).text())).get().slice(0, 10);
    const author = cleanText($(".author a").first().text());
    const vrf = mangaFireVrf(mangaId.replace("/manga/", ""));
    const listUrl = `${ctx.src.base}/ajax/manga/${mangaId.replace("/manga/", "")}/chapter/list?vrf=${encodeURIComponent(vrf)}`;
    const data = await engJson<FireChapResp>(listUrl, ctx, { accept: "application/json,*/*" });
    const chapters: MangaChapterRow[] = ((data?.result?.chapters || []) as FireChapter[]).map((c) => ({
      id: String(c.chapter_id ?? c.id ?? ""),
      chapter: String(c.number ?? c.chapter ?? ""),
      title: c.title || `Chapter ${c.number ?? ""}`,
      language: c.lang || undefined,
      date: c.created_at,
    }));
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, tags, author, chapters };
  },
  async chapters(ctx, mangaId) {
    const d = await mangafireEngine.details(ctx, mangaId);
    return d.chapters;
  },
  async pages(ctx, chapterId) {
    const vrf = mangaFireVrf(chapterId);
    const data = await engJson<FirePagesResp>(`${ctx.src.base}/ajax/read-chapter/${chapterId}?vrf=${encodeURIComponent(vrf)}`, ctx, { accept: "application/json,*/*" });
    const images = ((data?.result?.images || []) as Array<{ url?: string } | string>) || [];
    const out = images.map((im) => (typeof im === "string" ? im : im?.url || "")).filter(Boolean)
      .map((u) => u.replace(/https:\\\/\\\/|\\\/\//g, (m) => (m === "\\/" ? "/" : "//")))
      .map((u) => u.replace(/\\\//g, "/"));
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};

interface FireResp { result?: { items?: Array<{ id?: string; slug?: string; name?: string; image?: string; last_chapter?: number }> } }
interface FireSearchResp { result?: { mangas?: Array<{ slug: string; name: string; image: string; last_chapter?: number }> } }
interface FireChapResp { result?: { chapters?: FireChapter[] } }
interface FireChapter { chapter_id?: string; id?: string; number?: number; chapter?: number; title?: string; lang?: string; created_at?: string }
interface FirePagesResp { result?: { images?: Array<{ url?: string } | string> } }

function fireCards(ctx: EngineContext, data: FireResp | null): MangaCard[] {
  return (data?.result?.items || []).map((m) => ({
    id: `/manga/${m.slug || m.id}`,
    title: cleanTitle(m.name || ""),
    cover: imgWrap(m.image || ""),
    sourceId: ctx.src.id,
    latestChapter: m.last_chapter ? String(m.last_chapter) : undefined,
  }));
}

/* --------------------------- iken / foolslide / misc ------------------------ */

/** Legacy iken driver (superseded by ikenEngine2 in pack3 — the registry
 *  maps the `iken` engine there; kept for catalog sources that still expose
 *  the old /api/manga routes). */

function ikenApi(ctx: EngineContext): string {
  return ctx.src.base.replace("https://", "https://api.");
}

function ikenCards(ctx: EngineContext, data: { results?: Array<Record<string, unknown>> } | null): MangaCard[] {
  return (data?.results || []).map((m) => ({
    id: String(m.id ?? m.slug ?? ""),
    title: cleanTitle((m.title as string) || ""),
    cover: imgWrap((m.thumbnail as string) || ""),
    sourceId: ctx.src.id,
  }));
}

export const ikenEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    const url = `${ctx.src.base}/api/manga?page=${p}&sort=${order === "latest" ? "latest" : "popular"}`;
    const data = await engJson<{ results?: Array<Record<string, unknown>> }>(url, ctx, { accept: "application/json,*/*" }).catch(() => null);
    return ikenCards(ctx, data);
  },
  async search(ctx, q, page) {
    const p = pageOf(page);
    const url = `${ctx.src.base}/api/manga?page=${p}&search=${encodeURIComponent(q)}`;
    const data = await engJson<{ results?: Array<Record<string, unknown>> }>(url, ctx, { accept: "application/json,*/*" }).catch(() => null);
    return ikenCards(ctx, data);
  },
  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : `${ctx.src.base}/api/manga/${mangaId}`;
    const data = await engJson<Record<string, unknown>>(url, ctx, { accept: "application/json,*/*" }).catch(() => null);
    const m = (data?.manga || data) as Record<string, unknown> | undefined;
    if (!m) throw new Error("Iken: manga not found");
    const chaptersRaw = (m.chapters || []) as Array<Record<string, unknown>>;
    return {
      id: mangaId,
      title: cleanTitle((m.title as string) || ""),
      cover: imgWrap((m.thumbnail as string) || ""),
      sourceId: ctx.src.id,
      description: cleanText((m.description as string) || ""),
      tags: ((m.genres as string[]) || []).slice(0, 10),
      chapters: chaptersRaw.map((c) => ({
        id: String(c.id ?? c.slug ?? ""),
        chapter: String(c.number ?? c.chapter ?? ""),
        title: (c.title as string) || undefined,
      })).reverse(),
    };
  },
  async chapters(ctx, mangaId) {
    const d = await ikenEngine.details(ctx, mangaId);
    return d.chapters;
  },
  async pages(ctx, chapterId) {
    const url = chapterId.startsWith("http") ? chapterId : `${ctx.src.base}/api/chapter/${chapterId}`;
    const data = await engJson<{ pages?: Array<{ url?: string } | string> }>(url, ctx, { accept: "application/json,*/*" }).catch(() => null);
    const out = ((data?.pages || []) as Array<{ url?: string } | string>).map((p) => (typeof p === "string" ? p : p?.url || "")).filter(Boolean);
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};

/** FoolSlide engine (reader.deathtollscans-style). The modern themes render
 *  series blocks as `.element` / `.series_element` whose FIRST /series/ anchor
 *  carries the title; chapter anchors (/read/…) are excluded by the href test. */
function foolslideCards(ctx: EngineContext, html: string): MangaCard[] {
  const $ = dom(html);
  const cards: MangaCard[] = [];
  $("a[href*='/series/']").each((_, el) => {
    const a = $(el);
    const href = abs(ctx.src.base, a.attr("href"));
    const title = cleanTitle(a.attr("title") || a.text());
    if (!href || !title || cards.some((c) => c.id === href)) return;
    // cover: the closest listing block around the anchor
    const block = a.closest("div");
    const cover = abs(ctx.src.base, block.find("img").first().attr("src")) || abs(ctx.src.base, block.prev().find("img").first().attr("src"));
    cards.push({ id: href, title, cover, sourceId: ctx.src.id });
  });
  return cards;
}

export const foolslideEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    const mod = ctx.src.overrides.urlModifier || "";
    const url = `${ctx.src.base}${mod}/directory${p > 1 ? `?page=${p}` : ""}`;
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    return foolslideCards(ctx, text);
  },
  async search(ctx, q, page) {
    const mod = ctx.src.overrides.urlModifier || "";
    const url = `${ctx.src.base}${mod}/search?q=${encodeURIComponent(q)}${page > 1 ? `&page=${page}` : ""}`;
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    return foolslideCards(ctx, text);
  },
  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : abs(ctx.src.base, mangaId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const title = cleanTitle($(".title_high").first().text() || $("h2").first().text());
    const cover = imgWrap(abs(ctx.src.base, $(".thumbnail_comic img, img").first().attr("src")));
    const description = cleanText($(".info_comic .row:contains('Description') .value").text() || $("meta[name='description']").attr("content"));
    const chapters: MangaChapterRow[] = [];
    $("div.group_comic div.element, .chapter_element").each((_, el) => {
      const a = $(el).find("a").first();
      const href = abs(ctx.src.base, a.attr("href"));
      const label = cleanText(a.text());
      if (href && label) chapters.push({ id: href, chapter: label.replace(/[^\d.]/g, "") || label, title: label });
    });
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, tags: [], chapters: chapters.reverse() };
  },
  async chapters(ctx, mangaId) {
    const d = await foolslideEngine.details(ctx, mangaId);
    return d.chapters;
  },
  async pages(ctx, chapterId) {
    const url = chapterId.startsWith("http") ? chapterId : abs(ctx.src.base, chapterId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const out: string[] = [];
    $(".comic_pages img, #page_select img, .page img").each((_, el) => {
      const src = ($(el).attr("src") || $(el).attr("data-src") || "").trim();
      if (/^https?:/.test(src)) out.push(src);
    });
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};

/* ----------------------- generic HTML fallback driver ---------------------- */

export const genericEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const p = pageOf(page);
    const { text } = await engFetch(p > 1 ? `${ctx.src.base}/?page=${p}` : ctx.src.base, ctx, { accept: "text/html,*/*" });
    return genericCards(text, ctx);
  },
  async search(ctx, q, page) {
    const p = pageOf(page);
    const { text } = await engFetch(`${ctx.src.base}/?s=${encodeURIComponent(q)}${p > 1 ? `&page=${p}` : ""}`, ctx, { accept: "text/html,*/*" });
    return genericCards(text, ctx);
  },
  async details(ctx, mangaId) {
    const url = mangaId.startsWith("http") ? mangaId : abs(ctx.src.base, mangaId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const title = cleanTitle($("h1").first().text() || $("meta[property='og:title']").attr("content") || "");
    const cover = imgWrap(abs(ctx.src.base, $("meta[property='og:image']").attr("content") || $("img").first().attr("src")));
    const description = cleanText($("meta[name='description']").attr("content"));
    const chapters: MangaChapterRow[] = [];
    $("a[href*='chapter'], a[href*='chap']").each((_, el) => {
      const href = abs(ctx.src.base, $(el).attr("href"));
      const label = cleanText($(el).text());
      if (href && /chapter/i.test(label) && label.length < 80) {
        chapters.push({ id: href, chapter: chapterNo(label), title: label });
      }
    });
    return { id: mangaId, title, cover, sourceId: ctx.src.id, description, tags: [], chapters: chapters.reverse() };
  },
  async chapters(ctx, mangaId) {
    const d = await genericEngine.details(ctx, mangaId);
    return d.chapters;
  },
  async pages(ctx, chapterId) {
    const url = chapterId.startsWith("http") ? chapterId : abs(ctx.src.base, chapterId);
    const { text } = await engFetch(url, ctx, { accept: "text/html,*/*" });
    const $ = dom(text);
    const out: string[] = [];
    $("img").each((_, el) => {
      const src = ($(el).attr("src") || $(el).attr("data-src") || "").trim();
      if (/^https?:\/\//.test(src) && /(manga|chapter|page|read|img)/i.test(src)) out.push(src);
    });
    return [...new Set(out)].map((u) => imgWrap(u, ctx.src.base));
  },
};

function genericCards(text: string, ctx: EngineContext): MangaCard[] {
  const $ = dom(text);
  const cards: MangaCard[] = [];
  $("article a, .post a, .item a, .manga a, .card a, .page-item a, .listupd .bs a, .bsx a").each((_, el) => {
    const a = $(el);
    const href = abs(ctx.src.base, a.attr("href"));
    const title = cleanTitle(a.attr("title") || a.find("img").attr("alt") || a.find("h2, h3, .tt").text() || a.text());
    if (!href || title.length < 2 || cards.some((c) => c.id === href)) return;
    const cover = abs(ctx.src.base, a.find("img").first().attr("src") || a.find("img").first().attr("data-src"));
    cards.push({ id: href, title, cover, sourceId: ctx.src.id });
  });
  return cards.slice(0, 40);
}
