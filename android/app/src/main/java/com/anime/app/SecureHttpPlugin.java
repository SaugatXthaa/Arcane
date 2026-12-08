package com.anime.app;

import android.util.Log;
import android.annotation.SuppressLint;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.net.ssl.HttpsURLConnection;

/**
 * SecureHttp — the device-side anti-DNS-failure bridge.
 *
 * When the WebView's fetch() fails (DNS error, ISP block, captive portal),
 * the JS layer retries the request through this plugin. A tiny LOCAL SOCKS5
 * bridge runs inside the app process: it receives the hostname (never an
 * IP) from the Java socket layer, resolves it over DNS-over-HTTPS
 * (Cloudflare 1.1.1.1 → Google 8.8.8.8 — pure-IP endpoints, so DoH itself
 * never needs DNS) and connects straight to the resolved address. The TLS
 * session stays end-to-end with the real hostname (SNI + certificate check
 * intact) because the HTTP layer still believes it is talking to the
 * hostname — only the TCP peer is DoH-pinned.
 */
@CapacitorPlugin(name = "SecureHttp")
public class SecureHttpPlugin extends Plugin {

    private static final String TAG = "SecureHttp";
    private static final Map<String, String> RESOLVED = new ConcurrentHashMap<>();

    @PluginMethod
    public void resolve(PluginCall call) {
        String host = call.getString("host");
        if (host == null || host.isEmpty()) {
            call.reject("host required");
            return;
        }
        new Thread(() -> {
            try {
                List<String> ips = resolveOverDoh(host);
                JSObject ret = new JSObject();
                ret.put("ips", ips);
                ret.put("source", "doh");
                call.resolve(ret);
            } catch (Exception e) {
                call.reject("doh resolve failed: " + e.getMessage());
            }
        }, "securehttp-resolve").start();
    }

