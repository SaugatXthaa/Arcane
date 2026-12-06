// Debug mux.js per-segment push+flush behavior on real gotaku segments
const fs = require("fs");
const path = require("path");
const muxjs = require("/home/z/my-project/anime-app/node_modules/mux.js");

const dir = "/tmp/gtest2";
const files = fs.readdirSync(dir).filter((f) => f.endsWith(".part")).sort().slice(0, 6).map((f) => path.join(dir, f));
console.log("segments:", files.length, files.map((f) => fs.statSync(f).size));

const tm = new muxjs.mp4.Transmuxer();
let events = 0;
let initSize = 0;
let fragSize = 0;
tm.on("data", (seg) => {
  events++;
  console.log(`event#${events} keys:`, Object.keys(seg));
  for (const k of Object.keys(seg)) {
    const v = seg[k];
    const kind = Array.isArray(v) ? `array(${v.length})` : v && v.buffer ? `typed(${v.byteLength})` : typeof v;
    console.log(`  ${k}: ${kind}`);
  }
});
for (const f of files) {
  const buf = fs.readFileSync(f);
  try {
    tm.push(new Uint8Array(buf));
    tm.flush();
    console.log(`pushed ${path.basename(f)} (${buf.length})`);
  } catch (e) {
    console.log(`push ${path.basename(f)} threw:`, e.message);
  }
}
console.log("total events:", events, "frag bytes:", fragSize);
