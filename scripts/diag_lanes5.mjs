/** Probe: animeya downloadLinks + anizone browse/watch patterns. */
process.env.DATA_DIR = "/tmp/diag-lanes5";
await (await import("node:fs/promises")).rm("/tmp/diag-lanes5", { recursive: true, force: true });
const T0 = Date.now();
const log = (n, msg) => console.log(`[${String(Math.round((Date.now() - T0) / 100) / 10).padStart(5)}s] ${n}: ${msg}`);

const { cfFetch } = await import("/home/z/my-project/anime-app/lib/server/cfhttp.ts");
const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

// 1. animeya downloadLinks
try {
  const fin = encodeURIComponent(JSON.stringify({ 0: { json: 18679 } }));
  const full = await cfFetch(`https://animeya.cc/api/trpc/episode.getEpisodeFullById?batch=1&input=${fin}`, { headers: { "User-Agent": UA, Accept: "application/json" }, timeoutMs: 20000, accept: "application/json" });
  const ed = JSON.parse(full?.body || "[]")?.[0]?.result?.data?.json || {};
  log("animeya/downloadLinks", JSON.stringify((ed.downloadLinks || []).slice(0, 6).map(d => ({ ...(d.name ? { name: d.name } : {}), type: d.type, url: (d.url || d.file || "").slice(0, 110), subType: d.subType, langue: d.langue })), null, 0));
  log("animeya/dlKeys", JSON.stringify((ed.downloadLinks || [])[0] ? Object.keys(ed.downloadLinks[0]) : []));
} catch (e) { log("animeya/dl", "ERR " + (e?.message || e)); }

// 2. anizone /anime browse page
try {
  const res = await cfFetch("https://anizone.to/anime", { headers: { "User-Agent": UA, Accept: "text/html,*/*" }, referer: "https://anizone.to/", timeoutMs: 15000 });
  const body = res?.body || "";
  log("anizone/browse", `HTTP ${res?.status} ${body.length}b`);
  const slugs = [...body.matchAll(/\/anime\/([a-z0-9-]+)/gi)].map(m => m[1]);
  log("anizone/browse-slugs", JSON.stringify([...new Set(slugs)].slice(0, 15)));
  const snaps = [...body.matchAll(/wire:snapshot="([^"]*)"/gi)].map(m => m[1]);
  log("anizone/browse-snaps", String(snaps.length));
  // Try a probable AoT slug directly on watch
  for (const cand of ["shingeki-no-kyojin", "attack-on-titan", "shingeki-no-kyojin-2013"]) {
    const w = await cfFetch(`https://anizone.to/watch/${cand}/1`, { headers: { "User-Agent": UA, Accept: "text/html,*/*" }, referer: "https://anizone.to/anime", timeoutMs: 12000 });
    log(`anizone/watch/${cand}`, `HTTP ${w?.status} ${(w?.body || "").length}b`);
    if (w?.status === 200 && (w.body || "").length > 5000) {
      const iframe = (w.body || "").match(/<iframe[^>]+src=["']([^"']+)["']/i);
      const snapMatch = (w.body || "").match(/wire:snapshot="([^"]*)"/);
      log("anizone/watch-detail", `iframe=${iframe ? iframe[1].slice(0, 100) : "none"} snap=${snapMatch ? "yes" : "no"}`);
      break;
    }
  }
} catch (e) { log("anizone", "ERR " + (e?.message || e)); }
process.exit(0);
