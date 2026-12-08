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
          summary="Choose what happens while holding the video — hold speed (ytkace), seek, or pause"
          right={
            <select
              value={settings.holdAction}
              onChange={(e) => update({ holdAction: e.target.value as "fast_forward" | "pause" | "seek" })}
              className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
              aria-label="Hold action"
            >
              <option value="fast_forward">Hold speed</option>
              <option value="pause">Pause</option>
              <option value="seek">Hold to seek</option>
            </select>
          }
        />
        {settings.holdAction === "fast_forward" && (
          <SettingsRow
            title="Hold speed"
            summary="Playback rate applied while holding"
            right={
              <select
                value={String(settings.holdSpeedRate)}
                onChange={(e) => update({ holdSpeedRate: Number(e.target.value) })}
                className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
                aria-label="Hold speed rate"
              >
                {[1.5, 2, 2.5, 3, 4].map((r) => (
                  <option key={r} value={r}>
                    {r}x
                  </option>
                ))}
              </select>
            }
          />
        )}
        {settings.holdAction === "seek" && (
          <SettingsRow
            title="Hold seek step"
            summary="Seconds skipped per tick while holding — left side rewinds, right side advances"
            right={
              <select
                value={String(settings.holdSeekSeconds)}
                onChange={(e) => update({ holdSeekSeconds: Number(e.target.value) })}
                className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
                aria-label="Hold seek seconds"
              >
                {[5, 10, 15, 30, 60].map((r) => (
                  <option key={r} value={r}>
                    {r}s
                  </option>
                ))}
              </select>
            }
          />
        )}
        <SettingsRow
          title="Double tap to skip"
          summary="Double-tap the left or right side of the video to seek backward or forward"
          right={<Toggle checked={settings.doubleTapSkip} onChange={(v) => update({ doubleTapSkip: v })} label="Double tap to skip" />}
        />
        {settings.doubleTapSkip && (
          <SettingsRow
            title="Double-tap seek amount"
            summary="Seconds skipped per double-tap (ytkace default 10s)"
            right={
              <select
                value={String(settings.doubleTapSeconds)}
                onChange={(e) => update({ doubleTapSeconds: Number(e.target.value) })}
                className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
                aria-label="Double tap seconds"
              >
                {[5, 10, 15, 30, 45, 60].map((r) => (
                  <option key={r} value={r}>
                    {r}s
                  </option>
                ))}
              </select>
            }
          />
        )}
        <SettingsRow
          title="Swipe to seek"
          summary="Drag horizontally across the video to scrub (ytkace 90s default range)"
          right={<Toggle checked={settings.swipeSeek} onChange={(v) => update({ swipeSeek: v })} label="Swipe to seek" />}
        />
        {settings.swipeSeek && (
          <SettingsRow
            title="Swipe seek range"
            summary="How many seconds a full-width swipe covers"
            right={
              <select
                value={String(settings.seekRange)}
                onChange={(e) => update({ seekRange: Number(e.target.value) })}
                className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
                aria-label="Swipe seek range"
              >
                <option value="30">30s</option>
                <option value="60">60s</option>
                <option value="90">90s</option>
                <option value="180">180s</option>
                <option value="300">300s</option>
                <option value="0">Whole video</option>
              </select>
            }
          />
        )}
        <SettingsRow
          title="Two-finger tap"
          summary="Tap with two fingers to play or pause (ytkace parity)"
          right={<Toggle checked={settings.twoFingerTap} onChange={(v) => update({ twoFingerTap: v })} label="Two finger tap" />}
        />
        <SettingsRow
          title="Edge gesture width"
          summary="How much of each screen edge the volume/brightness strips take"
          right={
            <select
              value={String(settings.edgeZone)}
              onChange={(e) => update({ edgeZone: Number(e.target.value) })}
              className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
              aria-label="Edge zone width"
            >
              <option value="0.1">10%</option>
              <option value="0.2">20%</option>
              <option value="0.3">30%</option>
              <option value="0.4">40%</option>
              <option value="0.5">50%</option>
            </select>
          }
        />
        <SettingsRow
          title="Show skip button"
          summary="Show an on-screen button to skip intro sequences when available"
          right={<Toggle checked={settings.showSkipButton} onChange={(v) => update({ showSkipButton: v })} label="Show skip button" />}
        />
        <SettingsRow
          last
          title="Auto Picture-in-Picture"
          summary="Leave ARCANE while a video plays and it keeps going in a floating window (PIP)"
          right={<Toggle checked={settings.autoPip} onChange={(v) => update({ autoPip: v })} label="Auto picture-in-picture" />}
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
    </div>
  );
}
