process.env.DATA_DIR = "/tmp/anime-data-test";
const titles = ["Attack on Titan", "Shingeki no Kyojin"];
const { cfJson, cfFetch } = await import("/home/z/my-project/anime-app/lib/server/cfhttp.ts");
const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

// fsearch
const search = await cfJson("https://kaa.lt/api/fsearch", {
  method: "POST",
  headers: { "User-Agent": UA, Referer: "https://kaa.lt/", Origin: "https://kaa.lt", Accept: "application/json", "Content-Type": "application/json" },
  body: JSON.stringify({ page: 1, query: "Attack on Titan" }),
  timeoutMs: 15000,
});
console.log("fsearch:", search ? JSON.stringify(search).slice(0, 300) : "NULL");

// episodes with ep cursor
const slug = Array.isArray(search) ? search[0]?.slug : search?.result?.[0]?.slug;
console.log("slug:", slug);
if (slug) {
  const eps = await cfJson(`https://kaa.lt/api/show/${slug}/episodes?ep=1&lang=ja-JP`, {
    headers: { "User-Agent": UA, Referer: "https://kaa.lt/", Accept: "application/json" },
    timeoutMs: 15000,
  });
  console.log("episodes:", eps ? JSON.stringify(eps).slice(0, 400) : "NULL");
  const full = (eps?.result || [])[0];
  if (full?.episode_string && full?.slug) {
    const info = await cfJson(`https://kaa.lt/api/show/${slug}/episode/ep-${full.episode_string}-${full.slug}`, {
      headers: { "User-Agent": UA, Referer: "https://kaa.lt/", Accept: "application/json" },
      timeoutMs: 15000,
    });
    console.log("episode info:", info ? JSON.stringify(info).slice(0, 500) : "NULL");
  }
}
process.exit(0);
