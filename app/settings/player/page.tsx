"use client";

import { PageHeader, SettingsRow, Toggle } from "@/components/ui";
import { useSettings } from "@/lib/stores";
import { haptic } from "@/lib/format";
import { MonitorPlay, Clapperboard } from "lucide-react";

const ANIME4K_MODES = [
  { v: 0, label: "Off", desc: "No shaders (fastest)" },
  { v: 1, label: "Mode A (HQ)", desc: "Restore_CNN_VL + Upscale_CNN_x2_VL + AutoDownscalePre + Upscale_CNN_x2_M" },
  { v: 2, label: "Mode B (HQ)", desc: "Restore_CNN_Soft_VL + Upscale_CNN_x2_VL + AutoDownscalePre + Upscale_CNN_x2_M" },
  { v: 3, label: "Mode C (HQ)", desc: "Upscale_Denoise_CNN_x2_VL + AutoDownscalePre + Upscale_CNN_x2_M" },
  { v: 4, label: "Mode A+A (HQ)", desc: "Mode A + extra Restore_CNN_M polish pass" },
  { v: 5, label: "Mode B+B (HQ)", desc: "Mode B + extra Restore_CNN_Soft_M polish pass" },
  { v: 6, label: "Mode C+A (HQ)", desc: "Mode C + extra Restore_CNN_M polish pass" },
];

