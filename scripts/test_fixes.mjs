/** Verify fixed anizone + animeya lanes (AoT ep1 + JJK ep1). */
process.env.DATA_DIR = "/tmp/fix-test";
await (await import("node:fs/promises")).rm("/tmp/fix-test", { recursive: true, force: true });
const T0 = Date.now();
const log = (n, msg) => console.log(`[${String(Math.round((Date.now() - T0) / 100) / 10).padStart(5)}s] ${n}: ${msg}`);

const { anizoneServers } = await import("/home/z/my-project/anime-app/lib/server/anizone.ts");
const { animeyaServers } = await import("/home/z/my-project/anime-app/lib/server/animeya.ts");

for (const [name, titles, id] of [["AoT", ["Attack on Titan", "Shingeki no Kyojin"], 16498], ["JJK", ["Jujutsu Kaisen"], 40748]]) {
  const az = await anizoneServers(titles, 1);
  log(`anizone/${name}`, `${az.length} servers: ${az.map(s => `${s.label}|${s.audio}|${s.type}|m3u8=${s.url.includes(".m3u8")}`).join(", ") || "EMPTY"}`);
  if (az[0]) log(`anizone/${name}/url`, az[0].url.slice(0, 120));
  const ay = await animeyaServers(titles, 1, id);
  log(`animeya/${name}`, `${ay.length} servers: ${ay.map(s => `${s.label}|${s.audio}|${s.type}`).join(", ") || "EMPTY"}`);
  if (ay[0]) log(`animeya/${name}/url`, ay[0].url.slice(0, 120));
}
process.exit(0);
