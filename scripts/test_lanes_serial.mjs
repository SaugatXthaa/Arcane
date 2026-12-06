process.env.DATA_DIR = "/tmp/lanes-serial";
const fs = await import("node:fs/promises");
await fs.rm("/tmp/lanes-serial", { recursive: true, force: true });
const titles = ["Attack on Titan", "Shingeki no Kyojin"];

const mods = {
  animegg: () => import("/home/z/my-project/anime-app/lib/server/animegg.ts").then((m) => m.animeggServers(titles, 1)),
  anizone: () => import("/home/z/my-project/anime-app/lib/server/anizone.ts").then((m) => m.anizoneServers(titles, 1)),
  anime123: () => import("/home/z/my-project/anime-app/lib/server/anime123.ts").then((m) => m.anime123Servers(titles, 1)),
  mmani: () => import("/home/z/my-project/anime-app/lib/server/mmani.ts").then((m) => m.mmaniServers(titles, 1, 2013)),
  animepahe: () => import("/home/z/my-project/anime-app/lib/server/animepahe.ts").then((m) => m.animepaheServers(titles, 1)),
  mkissa: () => import("/home/z/my-project/anime-app/lib/server/mkissa.ts").then((m) => m.mkissaServers(16498, titles, 1)),
  animeya: () => import("/home/z/my-project/anime-app/lib/server/animeya.ts").then((m) => m.animeyaServers(titles, 1)),
};

for (const [name, fn] of Object.entries(mods)) {
  const t0 = Date.now();
  try {
    const r = await fn();
    console.log(`${name}: ${r.length} servers [${r.map((s) => s.label).join(" | ")}] ${Date.now() - t0}ms`);
  } catch (e) {
    console.log(`${name}: ERROR ${e.message}`);
  }
}
process.exit(0);
