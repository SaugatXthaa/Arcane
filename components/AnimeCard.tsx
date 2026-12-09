"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import type { Media } from "@/lib/types";
import { compactNumber, metaLine } from "@/lib/format";
import { getHistoryEntry, getListEntry } from "@/lib/db";
import { titleOf } from "@/lib/anilist";
import { prefetchServers } from "@/lib/streams";

export function DurationChip({ media }: { media: Media }) {
  if (media.duration) return <span className="glass-lens absolute bottom-1 right-1 rounded px-1 py-0.5 text-xs font-medium text-white">{media.duration}m</span>;
  if (media.status === "RELEASING") return <span className="glass-lens absolute bottom-1 right-1 rounded px-1 py-0.5 text-xs font-medium text-white">Airing</span>;
  return null;
}

/** Round channel avatar — the anime's own cover image, letter fallback. */
export function CoverAvatar({ media, size = 36 }: { media: Media; size?: number }) {
  const [failed, setFailed] = useState(false);
  if (!media.cover || failed) return <StudioAvatar name={media.studio} size={size} />;
  return (
    <span className="relative block shrink-0 overflow-hidden rounded-full bg-surface2" style={{ width: size, height: size }}>
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img src={media.cover} alt="" loading="lazy" onError={() => setFailed(true)} className="absolute inset-0 h-full w-full object-cover" draggable={false} />
    </span>
  );
}

export function StudioAvatar({ name, size = 36 }: { name: string | null; size?: number }) {
  const letter = (name || "A")[0].toUpperCase();
  return (
    <span
      className="flex shrink-0 items-center justify-center rounded-full text-sm font-bold text-white"
      style={{ width: size, height: size, background: "var(--brand)" }}
    >
      {letter}
    </span>
  );
}

interface CardProps {
  media: Media;
  progress?: { position: number; duration: number; ep: number } | null;
  showChannel?: boolean;
  /** override link (e.g. continue watching to specific ep) */
  href?: string;
}

export function Thumb({ media, className }: { media: Media; className?: string }) {
  return (
    <div className={`glass-ring relative overflow-hidden rounded-xl bg-surface2 ${className || "aspect-video w-full"}`}>
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img
        src={media.cover}
        alt={titleOf(media)}
        loading="lazy"
        className="absolute inset-0 h-full w-full object-cover"
        draggable={false}
      />
    </div>
  );
}

export default function AnimeCard({ media, progress, showChannel = true, href }: CardProps) {
  const [channel, setChannel] = useState<string | null>(media.studio);
  useEffect(() => {
    if (channel) return;
    setChannel(media.studio || "ARCANE Catalog");
  }, [media.studio, channel]);

  const link = href ?? `/watch?v=${media.id}`;

  return (
    <div className="group min-w-0">
      <Link href={link} onClick={() => prefetchServers(media.id, 1)} className="block">
        <div className="relative">
          <Thumb media={media} className="aspect-video w-full" />
          <DurationChip media={media} />
          {progress && progress.duration > 0 && (
            <>
              <span className="absolute bottom-0 left-0 right-0 h-1 bg-white/30">
                <span className="block h-full bg-brand" style={{ width: `${Math.min(100, (progress.position / progress.duration) * 100)}%` }} />
              </span>
              <span className="glass-lens absolute bottom-2 left-1 rounded px-1 py-0.5 text-xs font-medium text-white">
                EP {progress.ep} • {Math.round((progress.position / 60))}m left
              </span>
            </>
          )}
        </div>
      </Link>
      <div className="mt-3 flex gap-3">
        {showChannel && (
          <Link href={`/anime/${media.id}`} aria-label="Series details" className="mt-0.5 shrink-0">
            <CoverAvatar media={media} />
          </Link>
        )}
        <div className="min-w-0 flex-1">
          <Link href={link}>
            <h3 className="line-clamp-2-fix text-base font-medium leading-snug">{titleOf(media)}</h3>
          </Link>
          <p className="mt-1 truncate text-sm text-txt2">{media.studio || "Unknown Studio"}</p>
          <p className="text-sm text-txt2">
            {compactNumber(media.popularity)} views
            {media.averageScore ? ` • ${media.averageScore}% rated` : ""}
          </p>
          {metaLine(media) && <p className="text-sm text-txt2">{metaLine(media)}</p>}
        </div>
      </div>
    </div>
  );
}
