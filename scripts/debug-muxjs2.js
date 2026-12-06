// Quantify mux.js per-segment flush output vs expected duration
const fs = require("fs");
const path = require("path");
const { execSync } = require("child_process");
const muxjs = require("/home/z/my-project/anime-app/node_modules/mux.js");

const dir = "/tmp/gtest2";
const files = fs.readdirSync(dir).filter((f) => f.endsWith(".part")).sort().map((f) => path.join(dir, f));
console.log("segments:", files.length, "total bytes:", files.map((f) => fs.statSync(f).size).reduce((a, b) => a + b, 0));

const tm = new muxjs.mp4.Transmuxer();
const parts = [];
let initSent = false;
let events = 0;
tm.on("data", (seg) => {
  events++;
  if (seg.initSegment && !initSent) {
    const i = seg.initSegment;
    parts.push(Buffer.from(i.buffer, i.byteOffset, i.byteLength));
    initSent = true;
  }
  if (seg.data && seg.data.byteLength) {
    const d = seg.data;
    parts.push(Buffer.from(d.buffer, d.byteOffset, d.byteLength));
  }
});
for (const f of files) {
  const buf = fs.readFileSync(f);
  tm.push(new Uint8Array(buf));
  tm.flush();
}
const out = Buffer.concat(parts);
fs.writeFileSync("/tmp/muxjs-streamed.mp4", out);
console.log("events:", events, "init sent:", initSent, "output:", out.length);
const probe = execSync("ffprobe -hide_banner /tmp/muxjs-streamed.mp4 2>&1 | grep Duration || true").toString();
console.log("probe:", probe.trim());
