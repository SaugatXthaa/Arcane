/** Step-by-step debug of anizone + animeya lanes. */
process.env.DATA_DIR = "/tmp/diag-lanes2";
await (await import("node:fs/promises")).rm("/tmp/diag-lanes2", { recursive: true, force: true });
const T0 = Date.now();
const log = (n, msg) => console.log(`[${String(Math.round((Date.now() - T0) / 100) / 10).padStart(5)}s] ${n}: ${msg}`);
const titles = ["Attack on Titan", "Shingeki no Kyojin"];

const { cfFetch } = await import("/home/z/my-project/anime-app/lib/server/cfhttp.ts");
const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

// ---- ANIZONE ----
try {
  const res = await cfFetch("https://anizone.to/?s=" + encodeURIComponent("Attack on Titan"), { headers: { "User-Agent": UA, Accept: "text/html,*/*" }, referer: "https://anizone.to/", timeoutMs: 15000 });
  log("anizone/search", `HTTP ${res?.status}, ${res?.body?.length}b`);
  const slugs = [...(res?.body || "").matchAll(/<a[^>]+href="https?:\/\/anizone\.to\/anime\/([^"']+)"/gi)].map(m => m[1].replace(/\/$/, ""));
  log("anizone/slugs", JSON.stringify([...new Set(slugs)].slice(0, 8)));
  if (slugs.length) {
    const slug = [...new Set(slugs)][0];
    const w = await cfFetch(`https://anizone.to/watch/${slug}/1`, { headers: { "User-Agent": UA, Accept: "text/html,*/*" }, referer: `https://anizone.to/anime/${slug}`, timeoutMs: 15000 });
    log("anizone/watch", `HTTP ${w?.status}, ${w?.body?.length}b`);
    const hasSnap = (w?.body || "").includes("wire:snapshot");
    log("anizone/snapshot", `present=${hasSnap}`);
    const iframe = (w?.body || "").match(/<iframe[^>]+src=["']([^"']+)["']/i);
    log("anizone/iframe", iframe ? iframe[1].slice(0, 140) : "none");
    const m3u8 = (w?.body || "").match(/src=["']([^"']*\.m3u8[^"']*)["']/i);
    log("anizone/m3u8", m3u8 ? m3u8[1].slice(0, 140) : "none");
    // dump any candidate strings
    const cands = [...(w?.body || "").matchAll(/["'](\/[^"']*(?:watch|embed|video)[^"']*)["']/gi)].map(m => m[1]).slice(0, 10);
    log("anizone/candidates", JSON.stringify(cands));
  }
} catch (e) { log("anizone", "ERR " + (e?.message || e)); }

// ---- ANIMEYA ----
try {
  const res = await cfFetch("https://animeya.cc/browser?search=" + encodeURIComponent("Attack on Titan"), { headers: { "User-Agent": UA, Accept: "text/html,*/*", Referer: "https://animeya.cc/" }, timeoutMs: 20000 });
  log("animeya/browser", `HTTP ${res?.status}, ${res?.body?.length}b`);
  const slugs = [...(res?.body || "").matchAll(/href="\/watch\/([a-z0-9-]+)"/gi)].map(m => m[1]);
  log("animeya/slugs", JSON.stringify([...new Set(slugs)].slice(0, 8)));
  if (slugs.length) {
    const slug = slugs.find(s => s.endsWith("-16498")) || [...new Set(slugs)][0];
    const input = encodeURIComponent(JSON.stringify({ 0: { json: { slug, page: 1, pageSize: 100 } } }));
    const eps = await cfFetch(`https://animeya.cc/api/trpc/episode.getAllEpisodesByMediaSlugWithPagination?batch=1&input=${input}`, { headers: { "User-Agent": UA, Accept: "application/json", Referer: `https://animeya.cc/watch/${slug}` }, timeoutMs: 20000, accept: "application/json" });
    log("animeya/eps", `HTTP ${eps?.status}, ${(eps?.body || "").slice(0, 200)}`);
  }
} catch (e) { log("animeya", "ERR " + (e?.message || e)); }
process.exit(0);
