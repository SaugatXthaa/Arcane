import type { NextConfig } from "next";

// CAPACITOR=1 -> fully static export for wrapping into the Android/iOS shell
// DEPLOY_STANDALONE=1 -> self-contained Node server output for cloud deploys
const isCapacitor = process.env.CAPACITOR === "1";
const isStandalone = process.env.DEPLOY_STANDALONE === "1";

const nextConfig: NextConfig = {
  ...(isCapacitor ? { output: "export" as const, trailingSlash: true } : {}),
  ...(isStandalone ? { output: "standalone" as const } : {}),
  // Prerender-cache OFF: every page is client-rendered, and prerendered
  // shells cached with year-long s-maxage served stale UI after deploys.
  // Dynamic HTML (no-store) makes every deploy reach users immediately.
  cacheComponents: false,
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
};

export default nextConfig;
