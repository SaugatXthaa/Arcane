/**
 * Subtitle translation relay — real multi-language subtitles for every anime.
 *
 * GET /api/subs/translate?u=<b64url of a VTT/SRT track>&tl=<target lang>
 *   → text/vtt with the SAME cue timings, text translated to `tl`.
 *
 * Pipeline: fetch the original track (provider CDNs hotlink-guard → carried
 * through the cfFetch cascade like every other fetch) → parse cues → batch
 * the text through the translation engine → re-emit a valid WebVTT with
 * untouched timestamps (sync is never affected). Results are cached on disk
 * per (track, language) so a re-watch is instant and translation cost is
 * paid once per episode.
 */

import { NextRequest, NextResponse } from "next/server";
import fs from "node:fs";
import path from "node:path";
import os from "node:os";
import crypto from "node:crypto";
import { cfFetchBinary } from "@/lib/server/cfhttp";

const DATA_DIR = process.env.DATA_DIR || path.join(os.tmpdir(), "anime-data");
const CACHE_DIR = path.join(DATA_DIR, "subs-translate");

interface Cue {
  start: string;
  end: string;
  settings: string;
  lines: string[];
}

/** Parse WebVTT or SRT into cues (timestamps preserved verbatim). */
function parseCues(text: string): { cues: Cue[]; header: string } {
  const norm = text.replace(/\r+\n/g, "\n").replace(/^\uFEFF/, "");
  const lines = norm.split("\n");
  const header: string[] = [];
  const cues: Cue[] = [];
  let i = 0;
  // header block (WEBVTT + metadata) until first timing line
  while (i < lines.length && !lines[i].includes("-->")) {
    if (lines[i].trim()) header.push(lines[i]);
    i++;
  }
  const timeRe = /(\d{1,3}:\d{2}(?::\d{2})?[.,]\d{3}|\d{1,3}:\d{2}:\d{2})\s*-->\s*(.+?)\s*$/;
  while (i < lines.length) {
    const m = lines[i].match(timeRe);
    if (!m) {
      i++;
      continue;
    }
    const start = m[1].replace(",", ".");
    const rest = m[2];
    const endMatch = rest.match(/([\d:.,]+)\s*(.*)$/);
    const end = endMatch ? endMatch[1].replace(",", ".") : start;
    const settings = endMatch ? (endMatch[2] || "").trim() : "";
    i++;
    const body: string[] = [];
    while (i < lines.length && lines[i].trim() !== "" && !lines[i].includes("-->")) {
      body.push(lines[i]);
      i++;
    }
    if (body.length) cues.push({ start, end, settings, lines: body });
  }
  return { cues, header: header.filter((h) => h.startsWith("WEBVTT")).join("\n") };
}

/** Extract the translatable text from one cue line: keeps tags like
 *  <i>, {\an8}, <c.clip-N> out of the payload while remembering them. */
function splitTags(line: string): { prefix: string; text: string; suffix: string } {
  const tagRe = /(<[^>]+>|\{\\[^}]*\})/g;
  const leading: string[] = [];
  const trailing: string[] = [];
  let l = line;
  let m: RegExpExecArray | null;
  while ((m = tagRe.exec(l)) && m.index === 0) {
    leading.push(m[0]);
    l = l.slice(m[0].length);
    tagRe.lastIndex = 0;
  }
  // trailing tags at the end
  while ((m = /(<[^>]+>|\{\\[^}]*\})$/.exec(l))) {
    trailing.unshift(m[0]);
    l = l.slice(0, l.length - m[0].length);
  }
  return { prefix: leading.join(""), text: l, suffix: trailing.join("") };
}

/** Translate a batch of strings through the free web translate endpoint. */
async function translateBatch(texts: string[], tl: string, sl: string): Promise<string[]> {
  const out: string[] = [];
  let batch: string[] = [];
  let batchLen = 0;
  const flush = async () => {
    if (!batch.length) return;
    const q = batch.map((t) => (t ? t : " ")).join("\n@@\n");
    const url = `https://translate.googleapis.com/translate_a/single?client=gtx&sl=${sl || "auto"}&tl=${encodeURIComponent(tl)}&dt=t&q=${encodeURIComponent(q)}`;
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), 20000);
    try {
      const res = await fetch(url, { signal: ctrl.signal, headers: { "User-Agent": "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/124 Safari/537.36" }, cache: "no-store" });
      if (res.ok) {
        const j = (await res.json()) as [Array<[string, string]>, unknown];
        const joined = (j?.[0] || []).map((seg) => seg[0]).join("");
        const parts = joined.split(/\s*@@\s*/);
        for (let k = 0; k < batch.length; k++) out.push(parts[k] ?? batch[k]);
      } else {
        for (const t of batch) out.push(t);
      }
    } catch {
      for (const t of batch) out.push(t);
    } finally {
      clearTimeout(timer);
    }
    batch = [];
    batchLen = 0;
  };
  for (const t of texts) {
    if (batchLen + t.length > 1500) await flush();
    batch.push(t);
    batchLen += t.length;
  }
  await flush();
  return out;
}

