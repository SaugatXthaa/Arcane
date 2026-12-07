"use client";

/**
 * Global error boundary — last-resort recovery screen for layout-level
 * crashes (replaces the blank/white screen with a readable dark fallback).
 */

import { useEffect } from "react";

export default function GlobalError({ error, reset }: { error: Error & { digest?: string }; reset: () => void }) {
  useEffect(() => {
    // eslint-disable-next-line no-console
    console.error("ARCANE fatal error:", error);
  }, [error]);

  return (
    <html lang="en" style={{ background: "#000" }}>
      <body style={{ background: "#000", color: "#fff", fontFamily: "Roboto, system-ui, sans-serif", margin: 0 }}>
        <div style={{ position: "fixed", inset: 0, display: "flex", flexDirection: "column", alignItems: "center", justifyContent: "center", gap: 16, padding: 24, textAlign: "center" }}>
          <p style={{ fontSize: 18, fontWeight: 600, margin: 0 }}>ARCANE hit a problem</p>
          <p style={{ fontSize: 13, color: "rgba(255,255,255,0.6)", maxWidth: 360, margin: 0 }}>
            {error?.message || "The app failed to start."}
          </p>
          <button
            onClick={reset}
            style={{ background: "#fff", color: "#000", border: "none", borderRadius: 999, padding: "10px 24px", fontSize: 14, fontWeight: 500 }}
          >
            Try again
          </button>
        </div>
      </body>
    </html>
  );
}
