/**
 * Crash forensics: a lightweight sampler that persists memory + lane
 * activity to disk every 3s. When the container dies (OOM / CPU kill),
 * the last samples tell exactly which lane was in-flight and how big the
 * heap was. Read via /api/streams?debug=1 → diag.memLog, or directly from
 * DATA_DIR/cache/mem-log.json.
 */

import fs from "node:fs";
import path from "node:path";

const DATA_DIR = process.env.DATA_DIR || "/tmp/anime-data";
const LOG_PATH = path.join(DATA_DIR, "cache", "mem-log.json");
const MAX_ENTRIES = 90; // ~4.5 min at 3s cadence

interface Sample {
  t: number;
  rss: number;
  heap: number;
  ext: number;
  cpu: number;
  lanes: string;
  addon: boolean;
}

const ring: Sample[] = [];
let lastCpu = process.cpuUsage();
let lastT = Date.now();
let lanesActive = "idle";
let addonAlive = false;

export function setLaneActivity(label: string): void {
  lanesActive = label;
}
export function setAddonAlive(v: boolean): void {
  addonAlive = v;
}

let started = false;
export function startForensics(): void {
  if (started) return;
  started = true;
  try {
    fs.mkdirSync(path.dirname(LOG_PATH), { recursive: true });
  } catch {}
  const timer = setInterval(() => {
    try {
      const m = process.memoryUsage();
      const cpu = process.cpuUsage(lastCpu);
      lastCpu = process.cpuUsage();
      const now = Date.now();
      const dt = Math.max(1, now - lastT);
      lastT = now;
      const sample: Sample = {
        t: now,
        rss: Math.round(m.rss / 1e6),
        heap: Math.round(m.heapUsed / 1e6),
        ext: Math.round(m.external / 1e6),
        cpu: Math.round(((cpu.user + cpu.system) / 1000 / dt) * 100),
        lanes: lanesActive.slice(0, 120),
        addon: addonAlive,
      };
      ring.push(sample);
      if (ring.length > MAX_ENTRIES) ring.shift();
      fs.writeFileSync(LOG_PATH, JSON.stringify(ring));
    } catch {
      /* never crash the sampler */
    }
  }, 3000);
  timer.unref?.();
}

export function memLog(): Sample[] {
  return ring;
}
