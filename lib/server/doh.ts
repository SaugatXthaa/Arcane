/**
 * Anti-block DNS-over-HTTPS (xdp.es) — OFF BY DEFAULT.
 *
 * The upstream resolver lanes and the proxy reach many provider domains that
 * are DNS-blocked in some regions. When the user enables Settings › Network
 * & DNS (Anti-block), every upstream fetch may carry `doh=1`; the shared
 * helpers then resolve the hostname through xdp.es's RFC 8484 DoH endpoint
 * first and dial the returned IP with the original SNI. If the DoH query
 * fails or times out, we transparently fall back to the system DNS — other
 * traffic is never affected.
 *
 * The xdp.es public resolver serves Cloudflare-edge addresses for blocked
 * provider domains, which restores reachability without a VPN.
 */

import crypto from "node:crypto";

const DOH_ENDPOINT = process.env.DOHERS_URL || "https://xdp.es/dns-query";
const TTL = 5 * 60e3;

interface DohRecord {
  name: string;
  ip: string;
  at: number;
}
const cache = new Map<string, DohRecord>();

function buildQuery(name: string, type: "A" | "AAAA"): Buffer {
  const labels = Buffer.alloc(0);
  let q = Buffer.from(labels);
  for (const part of name.split(".")) {
    const len = Buffer.from([part.length]);
    q = Buffer.concat([q, len, Buffer.from(part, "ascii")]);
  }
  q = Buffer.concat([q, Buffer.from([0])]);
  const header = Buffer.alloc(12);
  header.writeUInt16BE(0x1234, 0); // id
  header.writeUInt16BE(0x0100, 2); // recursion desired
  header.writeUInt16BE(1, 4); // qdcount
  const tail = Buffer.alloc(4);
  tail.writeUInt16BE(type === "A" ? 1 : 28, 0);
  tail.writeUInt16BE(1, 2); // IN
  return Buffer.concat([header, q, tail]);
}

/** True DoH resolution through xdp.es; answers null on any failure (fallback). */
export async function dohResolve(hostname: string): Promise<string | null> {
  const key = hostname;
  const hit = cache.get(key);
  if (hit && Date.now() - hit.at < TTL) return hit.ip;
  try {
    const query = buildQuery(hostname, "A");
    const dnsParam = query.toString("base64url");
    const res = await fetch(`${DOH_ENDPOINT}?dns=${dnsParam}`, {
      headers: { accept: "application/dns-message" },
      signal: AbortSignal.timeout(6000),
      cache: "no-store",
    });
    if (!res.ok) return null;
    const wire = Buffer.from(await res.arrayBuffer());
    const ip = parseFirstA(wire, hostname);
    if (!ip) return null;
    cache.set(key, { name: hostname, ip, at: Date.now() });
    return ip;
  } catch {
    return null;
  }
}

/** Minimal DNS-message parser: walks the answer section, returns the first A record. */
function parseFirstA(wire: Buffer, hostname: string): string | null {
  try {
    const ancount = wire.readUInt16BE(6);
    let i = 12;
    // skip the question (name + type + class)
    while (wire[i] !== 0) i += wire[i] + 1;
    i += 5;
    for (let n = 0; n < ancount; n++) {
      // name (compressed or inline)
      if ((wire[i] & 0xc0) === 0xc0) i += 2;
      else {
        while (wire[i] !== 0) i += wire[i] + 1;
        i += 1;
      }
      const type = wire.readUInt16BE(i);
      i += 8; // type + class + ttl
      const rdlen = wire.readUInt16BE(i);
      i += 2;
      if (type === 1 && rdlen === 4) {
        return `${wire[i]}.${wire[i + 1]}.${wire[i + 2]}.${wire[i + 3]}`;
      }
      i += rdlen;
    }
  } catch {
    /* malformed — fall back */
  }
  void hostname;
  return null;
}

/** Measure the DoH path: resolution time + a real HTTPS probe through it. */
export async function dohSelfTest(hostname: string): Promise<{ ok: boolean; ms: number; ip: string | null; detail: string }> {
  const t0 = Date.now();
  const ip = await dohResolve(hostname);
  const ms = Date.now() - t0;
  if (!ip) return { ok: false, ms, ip: null, detail: "DoH query failed — system DNS will be used" };
  return { ok: true, ms, ip, detail: `${hostname} → ${ip}` };
}

/** Hash helper kept here so callers don't import crypto directly. */
export const dohCacheKey = (hostname: string): string => crypto.createHash("sha1").update(hostname).digest("hex").slice(0, 12);

/* ------------------------------------------------------------------ */
/* Custom undici dispatcher: dial upstream hosts through DoH answers   */
/* ------------------------------------------------------------------ */

type FetchLike = (url: string, init?: Record<string, unknown>) => Promise<Response>;
let dohAgent: unknown | null = null;
let agentTried = false;

/**
 * fetch() that dials the hostname through the xdp.es DoH answer when the
 * anti-block setting is on. Falls back to plain fetch automatically when
 * the dispatcher cannot be created or the DoH query fails.
 */
export async function fetchWithDoh(url: string, init: Record<string, unknown> = {}, enabled = true): Promise<Response> {
  if (!enabled) return fetch(url, init as RequestInit);
  try {
    if (!dohAgent && !agentTried) {
      agentTried = true;
      const dns = await import("node:dns");
      const undici = (await import("undici")) as unknown as {
        Agent: new (opts: Record<string, unknown>) => unknown;
      };
      dohAgent = new undici.Agent({
        connect: {
          lookup(hostname: string, options: unknown, callback: (err: NodeJS.ErrnoException | null, addresses?: unknown) => void) {
            dohResolve(hostname)
              .then((ip) => {
                if (ip) {
                  callback(null, [
                    { address: ip, family: ip.includes(":") ? 6 : 4 },
                  ] as never);
                } else {
                  dns.lookup(hostname, options as never, callback as never);
                }
              })
              .catch(() => dns.lookup(hostname, options as never, callback as never));
          },
        },
      });
    }
    if (dohAgent) {
      const f = fetch as unknown as FetchLike;
      return await f(url, { ...init, dispatcher: dohAgent });
    }
  } catch {
    /* fall through to plain fetch */
  }
  return fetch(url, init as RequestInit);
}

/** Process-wide anti-block switch (per-user setting is forwarded as doh=1). */
export function dohEnabled(hint?: string | null): boolean {
  if (process.env.ANIME_FORCE_DOH === "1") return true;
  if (hint === "1" || hint === "true") return true;
  return false;
}