/** Settings › Player — engine picker (Default ↔ Desuka MPV) + playback prefs. */
export default function PlayerSettingsPage() {
  const { settings, update } = useSettings();
  const desuka = settings.playerEngine === "desuka";

  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title="Player settings" />

      {/* ---------- player engine ---------- */}
      <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Player Engine</p>
      <div className="overflow-hidden rounded-2xl">
        <button
          onClick={() => {
            haptic();
            update({ playerEngine: "default" });
          }}
          className={`flex w-full items-center gap-3 px-4 py-3.5 text-left ${!desuka ? "bg-surface2" : "bg-surface hover:bg-surface2"}`}
        >
          <MonitorPlay size={22} className={desuka ? "text-txt2" : "text-brand"} />
          <span className="min-w-0 flex-1">
            <span className="block text-[15px] font-medium">ARCANE Default</span>
            <span className="mt-0.5 block text-xs leading-relaxed text-txt2">
              Native player with gestures, double-tap skip, ambient glow and up-next autoplay.
            </span>
          </span>
          {!desuka && <span className="rounded-full bg-brand px-2.5 py-0.5 text-[11px] font-semibold text-bg">Active</span>}
        </button>
        <button
          onClick={() => {
            haptic();
            update({ playerEngine: "desuka" });
          }}
          className={`flex w-full items-center gap-3 px-4 py-3.5 text-left ${desuka ? "bg-surface2" : "bg-surface hover:bg-surface2"}`}
        >
          <Clapperboard size={22} className={desuka ? "text-brand" : "text-txt2"} />
          <span className="min-w-0 flex-1">
            <span className="block text-[15px] font-medium">Desuka MPV</span>
            <span className="mt-0.5 block text-xs leading-relaxed text-txt2">
              mpv-style player from the mpv-desuka pack: ModernX UI, Anime4K real-time shaders, OSD, keyboard shortcuts, pan &amp; scan, frame stepping and screenshots.
            </span>
          </span>
          {desuka && <span className="rounded-full bg-brand px-2.5 py-0.5 text-[11px] font-semibold text-bg">Active</span>}
        </button>
      </div>

      {/* ---------- desuka settings ---------- */}
      {desuka && (
        <>
          <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Desuka MPV — Anime4K Shaders</p>
          <div className="overflow-hidden rounded-2xl">
            {ANIME4K_MODES.map((m, i) => (
              <button
                key={m.v}
                onClick={() => {
                  haptic();
                  update({ dsShaderMode: m.v });
                }}
                className={`flex w-full items-center gap-3 px-4 py-3 text-left ${i === 0 ? "" : "border-t border-line"} ${
                  settings.dsShaderMode === m.v ? "bg-surface2" : "bg-surface hover:bg-surface2"
                } ${i === 0 ? "rounded-t-2xl" : ""} ${i === ANIME4K_MODES.length - 1 ? "rounded-b-2xl" : ""}`}
              >
                <span className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full border border-line text-xs font-semibold">
                  {m.v}
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block text-[15px] leading-snug">{m.label}</span>
                  <span className="mt-0.5 block text-[11px] leading-relaxed text-txt2">{m.desc}</span>
                </span>
                {settings.dsShaderMode === m.v && <span className="text-brand">✓</span>}
              </button>
            ))}
          </div>
          <p className="mt-2 px-1 text-xs leading-relaxed text-txt2">
            Real-time GPU upscale shaders from the Anime4K / mpv-desuka pack (keys 1-6 and 0 inside the player). Higher modes need a stronger GPU — start at Off on older devices.
          </p>

          <div className="mt-4 overflow-hidden rounded-2xl">
            <SettingsRow
              first
              title="Deband + noise"
              summary="De-Ring/Deband pass with static noise hooks (player keybind: b)"
              right={<Toggle checked={settings.dsDeband} onChange={(v) => update({ dsDeband: v })} label="Deband" />}
            />
            <SettingsRow
              title="Seek thumbnails"
              summary="Thumbfast-style video preview while scrubbing the seek bar"
              right={<Toggle checked={settings.dsThumbnail} onChange={(v) => update({ dsThumbnail: v })} label="Seek thumbnails" />}
            />
            <SettingsRow
              title="Watch later (resume)"
              summary="Reopen an episode exactly where you left it (mpv resume-playback)"
              right={<Toggle checked={settings.dsWatchLater} onChange={(v) => update({ dsWatchLater: v })} label="Watch later" />}
            />
            <SettingsRow
              title="Auto-hide cursor"
              summary="Hide the pointer after 1.5s while controls are idle (cursor-autohide)"
              right={<Toggle checked={settings.dsCursorAutohide} onChange={(v) => update({ dsCursorAutohide: v })} label="Auto-hide cursor" />}
            />
            <SettingsRow
              last
              title="Toast notifications"
              summary="ModernX-style on-screen toasts for shader modes, speed and volume"
              right={<Toggle checked={settings.dsToast} onChange={(v) => update({ dsToast: v })} label="Toasts" />}
            />
          </div>

          <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Desuka MPV — Interface</p>
          <div className="overflow-hidden rounded-2xl">
            <SettingsRow
              first
              title="OSD duration"
              summary="How long on-screen messages stay visible (mpv osd-duration)"
              right={
                <select
                  value={String(settings.dsOsdDuration)}
                  onChange={(e) => update({ dsOsdDuration: Number(e.target.value) })}
                  className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
                  aria-label="OSD duration"
                >
                  <option value="800">800 ms</option>
                  <option value="1500">1500 ms</option>
                  <option value="2500">2500 ms</option>
                  <option value="4000">4000 ms</option>
                </select>
              }
            />
            <SettingsRow
              title="Volume bar orientation"
              summary="modernx volume_bar_orientation"
              right={
                <select
                  value={settings.dsVolumeBar}
                  onChange={(e) => update({ dsVolumeBar: e.target.value as "vertical" | "horizontal" })}
                  className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
                  aria-label="Volume bar orientation"
                >
                  <option value="vertical">Vertical</option>
                  <option value="horizontal">Horizontal</option>
                </select>
              }
            />
            <SettingsRow
              title="Interface language"
              summary="modernx language (player labels)"
              right={
                <select
                  value={settings.dsUiLanguage}
                  onChange={(e) => update({ dsUiLanguage: e.target.value as "en" | "es" })}
                  className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
                  aria-label="Interface language"
                >
                  <option value="en">English</option>
                  <option value="es">Español</option>
                </select>
              }
            />
            <SettingsRow
              title="Compact mode"
              summary="compact_mode — slimmer control bar"
              right={<Toggle checked={settings.dsCompactMode} onChange={(v) => update({ dsCompactMode: v })} label="Compact mode" />}
            />
            <SettingsRow
              title="Shader button"
              summary="show_shader_button — quick Anime4K mode cycling in the control bar"
              right={<Toggle checked={settings.dsShowShaderButton} onChange={(v) => update({ dsShowShaderButton: v })} label="Shader button" />}
            />
            <SettingsRow
              title="Subtitle edit button"
              summary="show_subedit_button — quick subtitle delay, size and position editor"
              right={<Toggle checked={settings.dsShowSubEditButton} onChange={(v) => update({ dsShowSubEditButton: v })} label="Subtitle edit button" />}
            />
            <SettingsRow
              title="Info button"
              summary="info_button — video stats panel (resolution, decoder, drops)"
              right={<Toggle checked={settings.dsShowInfoButton} onChange={(v) => update({ dsShowInfoButton: v })} label="Info button" />}
            />
            <SettingsRow
              last
              title="Screenshot button"
              summary="screenshot_button — save the current frame as an image"
              right={<Toggle checked={settings.dsShowScreenshotButton} onChange={(v) => update({ dsShowScreenshotButton: v })} label="Screenshot button" />}
            />
          </div>

          <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Desuka MPV — Playback</p>
          <div className="overflow-hidden rounded-2xl">
            <SettingsRow
              first
              title="Initial volume"
              summary="mpv volume (0-100)"
              right={
                <select
                  value={String(settings.dsVolumeInit)}
                  onChange={(e) => update({ dsVolumeInit: Number(e.target.value) })}
                  className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
                  aria-label="Initial volume"
                >
                  {[0, 25, 50, 75, 100].map((v) => (
                    <option key={v} value={String(v)}>
                      {v}%
                    </option>
                  ))}
                </select>
              }
            />
            <SettingsRow
              title="Audio delay"
              summary="audio-delay — shift audio relative to video"
              right={
                <select
                  value={String(settings.dsAudioDelay)}
                  onChange={(e) => update({ dsAudioDelay: Number(e.target.value) })}
                  className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
                  aria-label="Audio delay"
                >
                  {[-0.5, -0.2, 0, 0.2, 0.5].map((v) => (
                    <option key={v} value={String(v)}>
                      {v === 0 ? "0.0s" : `${v > 0 ? "+" : ""}${v.toFixed(1)}s`}
                    </option>
                  ))}
                </select>
              }
            />
            <SettingsRow
              title="Subtitle scale"
              summary="sub-scale percent"
              right={
                <select
                  value={String(settings.dsSubScale)}
                  onChange={(e) => update({ dsSubScale: Number(e.target.value) })}
                  className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
                  aria-label="Subtitle scale"
                >
                  {[50, 75, 100, 125, 150, 200].map((v) => (
                    <option key={v} value={String(v)}>
                      {v}%
                    </option>
                  ))}
                </select>
              }
            />
            <SettingsRow
              last
              title="Subtitle position"
              summary="sub-pos percent from top"
              right={
                <select
                  value={String(settings.dsSubPos)}
                  onChange={(e) => update({ dsSubPos: Number(e.target.value) })}
                  className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
                  aria-label="Subtitle position"
                >
                  {[10, 30, 50, 70, 90, 100].map((v) => (
                    <option key={v} value={String(v)}>
                      {v}%
                    </option>
                  ))}
                </select>
              }
            />
          </div>
          <p className="mt-2 px-1 text-xs leading-relaxed text-txt2">
            Inside the player: Space play/pause · ←/→ seek 5s · ↑/↓ seek 60s · Ctrl+←/→ 5min · f fullscreen · m mute · s screenshot · j subtitles · a audio · z/Z subtitle delay · 1-6 Anime4K modes · 0 shaders off · b deband · , . frame step · +/- zoom.
          </p>
        </>
      )}

      {/* ---------- language & server ---------- */}
      <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Language &amp; Server</p>
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow
          first
          title="Default audio language"
          right={
            <select
              value={settings.audioLang}
              onChange={(e) => update({ audioLang: e.target.value })}
              className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
              aria-label="Default audio language"
            >
              <option value="sub">Sub (Japanese)</option>
              <option value="hardsub">Hardsub (Japanese)</option>
              <option value="dub">Dub (English)</option>
            </select>
          }
        />
        <SettingsRow
          last
          title="Default subtitle language"
          right={
            <select
              value={settings.subLang}
              onChange={(e) => update({ subLang: e.target.value })}
              className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
              aria-label="Default subtitle language"
            >
              <option value="english">English</option>
              <option value="japanese">Japanese</option>
              <option value="none">None</option>
            </select>
          }
        />
      </div>

      {/* ---------- gestures ---------- */}
      <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Gesture Controls</p>
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow
          first
          title="Volume/Brightness gestures"
          summary="Swipe up or down on player edges to adjust volume and screen brightness"
          right={<Toggle checked={settings.volBrightGestures} onChange={(v) => update({ volBrightGestures: v })} label="Volume brightness gestures" />}
        />
        <SettingsRow
          title="Fullscreen swipe gestures"
          summary="Swipe up on the player to enter fullscreen and swipe down to exit fullscreen"
          right={<Toggle checked={settings.fullscreenSwipe} onChange={(v) => update({ fullscreenSwipe: v })} label="Fullscreen swipe gestures" />}
        />
        <SettingsRow
          title="Hold gesture"
          summary="Press and hold the player screen to perform the selected action"
          right={<Toggle checked={settings.holdGesture} onChange={(v) => update({ holdGesture: v })} label="Hold gesture" />}
        />
        <SettingsRow
          title="Hold action"
          summary="Choose what happens while holding the video"
          right={
            <select
              value={settings.holdAction}
              onChange={(e) => update({ holdAction: e.target.value as "fast_forward" | "pause" })}
              className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
              aria-label="Hold action"
            >
              <option value="fast_forward">Fast forward</option>
              <option value="pause">Pause</option>
            </select>
          }
        />
        <SettingsRow
          title="Double tap to skip"
          summary="Double-tap the left or right side of the video to seek backward or forward"
          right={<Toggle checked={settings.doubleTapSkip} onChange={(v) => update({ doubleTapSkip: v })} label="Double tap to skip" />}
        />
        <SettingsRow
          last
          title="Show skip button"
          summary="Show an on-screen button to skip intro sequences when available"
          right={<Toggle checked={settings.showSkipButton} onChange={(v) => update({ showSkipButton: v })} label="Show skip button" />}
        />
      </div>

      {/* ---------- playback ---------- */}
      <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Playback</p>
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow
          first
          title="Auto Skip"
          summary="Automatically skip intro sequences when detected"
          right={<Toggle checked={settings.autoSkipIntro} onChange={(v) => update({ autoSkipIntro: v })} label="Auto skip" />}
        />
        <SettingsRow
          title="Auto Next"
          summary="Automatically play the next episode when one ends"
          right={<Toggle checked={settings.autoplayNext} onChange={(v) => update({ autoplayNext: v })} label="Auto next" />}
        />
        <SettingsRow
          last
          title="Pause watch history"
          summary="Don't record watched episodes in Watch History"
          right={<Toggle checked={settings.pauseHistory} onChange={(v) => update({ pauseHistory: v })} label="Pause history" />}
        />
      </div>

      {/* ---------- manga reader (Tachimanga page-curl parity) ---------- */}
      <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Manga Reader</p>
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow
          first
          title="Page turn style"
          summary="Page curl opens the native book reader with 3D curl physics; vertical scroll keeps the classic webtoon list"
          right={
            <select
              value={settings.mangaPageTurn}
              onChange={(e) => update({ mangaPageTurn: e.target.value as "curl" | "scroll" })}
              className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
              aria-label="Page turn style"
            >
              <option value="curl">Page curl (book)</option>
              <option value="scroll">Vertical scroll</option>
            </select>
          }
        />
        <SettingsRow
          title="Reading direction"
          summary="Right-to-left for Japanese manga (swipe toward the left edge of the page to advance); left-to-right for western comics"
          right={
            <select
              value={settings.mangaReadingDirection}
              onChange={(e) => update({ mangaReadingDirection: e.target.value as "rtl" | "ltr" })}
              className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
              aria-label="Reading direction"
            >
              <option value="rtl">Right to left</option>
              <option value="ltr">Left to right</option>
            </select>
          }
        />
        <SettingsRow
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
          last
          title="Tap zones"
          summary="Tap the left / right 30% of the screen to turn pages and the center to show the reader controls"
          right={<Toggle checked={settings.mangaTapZones} onChange={(v) => update({ mangaTapZones: v })} label="Tap zones" />}
        />
      </div>
      <p className="mt-2 px-1 text-xs leading-relaxed text-txt2">
        Inside the reader: pinch to zoom (1x–4x, double-tap 2.5x) · brightness slider · page scrubber · RTL/LTR toggle · auto-turn speed selector · landscape shows a two-page spread with center spine · pages beside the current one are preloaded so curling never flashes.
      </p>
    </div>
  );
}
