/**
 * AniPm lane (ani.pm / anipm.pk official developer API).
 *
 * Flow: /api/anime/search → best title match (≥0.72) →
 * /api/anime/playback-bootstrap/{route}?ep&lang&core=0 → settlarSelection →
 * /api/anime/settlar/preview-session?selection&provider&ep&channel →
 * embedUrl (?t=) → /api/embed/session?t= → source (HLS master).
 *
 * The whole chain runs in a python3 subprocess (urllib + cookiejar passes the
 * upstream's TLS fingerprint, matching the cfhttp anti-challenge strategy).
 */
import { spawn } from "node:child_process";
import { cacheGet2, cacheSet2, UA, type ResolvedServer } from "./util";

const PY = `
import sys, json, base64, urllib.request, urllib.parse, http.cookiejar, gzip, time

UA = sys.argv[1]
titles = json.loads(base64.b64decode(sys.argv[2]).decode())
year = json.loads(base64.b64decode(sys.argv[3]).decode())
ep = int(json.loads(base64.b64decode(sys.argv[4]).decode()))

cj = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
opener.addheaders = [("User-Agent", UA), ("Accept", "application/json")]

def get(url, timeout=22):
    with opener.open(url, timeout=timeout) as r:
        raw = r.read()
        if (r.headers.get('Content-Encoding') or '').lower() == 'gzip':
            raw = gzip.decompress(raw)
        return json.loads(raw.decode())

def norm(s):
    return ''.join(ch for ch in (s or '').lower() if ch.isalnum())

def score(item):
    best = 0.0
    for t in titles:
        nt = norm(t)
        for cand in (item.get('title'), item.get('native')):
            nc = norm(cand)
            if not nt or not nc:
                continue
            if nt == nc:
                best = max(best, 1.0)
            elif len(nt) >= 4 and len(nc) >= 4 and (nt.startswith(nc) or nc.startswith(nt)):
                best = max(best, 0.9)
            elif nt in nc or nc in nt:
                best = max(best, 0.75)
    if year and item.get('year') == year:
        best += 0.05
    return best

out = {"servers": [], "hasSub": False, "hasDub": False}
bases = ["https://ani.pm", "https://anipm.pk"]
for base in bases:
    try:
        items = None
        for t in titles:
            if not t:
                continue
            try:
                d = get(base + "/api/anime/search?q=" + urllib.parse.quote(t))
                its = d.get('items') or []
                if its:
                    items = its
                    break
            except Exception:
                continue
        if not items:
            continue
        best = None
        for it in items:
            s = score(it)
            if not best or s > best[0]:
                best = (s, it)
        if not best or best[0] < 0.72 or not best[1].get('routeId'):
            continue
        route = best[1]['routeId']
        boot = get(base + "/api/anime/playback-bootstrap/" + route + "?ep=" + str(ep) + "&lang=sub&core=0")
        if not boot or not boot.get('settlarSelection'):
            continue
        out['hasSub'] = (boot.get('availability') or {}).get('sub', True)
        out['hasDub'] = (boot.get('availability') or {}).get('dub', True)
        sel = boot['settlarSelection']
        channel = boot.get('effectiveLanguage') or 'sub'
        prev = get(base + "/api/anime/settlar/preview-session?selection=" + urllib.parse.quote(sel) + "&provider=anipm&ep=" + str(ep) + "&channel=" + channel + "&telemetry=0")
        emb = urllib.parse.urlparse(prev['embedUrl'])
        t = urllib.parse.parse_qs(emb.query).get('t', [''])[0]
        sess = get(emb.scheme + "://" + emb.netloc + "/api/embed/session?t=" + urllib.parse.quote(t))
        if not sess or not sess.get('source'):
            continue
        skip = boot.get('skip') or {}
        for lang in [channel] + ([other for other in ('sub', 'dub') if other != channel and (boot.get('availability') or {}).get(other)] if True else []):
            try:
                if lang != channel:
                    b2 = get(base + "/api/anime/playback-bootstrap/" + route + "?ep=" + str(ep) + "&lang=" + lang + "&core=0")
                    if not b2 or not b2.get('settlarSelection'):
                        continue
                    p2 = get(base + "/api/anime/settlar/preview-session?selection=" + urllib.parse.quote(b2['settlarSelection']) + "&provider=anipm&ep=" + str(ep) + "&channel=" + lang + "&telemetry=0")
                    e2 = urllib.parse.urlparse(p2['embedUrl'])
                    t2 = urllib.parse.parse_qs(e2.query).get('t', [''])[0]
                    s2 = get(e2.scheme + "://" + e2.netloc + "/api/embed/session?t=" + urllib.parse.quote(t2))
                    if not s2 or not s2.get('source'):
                        continue
                    sk2 = b2.get('skip') or {}
                    src, sk = s2['source'], sk2
                else:
                    src, sk = sess['source'], skip
                op = sk.get('op') or {}
                ed = sk.get('ed') or {}
                out['servers'].append({
                    "id": "anipm:" + lang,
                    "label": "AniPm " + ("Dub" if lang == "dub" else "Sub"),
                    "group": "AniPm",
                    "quality": "auto",
                    "url": src,
                    "type": "hls",
                    "intro": op if op.get('end', 0) and op.get('end', 0) > 0 else None,
                    "outro": ed if ed.get('end', 0) and ed.get('end', 0) > 0 else None,
                })
            except Exception:
                continue
        if out['servers']:
            out['_base'] = base
            break
    except Exception as e:
        out.setdefault('errors', []).append(str(e))
        continue

sys.stdout.write(base64.b64encode(json.dumps(out).encode()).decode())
`;

export interface AniPmResult {
  servers: ResolvedServer[];
  hasSub: boolean;
  hasDub: boolean;
}

function runPy(titles: string[], year: number | null, ep: number, timeoutMs: number): Promise<string | null> {
  return new Promise((resolve) => {
    let done = false;
    const finish = (v: string | null) => {
      if (!done) {
        done = true;
        resolve(v);
      }
    };
    try {
      const child = spawn(
        "python3",
        [
          "-c",
          PY,
          UA,
          Buffer.from(JSON.stringify(titles), "utf8").toString("base64"),
          Buffer.from(JSON.stringify(year), "utf8").toString("base64"),
          Buffer.from(JSON.stringify(ep), "utf8").toString("base64"),
        ],
        { timeout: timeoutMs }
      );
      let out = "";
      child.stdout.on("data", (d) => (out += d.toString()));
      child.on("error", () => finish(null));
      child.on("close", () => {
        out = out.trim();
        if (!out || out.startsWith("ERR:")) finish(null);
        else finish(out);
      });
    } catch {
      finish(null);
    }
  });
}

export async function anipmServers(titles: string[], episode: number, seasonYear: number | null): Promise<AniPmResult> {
  const cacheKey = `anipm:${titles.join("|").slice(0, 80)}:${episode}`;
  const cached = cacheGet2<AniPmResult>(cacheKey);
  if (cached) return cached;
  const empty: AniPmResult = { servers: [], hasSub: false, hasDub: false };
  try {
    const out64 = await runPy(titles, seasonYear, episode, 45000);
    if (!out64) return empty;
    const out = JSON.parse(Buffer.from(out64, "base64").toString("utf8")) as AniPmResult;
    if (out.servers?.length) cacheSet2(cacheKey, out, 300e3);
    return out;
  } catch {
    return empty;
  }
}
