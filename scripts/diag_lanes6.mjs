/** Test SharePoint download link redirect + vidnest embed resolution. */
process.env.DATA_DIR = "/tmp/diag-lanes6";
await (await import("node:fs/promises")).rm("/tmp/diag-lanes6", { recursive: true, force: true });
const T0 = Date.now();
const log = (n, msg) => console.log(`[${String(Math.round((Date.now() - T0) / 100) / 10).padStart(5)}s] ${n}: ${msg}`);

// 1. SharePoint download link: where does it redirect?
const sp = "https://myanime.sharepoint.com/sites/anime/_layouts/15/download.aspx?share=EbnDWVME7FxLr6wp8Jul8MEBE6BmzXBhVw1";
try {
  const r = await fetch(sp, { redirect: "manual", headers: { "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36" } });
  log("sharepoint", `HTTP ${r.status} loc=${(r.headers.get("location") || "").slice(0, 160)}`);
  if (r.status === 302) {
    const r2 = await fetch(r.headers.get("location") as string, { redirect: "manual", headers: { "User-Agent": "Mozilla/5.0", Referer: "https://myanime.sharepoint.com/" } });
    log("sharepoint/2", `HTTP ${r2.status} loc=${(r2.headers.get("location") || "").slice(0, 160)} ct=${r2.headers.get("content-type")}`);
  }
} catch (e) { log("sharepoint", "ERR " + (e?.message || e)); }

// 2. vidnest embed route → does it expose an API?
try {
  const r = await fetch("https://vidnest.fun/anime/16498/1/sub", { headers: { "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36" } });
  const body = await r.text();
  log("vidnest/sub", `HTTP ${r.status} ${body.length}b`);
  const m3u8 = [...body.matchAll(/["'](https?:\/\/[^"']+\.m3u8[^"']*)["']/gi)].map(m => m[1]).slice(0, 3);
  log("vidnest/m3u8", JSON.stringify(m3u8));
  const api = [...body.matchAll(/["'](\/api\/[^"']+)["']/gi)].map(m => m[1]).slice(0, 10);
  log("vidnest/api", JSON.stringify([...new Set(api)]));
} catch (e) { log("vidnest", "ERR " + (e?.message || e)); }
process.exit(0);
