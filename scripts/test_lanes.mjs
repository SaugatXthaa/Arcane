/** Test every provider lane locally (sandbox) for one anime. */
const titles = ["Attack on Titan", "Shingeki no Kyojin"];

async function main() {
  // Use tsx to run the TS lanes directly
  const { anipmServers } = await import("/home/z/my-project/anime-app/lib/server/anipm.ts");
  const t0 = Date.now();
  const r = await anipmServers(titles, 1, 2013);
  console.log("anipm:", JSON.stringify(r.servers?.map((s) => s.label)), `${Date.now() - t0}ms`);
  process.exit(0);
}
main().catch((e) => { console.error("ERR", e); process.exit(1); });
