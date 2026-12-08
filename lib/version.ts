/**
 * Single source of truth for the app version.
 * Bump APP_VERSION / APP_VERSION_CODE together with public/ota-manifest.json
 * when releasing an update.
 */
export const APP_NAME = "ARCANE";
export const APP_VERSION = "3.13.1";
export const APP_VERSION_CODE = 21;

/**
 * Where the Android/iOS shells (running from a local packaged origin) fetch
 * the OTA manifest from. The web app itself serves the manifest from its own
 * origin root (/ota-manifest.json).
 */
export const OTA_MANIFEST_FALLBACK_URL = "https://anime-app-l6v5.zai-ai.site/ota-manifest.json";