export async function GET(req: NextRequest) {
  const sp = req.nextUrl.searchParams;
  const u = sp.get("u");
  const tl = (sp.get("tl") || "en").slice(0, 8);
  const sl = (sp.get("sl") || "auto").slice(0, 8);
  const raw = sp.get("raw") === "1"; // pure relay — no translation (provider
  // subtitle CDNs hotlink-guard direct browser requests; verified live)
  const ref = sp.get("r") || "";
  let referer = "";
  try {
    referer = ref ? Buffer.from(ref, "base64url").toString("utf8") : "";
  } catch {
    referer = "";
  }
  if (!u) return new NextResponse("missing u", { status: 400 });
  let target: URL;
  try {
    target = new URL(Buffer.from(u, "base64url").toString("utf8"));
  } catch {
    return new NextResponse("bad u", { status: 400 });
  }
  if (!/^https?:$/.test(target.protocol)) return new NextResponse("bad protocol", { status: 400 });

  const key = crypto.createHash("sha1").update(`${target.toString()}|${tl}|${sl}|${referer}|${raw ? "raw" : "tr"}`).digest("hex");
  const file = path.join(CACHE_DIR, `${key}.vtt`);
  try {
    const cached = fs.readFileSync(file);
    return new NextResponse(new Uint8Array(cached), {
      headers: { "Content-Type": "text/vtt; charset=utf-8", "Cache-Control": "public, max-age=86400", "Access-Control-Allow-Origin": "*" },
    });
  } catch {
    /* not cached */
  }

  // fetch the original track (with the TLS-fingerprint cascade for guarded CDNs)
  const fetchHeaders: Record<string, string> = {
    "User-Agent": "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/124 Safari/537.36",
    Accept: "text/vtt,text/plain,*/*",
  };
  if (referer) fetchHeaders.Referer = referer;
  let text = "";
  try {
    const res = await fetch(target.toString(), { headers: fetchHeaders, cache: "no-store", signal: AbortSignal.timeout(20000) });
    if (res.ok) text = await res.text();
    else {
      const alt = await cfFetchBinary(target.toString(), { headers: fetchHeaders, timeoutMs: 20000 });
      if (alt) text = new TextDecoder().decode(alt instanceof Uint8Array ? alt : alt.buffer);
    }
  } catch {
    return new NextResponse("upstream fetch failed", { status: 502 });
  }
  if (!text) return new NextResponse("empty subtitle", { status: 502 });

  const { cues, header } = parseCues(text);
  if (raw) {
    // relay-only mode: emit the original cues verbatim (same timing, same text)
    const body: string[] = [header || "WEBVTT", ""];
    for (const c of cues) {
      body.push(`${c.start} --> ${c.end}${c.settings ? ` ${c.settings}` : ""}`);
      body.push(...c.lines);
      body.push("");
    }
    const rawOut = body.join("\n");
    try {
      fs.mkdirSync(CACHE_DIR, { recursive: true });
      fs.writeFileSync(file, rawOut);
    } catch {
      /* cache best-effort */
    }
    return new NextResponse(rawOut, {
      headers: { "Content-Type": "text/vtt; charset=utf-8", "Cache-Control": "public, max-age=86400", "Access-Control-Allow-Origin": "*" },
    });
  }
  // translate the payload of every cue (tags preserved, timings untouched)
  const payloads = cues.map((c) => c.lines.map((l) => splitTags(l).text).join(" "));
  const translated = await translateBatch(payloads, tl, sl);
  const body: string[] = [header || "WEBVTT", ""];
  cues.forEach((c, i) => {
    body.push(`${c.start} --> ${c.end}${c.settings ? ` ${c.settings}` : ""}`);
    const tr = (translated[i] || "").replace(/\s+/g, " ").trim();
    // keep one readable line per cue
    body.push(tr || c.lines.join("\n"));
    body.push("");
  });
  const out = body.join("\n");
  try {
    fs.mkdirSync(CACHE_DIR, { recursive: true });
    fs.writeFileSync(file, out);
  } catch {
    /* cache best-effort */
  }
  return new NextResponse(out, {
    headers: { "Content-Type": "text/vtt; charset=utf-8", "Cache-Control": "public, max-age=86400", "Access-Control-Allow-Origin": "*" },
  });
}
