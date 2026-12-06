import { NextRequest, NextResponse } from "next/server";



/**
 * Local relay for the MyAnimeList OAuth + API.
 * The browser cannot call myanimelist.net directly (missing CORS headers), so
 * this route forwards requests with the user's own token. Nothing is stored
 * server-side — the app remains fully local.
 */

const MAL_API = "https://api.myanimelist.net/v2";
const MAL_OAUTH = "https://myanimelist.net/v1/oauth2";

export async function GET(req: NextRequest, ctx: { params: Promise<{ path: string[] }> }) {
  const { path } = await ctx.params;
  const auth = req.headers.get("authorization");
  if (!auth) return NextResponse.json({ error: "missing token" }, { status: 401 });
  const url = `${MAL_API}/${path.join("/")}${req.nextUrl.search}`;
  try {
    const res = await fetch(url, { headers: { Authorization: auth } });
    const text = await res.text();
    return new NextResponse(text, { status: res.status, headers: { "Content-Type": "application/json" } });
  } catch (e) {
    return NextResponse.json({ error: (e as Error).message }, { status: 502 });
  }
}

export async function PUT(req: NextRequest, ctx: { params: Promise<{ path: string[] }> }) {
  const { path } = await ctx.params;
  const auth = req.headers.get("authorization");
  if (!auth) return NextResponse.json({ error: "missing token" }, { status: 401 });
  const url = `${MAL_API}/${path.join("/")}`;
  const body = await req.text();
  try {
    const res = await fetch(url, {
      method: "PUT",
      headers: { Authorization: auth, "Content-Type": "application/x-www-form-urlencoded" },
      body,
    });
    const text = await res.text();
    return new NextResponse(text, { status: res.status, headers: { "Content-Type": "application/json" } });
  } catch (e) {
    return NextResponse.json({ error: (e as Error).message }, { status: 502 });
  }
}

export async function POST(req: NextRequest, ctx: { params: Promise<{ path: string[] }> }) {
  const { path } = await ctx.params;
  if (path[0] === "oauth" && path[1] === "token") {
    try {
      const { code, verifier, clientId, redirectUri } = (await req.json()) as { code: string; verifier: string; clientId: string; redirectUri: string };
      const body = new URLSearchParams({
        client_id: clientId,
        code,
        code_verifier: verifier,
        grant_type: "authorization_code",
        redirect_uri: redirectUri,
      });
      const res = await fetch(`${MAL_OAUTH}/token`, {
        method: "POST",
        headers: { "Content-Type": "application/x-www-form-urlencoded" },
        body: body.toString(),
      });
      const json = await res.text();
      return new NextResponse(json, { status: res.status, headers: { "Content-Type": "application/json" } });
    } catch (e) {
      return NextResponse.json({ error: (e as Error).message }, { status: 502 });
    }
  }
  return NextResponse.json({ error: "not supported" }, { status: 400 });
}
