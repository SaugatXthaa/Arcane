"use client";

import { Suspense } from "react";
import { useSearchParams } from "next/navigation";
import { AnimeDetailBody } from "./[id]/AnimeClient";

/** /anime?id=… — anime "channel" page (watch-page channel links). */
export default function AnimeChannelPage() {
  return (
    <Suspense fallback={<div className="py-16 text-center text-sm text-txt2">Loading…</div>}>
      <AnimeChannelInner />
    </Suspense>
  );
}

function AnimeChannelInner() {
  const sp = useSearchParams();
  const id = Number(sp.get("id") || 0);
  return <AnimeDetailBody id={id} />;
}
