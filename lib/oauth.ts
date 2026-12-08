/**
 * Connected Apps: AniList (OAuth implicit, browser-only) and
 * MyAnimeList (OAuth2 PKCE, token exchange via the /api/mal proxy route).
 * Users register their own client IDs at anilist.co / myanimelist.net
 * (apiconfig) and set the redirect URI shown in Settings.
 */

import { apiBase } from "@/lib/shell";

export function redirectUri(): string {
  if (typeof window === "undefined") return "";
  // the deployed origin is the redirect landing inside the packaged shells
  return `${apiBase() || window.location.origin}/settings`;
}

// ---------- AniList (implicit grant) ----------
export function anilistAuthorizeUrl(clientId: string): string {
  const p = new URLSearchParams({
    client_id: clientId,
    response_type: "token",
    redirect_uri: redirectUri(),
  });
  return `https://anilist.co/api/v2/oauth/authorize?${p.toString()}`;
}

export function readAnilistTokenFromHash(): string | null {
  if (typeof window === "undefined") return null;
  if (!window.location.hash.includes("access_token")) return null;
  const p = new URLSearchParams(window.location.hash.slice(1));
  const token = p.get("access_token");
  if (token) history.replaceState(null, "", window.location.pathname);
  return token;
}

export async function anilistViewer(token: string): Promise<{ name: string; id: number }> {
  const res = await fetch("https://graphql.anilist.co", {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
    body: JSON.stringify({ query: `query { Viewer { id name } }` }),
  });
  const json = await res.json();
  if (json.errors) throw new Error(json.errors[0]?.message || "AniList auth failed");
  return json.data.Viewer;
}

export async function anilistFetchList(token: string, userId: number): Promise<Record<number, { status: ListStatusAlias; progress: number; score: number }>> {
  const q = `query ($userId: Int) {
    MediaListCollection(userId: $userId, type: ANIME) {
      lists { entries { mediaId progress score(format: POINT_10) status } }
    }
  }`;
  const res = await fetch("https://graphql.anilist.co", {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
    body: JSON.stringify({ query: q, variables: { userId } }),
  });
  const json = await res.json();
  const out: Record<number, { status: ListStatusAlias; progress: number; score: number }> = {};
  for (const list of json.data.MediaListCollection.lists || []) {
    for (const e of list.entries || []) {
      out[e.mediaId] = { status: e.status, progress: e.progress || 0, score: e.score || 0 };
    }
  }
  return out;
}

export async function anilistSaveEntry(token: string, mediaId: number, status: ListStatusAlias, progress: number, score: number): Promise<void> {
  const q = `mutation ($mediaId: Int, $status: MediaListStatus, $progress: Int, $score: Int) {
    SaveMediaListEntry(mediaId: $mediaId, status: $status, progress: $progress, score(format: POINT_10): $score) { id }
  }`;
  await fetch("https://graphql.anilist.co", {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
    body: JSON.stringify({ query: q, variables: { mediaId, status: aliasToAnilist(status), progress, score } }),
  });
}

// ---------- MyAnimeList (PKCE via proxy) ----------
function randomVerifier(length = 96): string {
  const chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~";
  let out = "";
  const arr = new Uint8Array(length);
  crypto.getRandomValues(arr);
  for (let i = 0; i < length; i++) out += chars[arr[i] % chars.length];
  return out;
}

export function malAuthorizeUrl(clientId: string, codeChallenge: string): string {
  const p = new URLSearchParams({
    response_type: "code",
    client_id: clientId,
    code_challenge: codeChallenge,
    code_challenge_method: "plain",
    redirect_uri: redirectUri(),
  });
  return `https://myanimelist.net/v1/oauth2/authorize?${p.toString()}`;
}

export function startMalAuth(clientId: string): string {
  const challenge = randomVerifier(96);
  sessionStorage.setItem("mal_code_verifier", challenge);
  sessionStorage.setItem("mal_client_id", clientId);
  return malAuthorizeUrl(clientId, challenge);
}

export interface MalTokenResponse {
  access_token: string;
  refresh_token: string;
  token_type: string;
  expires_in: number;
}

export async function malExchangeCode(code: string): Promise<MalTokenResponse> {
  const verifier = sessionStorage.getItem("mal_code_verifier") || "";
  const clientId = sessionStorage.getItem("mal_client_id") || "";
  const res = await fetch(`${apiBase()}/api/mal/oauth/token`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ code, verifier, clientId, redirectUri: redirectUri() }),
  });
  if (!res.ok) throw new Error((await res.json().catch(() => ({}))).error || "MAL token exchange failed");
  return res.json();
}

export type ListStatusAlias = "watching" | "completed" | "plan" | "on_hold" | "dropped" | "rewatching";

// local alias kept for import compatibility
export type ListStatus = ListStatusAlias;

const ANILIST_STATUS: Record<ListStatusAlias, string> = {
  watching: "CURRENT",
  completed: "COMPLETED",
  plan: "PLANNING",
  on_hold: "PAUSED",
  dropped: "DROPPED",
  rewatching: "REPEATING",
};

export function aliasToAnilist(s: ListStatusAlias): string {
  return ANILIST_STATUS[s] || "PLANNING";
}

export function anilistToAlias(s: string): ListStatusAlias {
  const map: Record<string, ListStatusAlias> = { CURRENT: "watching", COMPLETED: "completed", PLANNING: "plan", PAUSED: "on_hold", DROPPED: "dropped", REPEATING: "rewatching" };
  return map[s] || "plan";
}

const MAL_STATUS: Record<ListStatusAlias, string> = {
  watching: "watching",
  completed: "completed",
  plan: "plan_to_watch",
  on_hold: "on_hold",
  dropped: "dropped",
  rewatching: "watching",
};

export function aliasToMal(s: ListStatusAlias): string {
  return MAL_STATUS[s] || "plan_to_watch";
}

export function malToAlias(s: string): ListStatusAlias {
  const map: Record<string, ListStatusAlias> = { watching: "watching", completed: "completed", plan_to_watch: "plan", on_hold: "on_hold", dropped: "dropped" };
  return map[s] || "plan";
}