    @PluginMethod
    public void request(PluginCall call) {
        String url = call.getString("url");
        String method = call.getString("method", "GET");
        Boolean doh = call.getBoolean("doh", true);
        Integer timeoutMs = call.getInt("timeoutMs", 20000);
        JSObject headersArg = call.getData().has("headers") ? call.getData().getJSObject("headers") : null;
        String body = call.getString("body");

        if (url == null || url.isEmpty()) {
            call.reject("url required");
            return;
        }
        new Thread(() -> {
            try {
                URI uri = new URI(url);
                String scheme = uri.getScheme();
                if (!"https".equals(scheme) && !"http".equals(scheme)) {
                    call.reject("only http(s) supported");
                    return;
                }

                Proxy proxy = Proxy.NO_PROXY;
                if (Boolean.TRUE.equals(doh) && "https".equals(scheme)) {
                    try {
                        int port = DohSocksBridge.port();
                        proxy = new Proxy(Proxy.Type.SOCKS, new InetSocketAddress("127.0.0.1", port));
                    } catch (Exception e) {
                        Log.w(TAG, "socks bridge unavailable: " + e.getMessage());
                    }
                }

                URL target = new URL(url);
                HttpURLConnection conn = (HttpURLConnection) target.openConnection(proxy);
                conn.setRequestMethod(method.toUpperCase());
                int timeout = timeoutMs == null ? 20000 : timeoutMs;
                conn.setConnectTimeout(timeout);
                conn.setReadTimeout(timeout);
                conn.setInstanceFollowRedirects(true);

                if (headersArg != null) {
                    java.util.Iterator<String> keys = headersArg.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        conn.setRequestProperty(k, headersArg.optString(k, ""));
                    }
                }
                if (body != null && !body.isEmpty() && !"GET".equalsIgnoreCase(method)) {
                    conn.setDoOutput(true);
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    conn.setRequestProperty("Content-Length", String.valueOf(bytes.length));
                    conn.getOutputStream().write(bytes);
                }

                int status = conn.getResponseCode();
                InputStream in = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (in != null) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    in.close();
                }

                JSObject ret = new JSObject();
                ret.put("status", status);
                ret.put("body", out.toString("UTF-8"));
                call.resolve(ret);
            } catch (Exception e) {
                Log.w(TAG, "request failed: " + e.getMessage());
                call.reject("native request failed: " + e.getMessage());
            }
        }, "securehttp-request").start();
    }

    /**
     * webviewFetch — the aniview-style Cloudflare harvester.
     *
     * Loads a URL in an OFFSCREEN real WebView (the platform browser engine,
     * its network stack and the shared cookie jar — the only client that a
     * managed challenge accepts). Automatic checks pass by themselves while
     * the page sits hidden; interactive Turnstile puzzles need the user, so
     * the caller may surface a visible verification the same way (the
     * harvested cf_clearance then lives in the shared CookieManager).
     *
     * Returns { html, cookies, userAgent, title, finalUrl }.
     */
    @PluginMethod
    public void webviewFetch(PluginCall call) {
        String url = call.getString("url");
        Integer timeoutMs = call.getInt("timeoutMs", 25000);
        if (url == null || url.isEmpty()) {
            call.reject("url required");
            return;
        }
        final int timeout = timeoutMs == null ? 25000 : timeoutMs;
        if (getActivity() == null) {
            call.reject("no activity");
            return;
        }
        getActivity().runOnUiThread(() -> {
            @SuppressLint({"SetJavaScriptEnabled", "PrivateApi"})
            WebView view = new WebView(getActivity());
            WebSettings s = view.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setLoadsImagesAutomatically(false); // speed — HTML is all we need
            s.setBlockNetworkImage(true);
            s.setMediaPlaybackRequiresUserGesture(false);
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            cm.setAcceptThirdPartyCookies(view, true);

            final JSObject[] result = {null};
            final long deadline = System.currentTimeMillis() + timeout;
            final boolean[] challengeSeen = {false};

            view.setWebViewClient(new WebViewClient() {
                @Override
                public void onPageFinished(WebView w, String fin) {
                    String title = w.getTitle() == null ? "" : w.getTitle();
                    boolean challenge = title.contains("Just a moment")
                            || title.contains("Attention Required")
                            || title.contains("Please wait");
                    if (challenge) {
                        challengeSeen[0] = true;
                        // managed challenges reload by themselves — keep waiting
                        if (System.currentTimeMillis() < deadline) return;
                    }
                    if (result[0] != null) return;
                    w.evaluateJavascript(
                            "(document.contentType=='text/html'?"
                            + "document.documentElement.outerHTML:"
                            + "(document.querySelector('pre')||document.body).textContent)",
                            html -> {
                                if (result[0] != null) return;
                                JSObject ret = new JSObject();
                                ret.put("html", html == null ? "" : html);
                                ret.put("cookies", cm.getCookie(fin) == null ? "" : cm.getCookie(fin));
                                ret.put("userAgent", s.getUserAgentString());
                                ret.put("title", title);
                                ret.put("finalUrl", fin);
                                ret.put("challenge", challengeSeen[0]);
                                result[0] = ret;
                                call.resolve(ret);
                            });
                }

                @Override
                public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest req) {
                    // let the challenge's own redirects run inside the harvester
                    return false;
                }
            });
            view.loadUrl(url, new java.util.HashMap<String, String>() {{
                put("Accept-Language", "en-US,en;q=0.9");
            }});
            // watchdog — never leave the JS caller hanging
            new Thread(() -> {
                try { Thread.sleep(timeout + 3000); } catch (InterruptedException ignored) { }
                if (result[0] == null) {
                    JSObject ret = new JSObject();
                    ret.put("html", "");
                    ret.put("cookies", cm.getCookie(url) == null ? "" : cm.getCookie(url));
                    ret.put("userAgent", s.getUserAgentString());
                    ret.put("title", view.getTitle() == null ? "" : view.getTitle());
                    ret.put("finalUrl", url);
                    ret.put("challenge", challengeSeen[0]);
                    result[0] = ret;
                    call.resolve(ret);
                }
                getActivity().runOnUiThread(() -> {
                    view.stopLoading();
                    view.loadUrl("about:blank");
                    view.destroy();
                });
            }, "securehttp-webview-watchdog").start();
        });
    }

    /** Resolve host A records over DoH (Cloudflare first, Google fallback). */
    static List<String> resolveOverDoh(String host) {
        String cached = RESOLVED.get(host);
        if (cached != null) return Arrays.asList(cached.split(","));
        List<List<String>> resolvers = Arrays.asList(
                Arrays.asList("https://1.1.1.1/dns-query?name=", "application/dns-json"),
                Arrays.asList("https://8.8.8.8/resolve?name=", "application/dns-json"));
        for (List<String> r : resolvers) {
            try {
                URL u = new URL(r.get(0) + host + "&type=A");
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.setRequestProperty("Accept", r.get(1));
                c.setConnectTimeout(6000);
                c.setReadTimeout(6000);
                c.setInstanceFollowRedirects(true);
                InputStream in = c.getInputStream();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                in.close();
                JSONObject json = new JSONObject(out.toString("UTF-8"));
                JSONArray answers = json.optJSONArray("Answer");
                List<String> ips = new ArrayList<>();
                if (answers != null) {
                    for (int i = 0; i < answers.length(); i++) {
                        JSONObject a = answers.optJSONObject(i);
                        if (a != null && a.optInt("type", 0) == 1) {
                            String data = a.optString("data", "");
                            if (!data.isEmpty()) ips.add(data);
                        }
                    }
                }
                if (!ips.isEmpty()) {
                    RESOLVED.put(host, String.join(",", ips));
                    return ips;
                }
            } catch (Exception e) {
                Log.w(TAG, "doh resolver failed: " + e.getMessage());
            }
        }
        // last resort: the system resolver
        try {
            InetAddress[] all = InetAddress.getAllByName(host);
            List<String> ips = new ArrayList<>();
            for (InetAddress a : all) ips.add(a.getHostAddress());
            return ips;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }
}

