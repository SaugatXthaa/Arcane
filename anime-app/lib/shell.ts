/**
 * Packaged-shell helpers.
 *
 * The Android/iOS shells run the web app from a local packaged origin
 * (capacitor://localhost / ionic://localhost / anime://…). Same-origin
 * relative /api/... paths DON'T EXIST there — every server-side relay call
 * must be aimed at the deployed site origin instead.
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
export function apiBase(): string {
  if (typeof window === "undefined") return "";
  return packagedShell() ? SITE_ORIGIN : "";
}
