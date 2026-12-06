import json, base64, urllib.parse, sys

d = json.load(open("/tmp/streams10.json"))
sv = d.get("servers", [])

def b64u(s: str) -> str:
    return base64.urlsafe_b64encode(s.encode()).decode().rstrip("=")

def unwrap_proxy(u: str):
    q = urllib.parse.parse_qs(urllib.parse.urlparse(u).query)
    inner = q.get("u", [None])[0]
    if not inner:
        return None, None, None
    target = base64.urlsafe_b64decode(inner + "=" * (-len(inner) % 4)).decode()
    return target, q.get("t", ["hls"])[0], q.get("h", [None])[0]

picked = None
# prefer a proxied HLS lane (the exact shape the app downloads with)
for s in sv:
    u = s.get("url") or ""
    if s.get("type") == "hls" and "/api/proxy?" in u:
        picked = ("phoenix-hls", u, s.get("audio"))
        break
if not picked:
    for s in sv:
        u = s.get("url") or ""
        if s.get("type") == "hls":
            picked = (s.get("group"), u, s.get("audio"))
            break

kind, u, audio = picked
print("picked:", kind, audio, u[:80])
if "/api/proxy?" in u:
    target, t, h = unwrap_proxy(u)
else:
    target, t, h = (u[8:] if u.startswith("https://") else u), s.get("type"), None
    target = u if u.startswith("http") else "http://localhost:3910" + u

p = f"u={b64u(target)}&t={t}&quality=auto&name=arcane-test-dl"
if h:
    p += f"&h={h}"
dl = f"http://localhost:3910/api/download?{p}"
print("download url:", dl[:140])
open("/tmp/dl-url.txt", "w").write(dl)
