/** Debug each failing lane's first network step. */
process.env.DATA_DIR = "/tmp/lanes-dbg";
const { cfFetch } = await import("/home/z/my-project/anime-app/lib/server/cfhttp.ts");
const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

async function probe(name, url, opts = {}) {
  const t0 = Date.now();
  try {
    const res = await cfFetch(url, { headers: { "User-Agent": UA, Accept: "text/html,*/*" }, timeoutMs: 20000, ...opts });
    console.log(`${name}: status=${res?.status} len=${res?.body?.length} ${Date.now() - t0}ms  ${res?.body?.slice(0, 90).replace(/\s+/g, " ")}`);
  } catch (e) {
    console.log(`${name}: ERR ${e.message}`);
  }
}

// animegg search
await probe("animegg-search", "https://www.animegg.org/search?q=Attack%20on%20Titan");
// anizone search
await probe("anizone-search", "https://anizone.to/?s=attack%20on%20titan");
// mmani ajax search
await probe("mmani-home", "https://mmani.com/", { headers: { "User-Agent": UA, Accept: "text/html" } });
// animepahe search api
await probe("pahe-api", "https://animepahe.pw/api?m=search&q=attack+on+titan", { headers: { "User-Agent": UA, Accept: "application/json", Referer: "https://animepahe.pw/" } });
// mkissa bootstrap
await probe("mkissa-boot", "https://api.mkissa.net/client-crypto/v1/bootstrap?buildId=192&k=k7", { headers: { "User-Agent": "Mozilla/5.0", Referer: "https://mkissa.to/", Origin: "https://mkissa.to" } });
// animeya browser search
await probe("animeya-search", "https://animeya.cc/browser?search=attack%20on%20titan");
process.exit(0);
