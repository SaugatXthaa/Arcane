import { openDB } from "idb";

/** List all followed studios (newest first). */
export async function listFollows(): Promise<string[]> {
  try {
    const db = await openDB("anime-app", 1);
    const keys = await db.getAllKeys("follows");
    const out: string[] = [];
    for (const k of keys) out.push(String(k));
    return out;
  } catch {
    return [];
  }
}
