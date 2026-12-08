"use client";

/**
 * Settings › Manga reader — the ONLY home of the page-curl reader settings.
 * Removed from Player settings and from the manga-tab settings page; this
 * entry sits directly below Playback settings in the main Settings list.
 */

import { PageHeader, SettingsRow, Toggle } from "@/components/ui";
import { useSettings } from "@/lib/stores";

/** Settings › Manga reader. */
export default function MangaReaderSettingsPage() {
  const { settings, update } = useSettings();

  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title="Manga reader" />

      {/* ---------- page turn style ---------- */}
      <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Page Turn Style</p>
      <div className="overflow-hidden rounded-2xl">
        <button
          onClick={() => update({ mangaPageTurn: "curl" })}
          className={`flex w-full items-center gap-3 px-4 py-3.5 text-left ${settings.mangaPageTurn === "curl" ? "bg-surface2" : "bg-surface hover:bg-surface2"}`}
        >
          <span className="min-w-0 flex-1">
            <span className="block text-[15px] font-medium">Page curl (book)</span>
            <span className="mt-0.5 block text-xs leading-relaxed text-txt2">
              3D page flip with real fold physics — the ARCANE default. Pages follow your thumb, release snaps or cancels.
            </span>
          </span>
          {settings.mangaPageTurn === "curl" && <span className="rounded-full bg-brand px-2.5 py-0.5 text-[11px] font-semibold text-bg">Active</span>}
        </button>
        {([
          { v: "paged", l: "Paged (LTR/RTL)", d: "Classic pager with slide transitions" },
          { v: "scroll", l: "Vertical scroll", d: "Continuous webtoon-style list" },
          { v: "webtoon", l: "Webtoon strip", d: "No gaps, no page turns — one long canvas" },
        ] as const).map((o) => (
          <button
            key={o.v}
            onClick={() => update({ mangaPageTurn: o.v })}
            className={`flex w-full items-center gap-3 px-4 py-3 text-left ${settings.mangaPageTurn === o.v ? "bg-surface2" : "bg-surface hover:bg-surface2"}`}
          >
            <span className="min-w-0 flex-1">
              <span className="block text-[15px]">{o.l}</span>
              <span className="mt-0.5 block text-[11px] text-txt2">{o.d}</span>
            </span>
            {settings.mangaPageTurn === o.v && <span className="rounded-full bg-brand px-2.5 py-0.5 text-[11px] font-semibold text-bg">Active</span>}
          </button>
        ))}
      </div>

      {/* ---------- direction & gestures ---------- */}
      <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Reading Direction</p>
      <div className="overflow-hidden rounded-2xl">
        <div className="bg-surface px-4 py-3.5">
          <p className="text-[15px]">Direction</p>
          <div className="mt-2 flex gap-1.5">
            {([
              { v: "rtl", l: "Right to left (Japanese)" },
              { v: "ltr", l: "Left to right (Western)" },
            ] as const).map((o) => (
              <button
                key={o.v}
                onClick={() => update({ mangaReadingDirection: o.v })}
                className={`rounded-full px-3.5 py-1.5 text-[12px] font-medium ${settings.mangaReadingDirection === o.v ? "bg-txt text-bg" : "bg-surface2"}`}
              >
                {o.l}
              </button>
            ))}
          </div>
          <p className="mt-2 text-xs leading-relaxed text-txt2">
            Right-to-left: swipe toward the left edge to advance — Japanese manga order.
          </p>
        </div>
      </div>

      {/* ---------- auto turn & hardware ---------- */}
      <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Page Turning</p>
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow
          first
          title="Auto page turn"
          summary="Hands-free page turning with the same curl animation — pauses when you touch the page, zoom in or reach the chapter end"
          right={
            <select
              value={String(settings.mangaAutoTurnSec)}
              onChange={(e) => update({ mangaAutoTurnSec: Number(e.target.value) })}
              className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
              aria-label="Auto page turn"
            >
              <option value="0">Off</option>
              <option value="3">3 seconds</option>
              <option value="5">5 seconds</option>
              <option value="8">8 seconds</option>
              <option value="12">12 seconds</option>
            </select>
          }
        />
        <SettingsRow
          title="Volume buttons turn pages"
          summary="Hardware volume up = previous page, volume down = next page — silently, without the system volume bar"
          right={<Toggle checked={settings.mangaVolumeTurn} onChange={(v) => update({ mangaVolumeTurn: v })} label="Volume page turn" />}
        />
        <SettingsRow
          title="Tap zones"
          summary="Tap the left / right 30% of the screen to turn pages and the center to show the reader controls"
          right={<Toggle checked={settings.mangaTapZones} onChange={(v) => update({ mangaTapZones: v })} label="Tap zones" />}
        />
        <SettingsRow
          last
          title="E-ink mode"
          summary="Grayscale pages, no gradients or animations — easier on the eyes and e-readers"
          right={<Toggle checked={settings.mangaEInk} onChange={(v) => update({ mangaEInk: v })} label="E-ink" />}
        />
      </div>

      <p className="mt-2 px-1 text-xs leading-relaxed text-txt2">
        Inside the reader: pinch to zoom (1x–4x, double-tap 2.5x) · brightness slider · page scrubber · RTL/LTR toggle · auto-turn speed selector · landscape shows a two-page spread with center spine · pages beside the current one are preloaded so curling never flashes.
      </p>
    </div>
  );
}
