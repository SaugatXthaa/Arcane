/** Deeper: anizone search markup + animeya getEpisodeFullById. */
process.env.DATA_DIR = "/tmp/diag-lanes3";
await (await import("node:fs/promises")).rm("/tmp/diag-lanes3", { recursive: true, force: true });
const T0 = Date.now();
const log = (n, msg) => console.log(`[${String(Math.round((Date.now() - T0) / 100) / 10).padStart(5)}s] ${n}: ${msg}`);

const { cfFetch } = await import("/home/z/my-project/anime-app/lib/server/cfhttp.ts");
const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

// ANIZONE: dump the link shapes in search results
try {
  const res = await cfFetch("https://anizone.to/?s=" + encodeURIComponent("Attack on Titan"), { headers: { "User-Agent": UA, Accept: "text/html,*/*" }, referer: "https://anizone.to/", timeoutMs: 15000 });
  const body = res?.body || "";
  const allAnchors = [...body.matchAll(/<a[^>]+href=["']([^"']+)["']/gi)].map(m => m[1]);
  const uniq = [...new Set(allAnchors)].slice(0, 25);
  log("anizone/anchors", JSON.stringify(uniq, null, 0));
  const animeLinks = allAnchors.filter(h => /anime/i.test(h)).slice(0, 10);
  log("anizone/anime-links", JSON.stringify(animeLinks));
} catch (e) { log("anizone", "ERR " + (e?.message || e)); }

// ANIMEYA: full episode fetch
try {
  const slug = "attack-on-titan-16498";
  const input = encodeURIComponent(JSON.stringify({ 0: { json: { slug, page: 1, pageSize: 100 } } }));
  const eps = await cfFetch(`https://animeya.cc/api/trpc/episode.getAllEpisodesByMediaSlugWithPagination?batch=1&input=${input}`, { headers: { "User-Agent": UA, Accept: "application/json", Referer: `https://animeya.cc/watch/${slug}` }, timeoutMs: 20000, accept: "application/json" });
  const parsed = JSON.parse(eps?.body || "{}");
  const list = parsed?.[0]?.result?.data?.json?.eps || [];
  const ep1 = list.find(e => Number(e.episodeNumber) === 1);
  log("animeya/ep1", JSON.stringify(ep1));
  if (ep1?.id) {
    const fin = encodeURIComponent(JSON.stringify({ 0: { json: ep1.id } }));
    const full = await cfFetch(`https://animeya.cc/api/trpc/episode.getEpisodeFullById?batch=1&input=${fin}`, { headers: { "User-Agent": UA, Accept: "application/json", Referer: `https://animeya.cc/watch/${slug}` }, timeoutMs: 20000, accept: "application/json" });
    log("animeya/full", `HTTP ${full?.status}, ${(full?.body || "").slice(0, 600)}`);
  }
} catch (e) { log("animeya", "ERR " + (e?.message || e)); }
process.exit(0);
