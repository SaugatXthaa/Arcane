import { getList } from "./db";
import type { ListEntry, ListStatus } from "./types";

/**
 * MAL-compatible XML export / import.
 * Format follows the standard `animetitle` XML that MAL itself exports, so
 * lists can be moved between MAL, ARCANE and other compatible apps.
 */

const STATUS_OUT: Record<ListStatus, string> = {
  watching: "Watching",
  completed: "Completed",
  plan: "Plan to Watch",
  on_hold: "On-Hold",
  dropped: "Dropped",
  rewatching: "Watching",
};

const STATUS_IN: Record<string, ListStatus> = {
  "Watching": "watching",
  "Completed": "completed",
  "Plan to Watch": "plan",
  "Currently Watching": "watching",
  "On-Hold": "on_hold",
  "On Hold": "on_hold",
  "Dropped": "dropped",
};

function esc(s: string): string {
  return s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
}

function formatDate(ts: number | null): string {
  if (!ts) return "0000-00-00";
  const d = new Date(ts);
  const mm = String(d.getMonth() + 1).padStart(2, "0");
  const dd = String(d.getDate()).padStart(2, "0");
  return `${d.getFullYear()}-${mm}-${dd}`;
}

export async function exportMalXml(userName = "ARCANE User"): Promise<string> {
  const list = await getList();
  const entries = [...list].sort((a, b) => a.mediaId - b.mediaId);
  const xml = `<?xml version="1.0" encoding="UTF-8" ?>
<myanimelist>
  <myinfo>
    <user_id></user_id>
    <user_name>${esc(userName)}</user_name>
    <user_export_type>1</user_export_type>
    <user_total_anime>${entries.length}</user_total_anime>
    <user_total_watching>${entries.filter((e) => e.status === "watching").length}</user_total_watching>
    <user_total_completed>${entries.filter((e) => e.status === "completed").length}</user_total_completed>
    <user_total_onhold>${entries.filter((e) => e.status === "on_hold").length}</user_total_onhold>
    <user_total_dropped>${entries.filter((e) => e.status === "dropped").length}</user_total_dropped>
    <user_total_plantowatch>${entries.filter((e) => e.status === "plan").length}</user_total_plantowatch>
  </myinfo>
${entries
  .map(
    (e) => `  <anime>
    <series_animedb_id>${e.idMal ?? e.mediaId}</series_animedb_id>
    <series_title>${esc(e.title)}</series_title>
    <series_type></series_type>
    <series_episodes>${e.episodes ?? 0}</series_episodes>
    <my_id>0</my_id>
    <my_watched_episodes>${e.progress}</my_watched_episodes>
    <my_start_date>0000-00-00</my_start_date>
    <my_finish_date>0000-00-00</my_finish_date>
    <my_score>${e.score || 0}</my_score>
    <my_status>${STATUS_OUT[e.status]}</my_status>
    <my_rewatching>0</my_rewatching>
    <my_comments>Exported from ARCANE</my_comments>
    <my_times_watched>0</my_times_watched>
    <my_storage></my_storage>
    <my_storage_amount></my_storage_amount>
    <my_priority>LOW</my_priority>
    <animes>
    </animes>
  </anime>`
  )
  .join("\n")}
</myanimelist>`;
  return xml;
}

export function downloadFile(content: string | Blob, filename: string, mime = "application/octet-stream"): void {
  const blob = typeof content === "string" ? new Blob([content], { type: mime }) : content;
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 5000);
}

export interface XmlImportResult {
  parsed: number;
  matched: number;
  unmatched: { title: string; id: number; status: ListStatus; progress: number; score: number }[];
}

export async function parseMalXml(text: string): Promise<XmlImportResult["unmatched"]> {
  const doc = new DOMParser().parseFromString(text, "application/xml");
  const animes = Array.from(doc.querySelectorAll("anime"));
  const out: XmlImportResult["unmatched"] = [];
  for (const a of animes) {
    const id = Number(a.querySelector("series_animedb_id")?.textContent || 0);
    const title = a.querySelector("series_title")?.textContent || "";
    const status = STATUS_IN[a.querySelector("my_status")?.textContent?.trim() || ""] || "plan";
    const progress = Number(a.querySelector("my_watched_episodes")?.textContent || 0);
    const score = Number(a.querySelector("my_score")?.textContent || 0);
    if (!title) continue;
    out.push({ title, id, status, progress, score });
  }
  return out;
}
