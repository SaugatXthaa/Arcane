"use client";

import { PageHeader, SettingsRow, Toggle } from "@/components/ui";
import { useSettings } from "@/lib/stores";

/** Settings › Experimental — features that need extra resources or SDKs. */
export default function ExperimentalSettingsPage() {
  const { settings, update } = useSettings();
  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title="Experimental settings" />
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow
          first
          title="Ambient mode"
          summary="Adds a frosted effect and dynamic glow around media surfaces. May use more battery."
          right={<Toggle checked={settings.ambientMode} onChange={(v) => update({ ambientMode: v })} label="Ambient mode" />}
        />
        <SettingsRow
          title="Volume boost"
          summary="Swipe past maximum volume to boost playback up to 200%. Requires Volume/Brightness gestures. Loud audio may distort."
          right={<Toggle checked={settings.volumeBoost} onChange={(v) => update({ volumeBoost: v })} label="Volume boost" />}
        />
        <SettingsRow
          title="Discord Rich Presence"
          summary="Shows that you are using ARCANE on your Discord profile."
          summaryExtra="Unavailable until this build is configured with the official Discord Social SDK."
          right={<Toggle checked={settings.discordRpc} onChange={(v) => update({ discordRpc: v })} label="Discord Rich Presence" />}
        />
        <SettingsRow
          last
          title="Share watching details"
          summary="Also shares the anime, episode, artwork, playback state and timing with connected services."
          right={<Toggle checked={settings.shareWatching} onChange={(v) => update({ shareWatching: v })} label="Share watching details" />}
        />
      </div>
    </div>
  );
}
