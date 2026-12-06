// Direct gotaku chain test (mirrors lib/server/gotaku.ts)
const SITE = "https://gotaku.to";
const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
const { webcrypto } = require("node:crypto");
const { inflateSync } = require("node:zlib");

const API_IKM = Buffer.from("f50c25cdc4fb974c90aace7684388e5a64521117877bab8a342dff0f36902907", "hex");

function hkdf(ikm, salt, info, len = 32) {
  return Buffer.from(require("node:crypto").hkdfSync("sha256", ikm, salt, Buffer.from(info, "utf8"), len));
}
function gcmDec(key, iv, data) {
  const { createDecipheriv } = require("node:crypto");
  const d = createDecipheriv("aes-256-gcm", key, iv);
  d.setAuthTag(data.subarray(data.length - 16));
  return Buffer.concat([d.update(data.subarray(0, data.length - 16)), d.final()]);
}

async function probeK(n) {
  try {
    const r = await fetch(`${SITE}/api/v1/auth/me?k=${n}`, { headers: { "User-Agent": UA, Accept: "application/json", Referer: `${SITE}/` }, signal: AbortSignal.timeout(6000) });
    return r.status === 200;
  } catch { return false; }
}

async function apiFetch(path) {
  const url = `${SITE}${path}${path.includes("?") ? "&" : "?"}k=11`;
  const res = await fetch(url, { headers: { "User-Agent": UA, Accept: "application/json" }, signal: AbortSignal.timeout(12000) });
  if (!res.ok) throw new Error(`api ${res.status} for ${path}`);
  const buf = Buffer.from(await res.arrayBuffer());
  if (buf[0] === 0x7b) return JSON.parse(buf.toString("utf8"));
  if (buf[0] === 0x78) return JSON.parse(inflateSync(buf).toString("utf8"));
  if (buf.length < 15) throw new Error("short sealed body");
  const key = hkdf(API_IKM, Buffer.alloc(0), "api-seal|v1");
  return JSON.parse(inflateSync(gcmDec(key, buf.subarray(1, 13), buf.subarray(13))).toString("utf8")).toString ? JSON.parse(inflateSync(gcmDec(key, buf.subarray(1, 13), buf.subarray(13))).toString("utf8")) : JSON.parse(gcmDec(key, buf.subarray(1, 13), buf.subarray(13)).toString("utf8"));
}

(async () => {
  const t0 = Date.now();
  // find the k fast: probe a few likely values around the current build
  let k = 0;
  for (const n of [11, 12, 10, 13, 9, 14, 8, 15]) {
    if (await probeK(n)) { k = n; break; }
  }
  console.log("k =", k, "in", Date.now() - t0, "ms");
  const q = encodeURIComponent("Attack on Titan");
  const search = await fetch(`${SITE}/api/v1/titles?q=${q}&limit=5&k=${k}`, { headers: { "User-Agent": UA, Accept: "application/json" }, signal: AbortSignal.timeout(12000) });
  console.log("search status:", search.status);
  const sbuf = Buffer.from(await search.arrayBuffer());
  let data;
  if (sbuf[0] === 0x7b) data = JSON.parse(sbuf.toString("utf8"));
  else if (sbuf[0] === 0x78) data = JSON.parse(inflateSync(sbuf).toString("utf8"));
  else {
    const key = hkdf(API_IKM, Buffer.alloc(0), "api-seal|v1");
    const plain = gcmDec(key, sbuf.subarray(1, 13), sbuf.subarray(13));
    data = JSON.parse((plain[0] === 0x78 ? inflateSync(plain) : plain).toString("utf8"));
  }
  const titles = data?.data || [];
  console.log("titles:", titles.slice(0, 5).map((t) => `${t.name} (#${t.id})`));
  if (!titles.length) return;
  const title = titles[0];
  const eps = await apiFetch(`/api/v1/titles/${title.id}/episodes`);
  const epList = eps?.data || [];
  console.log("episodes:", epList.length, "first:", epList[0]?.number, "ep1 id:", epList.find((e) => parseInt(e.number) === 1)?.id);
  const ep1 = epList.find((e) => parseInt(e.number) === 1);
  if (!ep1) return;
  const detail = await apiFetch(`/api/v1/episodes/${ep1.id}`);
  console.log("flags:", JSON.stringify({ hard_sub: detail?.data?.hard_sub, soft_sub: detail?.data?.soft_sub, dub: detail?.data?.dub, skip: detail?.data?.skip }));
  const embed = await apiFetch(`/api/v1/episodes/${ep1.id}/embed?type=hard_sub`);
  console.log("embed url:", (embed?.data?.url || "").slice(0, 90));
  console.log("chain total:", Date.now() - t0, "ms");
})().catch((e) => console.error("FAIL:", e.message));
