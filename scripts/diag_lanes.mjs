/** Fresh lane diagnostics with CORRECT signatures + raw failure reasons. */
process.env.DATA_DIR = "/tmp/diag-lanes";
await (await import("node:fs/promises")).rm("/tmp/diag-lanes", { recursive: true, force: true });
const T0 = Date.now();
const log = (n, msg) => console.log(`[${String(Math.round((Date.now() - T0) / 1000)).padStart(3)}s] ${n}: ${msg}`);

const titles = ["Attack on Titan", "Shingeki no Kyojin"];
const AL = 16498, EP = 1;

// 1. anipm with the CURRENT signature (anilistId, titles, episode)
try {
  const { anipmServers } = await import("/home/z/my-project/anime-app/lib/server/anipm.ts");
  const s = await anipmServers(AL, titles, EP);
  log("anipm", `${s.length} servers: ${s.map(x => `${x.label}|${x.audio}`).join(", ") || "EMPTY"}`);
} catch (e) { log("anipm", "ERROR " + (e?.message || e)); }

// 2. raw probes of the failing origins through cfhttp + plain fetch
const { cfFetch } = await import("/home/z/my-project/anime-app/lib/server/cfhttp.ts");
const probes = [
  ["anipm-bootstrap", "https://anipm.pk/api/anime/playback-bootstrap/anilist/16498?ep=1&lang=sub&backup=1", "application/json"],
  ["anizone", "https://anizone.to/", "text/html"],
  ["animepahe", "https://animepahe.pw/", "text/html"],
  ["mkissa", "https://api.mkissa.net/graphql", "application/json"],
  ["animeya", "https://animeya.cc/", "text/html"],
];
for (const [name, url, accept] of probes) {
  const t = Date.now();
  try {
    const r = await cfFetch(url, { headers: { Accept: accept }, timeoutMs: 15000 });
    if (!r) { log(`probe/${name}`, `NULL response`); continue; }
    const body = r.body || "";
    log(`probe/${name}`, `HTTP ${r.status} ${Math.round((Date.now() - t) / 100) / 10}s ${body.length}b ${body.slice(0, 120).replace(/\s+/g, " ")}`);
  } catch (e) {
    log(`probe/${name}`, `FAIL ${Math.round((Date.now() - t) / 100) / 10}s ${(e?.message || e)}`);
  }
}
process.exit(0);
