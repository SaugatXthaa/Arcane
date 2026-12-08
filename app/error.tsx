"use client";

/**
 * Route error boundary — the "random white screen where nothing is visible"
 * fix. A client-side render crash previously unmounted the whole tree and
 * left a blank (white) page. Now the crash renders a dark ARCANE recovery
 * screen with the error text and a Retry button, always readable.
 */

import { useEffect } from "react";

export default function Error({ error, reset }: { error: Error & { digest?: string }; reset: () => void }) {
  useEffect(() => {
    // eslint-disable-next-line no-console
    console.error("ARCANE render error:", error);
  }, [error]);

  return (
    <div className="fixed inset-0 z-[999] flex flex-col items-center justify-center gap-4 bg-black px-6 text-center text-white">
      <p className="text-lg font-semibold">Something went wrong</p>
      <p className="max-w-sm text-sm text-white/60">{error?.message || "The screen failed to render."}</p>
      <button
        onClick={reset}
        className="rounded-full bg-white px-6 py-2.5 text-sm font-medium text-black active:opacity-80"
      >
        Try again
      </button>
    </div>
  );
}
