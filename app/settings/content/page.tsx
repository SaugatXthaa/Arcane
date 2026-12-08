"use client";

import { PageHeader, SettingsRow, Toggle } from "@/components/ui";
import { useSettings } from "@/lib/stores";

/** Settings › Content — spoiler + adult content preferences. */
export default function ContentSettingsPage() {
  const { settings, update } = useSettings();
  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title="Content settings" />
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow
          first
          title="Hide spoilers"
          summary="Hide episode titles and thumbnails until you've watched 80% of an episode."
          right={<Toggle checked={settings.hideSpoilers} onChange={(v) => update({ hideSpoilers: v })} label="Hide spoilers" />}
        />
        <SettingsRow
          last
          title="Adult (Ecchi)"
          summary="Show ecchi content, Hentai content"
          right={<Toggle checked={settings.adultEcchi} onChange={(v) => update({ adultEcchi: v })} label="Adult ecchi" />}
        />
      </div>
    </div>
  );
}
