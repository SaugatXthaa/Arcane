/** Final probes: animeya all players + anizone snapshot parse. */
process.env.DATA_DIR = "/tmp/diag-lanes4";
await (await import("node:fs/promises")).rm("/tmp/diag-lanes4", { recursive: true, force: true });
const T0 = Date.now();
const log = (n, msg) => console.log(`[${String(Math.round((Date.now() - T0) / 100) / 10).padStart(5)}s] ${n}: ${msg}`);

const { cfFetch } = await import("/home/z/my-project/anime-app/lib/server/cfhttp.ts");
const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

// 1. animeya: dump ALL players of ep1
try {
  const fin = encodeURIComponent(JSON.stringify({ 0: { json: 18679 } }));
  const full = await cfFetch(`https://animeya.cc/api/trpc/episode.getEpisodeFullById?batch=1&input=${fin}`, { headers: { "User-Agent": UA, Accept: "application/json" }, timeoutMs: 20000, accept: "application/json" });
  const json = JSON.parse(full?.body || "[]");
  const ed = json?.[0]?.result?.data?.json || {};
  log("animeya/players", JSON.stringify((ed.players || []).map(p => ({ name: p.name, type: p.type, subType: p.subType, langue: p.langue, url: (p.url || "").slice(0, 90), quality: p.quality })), null, 1));
  log("animeya/keys", JSON.stringify(Object.keys(ed)));
} catch (e) { log("animeya", "ERR " + (e?.message || e)); }

// 2. anizone: parse the wire:snapshot of the search page for slugs
try {
  const res = await cfFetch("https://anizone.to/?s=" + encodeURIComponent("Attack on Titan"), { headers: { "User-Agent": UA, Accept: "text/html,*/*" }, referer: "https://anizone.to/", timeoutMs: 15000 });
  const body = res?.body || "";
  const snaps = [...body.matchAll(/wire:snapshot="([^"]*)"/gi)].map(m => m[1]);
  log("anizone/snapcount", String(snaps.length));
  const decoded = snaps.map(s => s.replace(/&#x([0-9a-fA-F]+);/g, (_, h) => String.fromCharCode(parseInt(h, 16))).replace(/&#(\d+);/g, (_, n) => String.fromCharCode(Number(n))).replace(/&quot;/g, '"').replace(/&amp;/g, "&"));
  for (let i = 0; i < Math.min(decoded.length, 6); i++) {
    const d = decoded[i];
    if (d.length > 80 && /slug|anime/i.test(d)) log(`anizone/snap${i}`, d.slice(0, 300));
  }
  // also check raw html for slugs anywhere
  const slugHits = [...body.matchAll(/["']\/anime\/([a-z0-9-]+)["']/gi)].map(m => m[1]);
  log("anizone/slug-hits", JSON.stringify([...new Set(slugHits)].slice(0, 10)));
} catch (e) { log("anizone", "ERR " + (e?.message || e)); }
process.exit(0);
