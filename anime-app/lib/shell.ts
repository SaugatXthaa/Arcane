/**
 * Packaged-shell helpers + network resilience.
 *
 * The Android/iOS shells run the web app from a local packaged origin
 * (capacitor://localhost / ionic://localhost / anime://…). Same-origin
 * relative /api/... paths DON'T EXIST there — every server-side relay call
 * must be aimed at the deployed site origin instead.
 *
 * hardFetch(): the device-side anti-DNS-failure wrapper. When a normal
 * fetch dies (DNS error, blocked domain, captive portal), the request is
 * retried through the native SecureHttp Capacitor plugin, which resolves
 * the hostname over DNS-over-HTTPS (Cloudflare 1.1.1.1, then Google 8.8.8.8)
 * and connects natively with SNI intact. On the web (no plugin) it falls
 * back to a plain retry.
 */

/** Origin of the deployed site that carries the API routes (packaged shells). */
export const SITE_ORIGIN = "https://anime-app-l6v5.zai-ai.site";

export function packagedShell(): boolean {
  if (typeof window === "undefined") return false;
  const origin = window.location.origin;
  return (
    origin.startsWith("capacitor://") ||
    origin.startsWith("ionic:") ||
    origin.startsWith("anime://") ||
    /^https?:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(origin)
  );
}

/**
 * Base for same-origin API relays: "" on the web (use relative paths),
 * the deployed site origin inside the packaged shells.
 */
/** Base for the streams resolver (same as apiBase; kept for readability). */
export function streamsBase(): string {
  if (typeof window === "undefined") return "";
  return packagedShell() ? SITE_ORIGIN : "";
}

export function apiBase(): string {
  if (typeof window === "undefined") return "";
  return packagedShell() ? SITE_ORIGIN : "";
}

interface SecureHttpPlugin {
  request: (opts: {
    url: string;
    method?: string;
    headers?: Record<string, string>;
    body?: string;
    timeoutMs?: number;
    doh?: boolean;
  }) => Promise<{ status: number; body: string; headers?: Record<string, string> }>;
  resolve?: (opts: { host: string }) => Promise<{ ips: string[]; source: string }>;
}

type SecureHttpResponse = { status: number; body: string; headers?: Record<string, string> };

function securePlugin(): SecureHttpPlugin | null {
  try {
    const cap = (window as unknown as { Capacitor?: { Plugins?: Record<string, unknown> } }).Capacitor;
    const p = cap?.Plugins?.SecureHttp;
    return p ? (p as SecureHttpPlugin) : null;
  } catch {
    return null;
  }
}

let nativeFetchBroken = false;

/** Native DoH HTTP request via the SecureHttp plugin (Android shell). */
async function nativeRequest(url: string, init?: RequestInit, doh = true): Promise<Response> {
  const plugin = securePlugin();
  if (!plugin || nativeFetchBroken) throw new Error("no-native-http");
  const method = (init?.method || "GET").toUpperCase();
  const headers: Record<string, string> = {};
  if (init?.headers) {
    if (init.headers instanceof Headers) {
      init.headers.forEach((v, k) => (headers[k] = v));
    } else if (Array.isArray(init.headers)) {
      for (const [k, v] of init.headers) headers[k] = v;
    } else {
      Object.assign(headers, init.headers as Record<string, string>);
    }
  }
  let body: string | undefined;
  if (init?.body) {
    body = typeof init.body === "string" ? init.body : String(init.body);
  }
  try {
    const r: SecureHttpResponse = await plugin.request({ url, method, headers, body, timeoutMs: 20000, doh });
    return new Response(r.body, {
      status: r.status,
      headers: r.headers || {},
    });
  } catch (e) {
    // the plugin failed once — don't hammer it on every later request
    nativeFetchBroken = true;
    throw e;
  }
}

/**
 * fetch() with a native DoH fallback: normal first, native on network
 * failure, then one plain retry. Never throws unless every stage fails.
 */
export async function hardFetch(url: string, init?: RequestInit, timeoutMs = 25000): Promise<Response> {
  // fast path — the normal WebView stack
  try {
    return await fetch(url, { ...init, signal: init?.signal || AbortSignal.timeout(timeoutMs) });
  } catch (firstErr) {
    const native = securePlugin();
    if (native) {
      try {
        return await nativeRequest(url, init, true);
      } catch {
        /* fall through to retry */
      }
    }
    // one plain retry (transient DNS/wifi races)
    await new Promise((r) => setTimeout(r, 350));
    return await fetch(url, { ...init, signal: init?.signal || AbortSignal.timeout(timeoutMs) });
  }
}
