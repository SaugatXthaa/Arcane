/** Test all new lanes locally for Attack on Titan (anilist 16498) ep1. */
process.env.DATA_DIR = "/tmp/anime-data-test";
const titles = ["Attack on Titan", "Shingeki no Kyojin"];

const t0 = Date.now();
const label = (n, v) => console.log(`${n}: ${JSON.stringify(v).slice(0, 200)} (+${Date.now() - t0}ms)`);

const { anipmServers } = await import("/home/z/my-project/anime-app/lib/server/anipm.ts");
const { megaplayServers } = await import("/home/z/my-project/anime-app/lib/server/megaplay.ts");
const { justanimeServers } = await import("/home/z/my-project/anime-app/lib/server/justanime.ts");
const { vidlyServers } = await import("/home/z/my-project/anime-app/lib/server/vidly.ts");
const { kaaServers } = await import("/home/z/my-project/anime-app/lib/server/kaa.ts");

const results = await Promise.allSettled([
  anipmServers(16498, 1).then((s) => label("anipm", s.map((x) => `${x.label}|${x.audio}`))),
  megaplayServers(16498, 1).then((s) => label("megaplay", s.map((x) => `${x.label}|${x.audio}`))),
  justanimeServers(16498, 1).then((s) => label("justanime", s.map((x) => `${x.label}|${x.audio}`))),
  vidlyServers(16498, 1).then((s) => label("vidly", s.map((x) => `${x.label}|${x.audio}`))),
  kaaServers(titles, 1, false, 2013).then((s) => label("kaa", s.map((x) => `${x.label}|${x.audio}`))),
]);
for (const r of results) if (r.status === "rejected") console.log("REJECTED:", r.reason?.message || r.reason);
process.exit(0);
