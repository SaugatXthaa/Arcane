/** Test the full resolveAll locally (PhoeniX will fail without the addon — expected). */
process.env.DATA_DIR = "/tmp/resolve-test";
await (await import("node:fs/promises")).rm("/tmp/resolve-test", { recursive: true, force: true });
const t0 = Date.now();
const { resolveAll } = await import("/home/z/my-project/anime-app/lib/server/resolve.ts");
const r = await resolveAll(16498, 1, "http://127.0.0.1:3000");
console.log(`took ${Date.now() - t0}ms, cached=${r.cached}`);
console.log("lanes:", JSON.stringify(r.lanes));
console.log("total:", r.servers.length);
const groups = {};
for (const s of r.servers) groups[s.group] = (groups[s.group] || 0) + 1;
console.log("groups:", JSON.stringify(groups));
console.log("audio:", JSON.stringify(r.servers.reduce((m, s) => { m[s.audio || "?"] = (m[s.audio || "?"] || 0) + 1; return m; }, {})));
console.log("first 6:", r.servers.slice(0, 6).map((s) => `${s.label} [${s.audio}]`).join(" | "));
process.exit(0);