/**
 * Minimal SOCKS5 bridge on loopback that resolves every target through DoH.
 * The JVM socket layer sends the TARGET HOSTNAME through the proxy (remote
 * resolution) — exactly what we need: the hostname never touches system DNS.
 */
class DohSocksBridge {
    private static volatile int port = -1;
    private static volatile boolean started = false;

    static synchronized int port() throws Exception {
        if (started && port > 0) return port;
        ServerSocket server = new ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"));
        port = server.getLocalPort();
        started = true;
        Thread acceptor = new Thread(() -> {
            while (started) {
                try {
                    Socket client = server.accept();
                    new Thread(() -> handle(client)).start();
                } catch (Exception e) {
                    if (started) Log.w("DohSocksBridge", "accept: " + e.getMessage());
                }
            }
        }, "doh-socks-acceptor");
        acceptor.setDaemon(true);
        acceptor.start();
        return port;
    }

    private static void handle(Socket client) {
        try {
            client.setTcpNoDelay(true);
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();
            // greeting: VER NMETHODS METHODS — answer no-auth
            int[] head = new int[2];
            head[0] = in.read();
            head[1] = in.read();
            for (int i = 0; i < head[1]; i++) in.read();
            out.write(new byte[]{0x05, 0x00});
            out.flush();
            // request: VER CMD RSV ATYP ...
            int ver = in.read();
            int cmd = in.read();
            in.read(); // RSV
            int atyp = in.read();
            String host;
            int portT;
            if (atyp == 0x03) {
                int len = in.read();
                byte[] hb = new byte[len];
                readFully(in, hb);
                host = new String(hb, StandardCharsets.US_ASCII);
            } else if (atyp == 0x01) {
                byte[] hb = new byte[4];
                readFully(in, hb);
                host = String.format("%d.%d.%d.%d", hb[0] & 0xff, hb[1] & 0xff, hb[2] & 0xff, hb[3] & 0xff);
            } else {
                client.close();
                return;
            }
            int pHi = in.read();
            int pLo = in.read();
            portT = (pHi << 8) | pLo;

            if (cmd != 0x01) { // CONNECT only
                client.close();
                return;
            }

            List<String> ips = SecureHttpPlugin.resolveOverDoh(host);
            if (ips.isEmpty()) {
                out.write(new byte[]{0x05, 0x01, 0x00, 0x01, 0, 0, 0, 0, 0, 0});
                out.flush();
                client.close();
                return;
            }

            Socket remote = null;
            Exception last = null;
            for (String ip : ips) {
                try {
                    remote = new Socket();
                    remote.connect(new InetSocketAddress(InetAddress.getByName(ip), portT), 10000);
                    remote.setTcpNoDelay(true);
                    break;
                } catch (Exception e) {
                    last = e;
                    remote = null;
                }
            }
            if (remote == null) {
                if (last != null) Log.w("DohSocksBridge", "connect: " + last.getMessage());
                out.write(new byte[]{0x05, 0x03, 0x00, 0x01, 0, 0, 0, 0, 0, 0});
                out.flush();
                client.close();
                return;
            }

            // success reply
            out.write(new byte[]{0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0,
                    (byte) ((portT >> 8) & 0xff), (byte) (portT & 0xff)});
            out.flush();

            // pipe
            final Socket fc = client;
            final Socket fr = remote;
            Thread a = new Thread(() -> pipe(fc, fr));
            Thread b = new Thread(() -> pipe(fr, fc));
            a.start();
            b.start();
            a.join(120000);
            b.interrupt();
            client.close();
            remote.close();
        } catch (Exception e) {
            Log.w("DohSocksBridge", "handle: " + e.getMessage());
            try {
                client.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void readFully(InputStream in, byte[] buf) throws Exception {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) throw new Exception("eof");
            off += n;
        }
    }

    private static void pipe(Socket from, Socket to) {
        byte[] buf = new byte[16384];
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (Exception ignored) {
        }
        try {
            to.shutdownOutput();
        } catch (Exception ignored) {
        }
    }
}
