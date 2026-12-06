"use client";

import { PageHeader, SettingsRow, Toggle } from "@/components/ui";
import { useSettings } from "@/lib/stores";

/** Settings › Notifications — what the app notifies you about. */
export default function NotificationSettingsPage() {
  const { settings, update } = useSettings();
  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title="Notification settings" />
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow
          first
          title="Announcements"
          summary="Important updates and messages about the app"
          right={<Toggle checked={settings.notifAnnouncements} onChange={(v) => update({ notifAnnouncements: v })} label="Announcements" />}
        />
        <SettingsRow
          title="New episodes"
          summary="Alerts when anime in your list release a new episode"
          right={<Toggle checked={settings.notifNewEpisodes} onChange={(v) => update({ notifNewEpisodes: v })} label="New episodes" />}
        />
        <SettingsRow
          last
          title="App updates"
          summary="Alerts when a new version of ARCANE is released"
          right={<Toggle checked={settings.notifAppUpdates} onChange={(v) => update({ notifAppUpdates: v })} label="App updates" />}
        />
      </div>
    </div>
  );
}
