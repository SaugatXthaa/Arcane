/** Verify SharePoint direct link works through cfhttp (DoH resolution). */
process.env.DATA_DIR = "/tmp/sp-test";
await (await import("node:fs/promises")).rm("/tmp/sp-test", { recursive: true, force: true });
const { cfFetch } = await import("/home/z/my-project/anime-app/lib/server/cfhttp.ts");
const t0 = Date.now();
// cfFetch with redirect — check the final body/type; SharePoint download.aspx
// answers with the file itself once cookies/redirects clear
try {
  const r = await fetch("https://myanime.sharepoint.com/sites/anime/_layouts/15/download.aspx?share=EbnDWVME7FxLr6wp8Jul8MEBE6BmzXBhVw1AAXvc1Rkhr", { redirect: "manual" });
  console.log("plain fetch:", r.status, (r.headers.get("location") || "").slice(0, 100));
} catch (e) { console.log("plain fetch ERR:", e?.cause?.code || e?.message); }
try {
  const r2 = await cfFetch("https://myanime.sharepoint.com/sites/anime/_layouts/15/download.aspx?share=EbnDWVME7FxLr6wp8Jul8MEBE6BmzXBhVw1AAXvc1Rkhr", { headers: { "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36" }, timeoutMs: 25000 });
  console.log(`cfhttp (+${Math.round((Date.now() - t0) / 100) / 10}s):`, r2 ? `status=${r2.status} bytes=${r2.body.length} head=${r2.body.slice(0, 20)}` : "null");
} catch (e) { console.log("cfhttp ERR:", e?.message); }
process.exit(0);
