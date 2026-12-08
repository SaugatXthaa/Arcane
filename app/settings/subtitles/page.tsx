"use client";

import { PageHeader, SettingsRow } from "@/components/ui";
import { useSettings } from "@/lib/stores";
import { SUB_FONTS, DEFAULT_SETTINGS } from "@/lib/types";

const DELAY_OPTIONS = [
  { v: 0, label: "Default" },
  { v: 0.5, label: "+0.50s later" },
  { v: 1, label: "+1.00s later" },
  { v: 2, label: "+2.00s later" },
  { v: -0.5, label: "0.50s earlier" },
  { v: -1, label: "1.00s earlier" },
  { v: -2, label: "2.00s earlier" },
];

function Slider({ label, unit, value, min, max, step, onChange }: { label: string; unit: string; value: number; min: number; max: number; step: number; onChange: (v: number) => void }) {
  return (
    <>
      <p className="mb-2 px-1 text-[13px] font-medium text-txt2">
        {label} — {value}
        {unit}
      </p>
      <input
        type="range"
        min={min}
        max={max}
        step={step}
        value={value}
        onChange={(e) => onChange(Number(e.target.value))}
        className="w-full accent-current"
        aria-label={label}
      />
    </>
  );
}

/** Settings › Subtitles — live preview + styling, same-to-same with the APK. */
export default function SubtitleSettingsPage() {
  const { settings, update } = useSettings();

  const previewStyle = {
    fontFamily:
      settings.subFontFamily === "Default" ? undefined : `${settings.subFontFamily}, sans-serif`,
    fontWeight: settings.subFontWeight === "bold" ? 700 : 400,
    fontSize: `${Math.round(15 * (settings.subFontSize / 100))}px`,
    color: settings.subTextColor,
    WebkitTextStroke: `${settings.subOutline * 0.9}px ${settings.subOutlineColor}`,
    paintOrder: "stroke" as const,
    background: `rgba(0,0,0,${settings.subBgOpacity / 100})`,
    paddingBottom: settings.subBgOpacity > 0 ? 4 : 0,
    paddingTop: settings.subBgOpacity > 0 ? 2 : 0,
  };

  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title="Subtitle settings" />

      {/* live preview — STAYS PINNED under the page header while the options
          scroll beneath it, exactly like the APK: every bottom setting can be
          changed with the preview still visible */}
      <div className="sticky top-14 z-20 -mx-3 bg-bg px-3 pb-3 pt-3 sm:-mx-4 sm:px-4">
      <div className="relative flex aspect-video w-full items-end justify-center overflow-hidden rounded-2xl bg-surface2 shadow-lg">
        <div className="absolute inset-0 bg-gradient-to-br from-neutral-700 via-neutral-500 to-neutral-800" />
        <div className="absolute left-6 top-6 h-16 w-16 rounded-full bg-neutral-400 blur-sm" />
        <div className="absolute bottom-10 right-8 h-24 w-40 rounded-xl bg-neutral-600 blur-sm" />
        <p
          className="relative z-10 max-w-[85%] text-center leading-snug"
          style={{ ...previewStyle, marginBottom: `${100 - settings.subVertical}%` }}
        >
          This is how your subtitles will look.
        </p>
      </div>
      </div>

      {/* font family */}
      <p className="mb-1 mt-6 px-1 text-[13px] font-medium text-txt2">Font family</p>
      <div className="no-scrollbar flex gap-2 overflow-x-auto pb-1">
        {SUB_FONTS.map((f) => (
          <button
            key={f}
            onClick={() => update({ subFontFamily: f })}
            className={`shrink-0 rounded-full px-4 py-2 text-sm font-medium ${settings.subFontFamily === f ? "bg-txt text-bg" : "bg-surface text-txt hover:bg-surface2"}`}
          >
            {f}
          </button>
        ))}
      </div>

      {/* weight */}
      <p className="mb-1 mt-5 px-1 text-[13px] font-medium text-txt2">Font weight</p>
      <div className="inline-flex rounded-full bg-surface p-1">
        {(["normal", "bold"] as const).map((w) => (
          <button
            key={w}
            onClick={() => update({ subFontWeight: w })}
            className={`rounded-full px-6 py-2 text-sm font-medium capitalize ${settings.subFontWeight === w ? "bg-txt text-bg" : "text-txt2"}`}
          >
            {w}
          </button>
        ))}
      </div>

      <div className="mt-6">
        <Slider label="Font size" unit="%" value={settings.subFontSize} min={50} max={200} step={5} onChange={(v) => update({ subFontSize: v })} />
        <div className="mt-5" />
        <Slider label="Vertical position" unit="%" value={settings.subVertical} min={0} max={100} step={1} onChange={(v) => update({ subVertical: v })} />
        <div className="mt-5" />
        <Slider label="Outline thickness" unit="dp" value={settings.subOutline} min={0} max={4} step={1} onChange={(v) => update({ subOutline: v })} />
        <div className="mt-5" />
        <Slider label="Background opacity" unit="%" value={settings.subBgOpacity} min={0} max={100} step={5} onChange={(v) => update({ subBgOpacity: v })} />
      </div>

      <div className="mt-6 overflow-hidden rounded-2xl">
        <SettingsRow
          first
          title="Translate subtitles"
          summary="Real translated subtitles for every track — timing stays perfectly synced, text translated to the chosen language"
          right={
            <select
              value={settings.subTranslateTo}
              onChange={(e) => update({ subTranslateTo: e.target.value })}
              className="max-w-[170px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
              aria-label="Translate subtitles to"
            >
              <option value="off">Off</option>
              <option value="en">English</option>
              <option value="ja">日本語</option>
              <option value="es">Español</option>
              <option value="pt">Português</option>
              <option value="fr">Français</option>
              <option value="de">Deutsch</option>
              <option value="it">Italiano</option>
              <option value="ru">Русский</option>
              <option value="ar">العربية</option>
              <option value="hi">हिन्दी</option>
              <option value="id">Indonesia</option>
              <option value="th">ไทย</option>
              <option value="vi">Tiếng Việt</option>
              <option value="ko">한국어</option>
              <option value="zh-CN">中文（简体）</option>
            </select>
          }
        />
        <SettingsRow
          title="Text color"
          right={
            <input
              type="color"
              value={settings.subTextColor}
              onChange={(e) => update({ subTextColor: e.target.value })}
              className="h-8 w-12 cursor-pointer rounded border border-line bg-transparent"
              aria-label="Text color"
            />
          }
        />
        <SettingsRow
          title="Outline color"
          right={
            <input
              type="color"
              value={settings.subOutlineColor}
              onChange={(e) => update({ subOutlineColor: e.target.value })}
              className="h-8 w-12 cursor-pointer rounded border border-line bg-transparent"
              aria-label="Outline color"
            />
          }
        />
        <SettingsRow
          last
          title="Subtitle delay"
          summary={String(DELAY_OPTIONS.find((d) => d.v === settings.subDelay)?.label || "Default")}
          right={
            <select
              value={String(settings.subDelay)}
              onChange={(e) => update({ subDelay: Number(e.target.value) })}
              className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
              aria-label="Subtitle delay"
            >
              {DELAY_OPTIONS.map((d) => (
                <option key={d.v} value={String(d.v)}>
                  {d.label}
                </option>
              ))}
            </select>
          }
        />
      </div>

      <div className="mt-6">
        <button
          onClick={() =>
            update({
              subFontFamily: DEFAULT_SETTINGS.subFontFamily,
              subFontWeight: DEFAULT_SETTINGS.subFontWeight,
              subFontSize: DEFAULT_SETTINGS.subFontSize,
              subVertical: DEFAULT_SETTINGS.subVertical,
              subOutline: DEFAULT_SETTINGS.subOutline,
              subBgOpacity: DEFAULT_SETTINGS.subBgOpacity,
              subTextColor: DEFAULT_SETTINGS.subTextColor,
              subOutlineColor: DEFAULT_SETTINGS.subOutlineColor,
              subDelay: DEFAULT_SETTINGS.subDelay,
            })
          }
          className="w-full !rounded-full bg-surface px-4 py-2 text-sm font-medium text-txt transition !py-3 hover:bg-surface2 disabled:opacity-50"
        >
          Reset subtitle settings
        </button>
      </div>
    </div>
  );
}
