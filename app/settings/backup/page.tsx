"use client";

import { useRef, useState } from "react";
import { PageHeader, SettingsRow, Toggle } from "@/components/ui";
import { useSettings, useUI } from "@/lib/stores";
import { exportBackup, importBackup } from "@/lib/db";
import { downloadFile } from "@/lib/malxml";
import { haptic } from "@/lib/format";

/** Settings › Backup & Restore — local backup to device storage. */
export default function BackupPage() {
  const { settings, update } = useSettings();
  const showToast = useUI((s) => s.showToast);
  const [busy, setBusy] = useState(false);
  const fileRef = useRef<HTMLInputElement>(null);

  const doBackup = async () => {
    setBusy(true);
    try {
      const backup = await exportBackup();
      const when = Date.now();
      await update({ lastBackupAt: when });
      const d = new Date(when);
      downloadFile(JSON.stringify(backup, null, 2), `anime-backup-${d.toISOString().slice(0, 10)}.json`, "application/json");
      showToast("Backup saved to device storage");
    } catch {
      showToast("Backup failed");
    } finally {
      setBusy(false);
    }
  };

  const doRestore = async (file: File) => {
    setBusy(true);
    try {
      const text = await file.text();
      const res = await importBackup(JSON.parse(text));
      showToast(`Restored ${res.list} list entries and ${res.history} history items`);
    } catch {
      showToast("Restore failed — invalid backup file");
    } finally {
      setBusy(false);
    }
  };

  const lastLabel = settings.lastBackupAt
    ? new Date(settings.lastBackupAt).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" })
    : "Never";

  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title="Backup & Restore" />

      <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Backup</p>
      <div className="rounded-2xl bg-surface p-4">
        <p className="text-sm font-medium">
          Last backup: {lastLabel}
        </p>
        <p className="mt-1 text-xs leading-relaxed text-txt2">
          Backs up your anime list, watch progress, history, and app preferences to device storage.
        </p>
        <button
          onClick={doBackup}
          disabled={busy}
          className="mt-3 rounded-full bg-txt px-4 py-2 text-sm font-medium text-bg transition hover:opacity-90 disabled:opacity-50"
        >
          {busy ? "Working…" : "Back up now"}
        </button>
      </div>

      <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Backup settings</p>
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow
          first
          title="Frequency"
          summary="Runs in the background around 9:00 AM"
          right={
            <select
              value={settings.backupFrequency}
              onChange={(e) => update({ backupFrequency: e.target.value as typeof settings.backupFrequency })}
              className="rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
              aria-label="Backup frequency"
            >
              <option value="never">Never</option>
              <option value="daily">Daily</option>
              <option value="weekly">Weekly</option>
              <option value="monthly">Monthly</option>
            </select>
          }
        />
        <SettingsRow
          last
          title="Include Anime List"
          summary="Backs up your saved anime list (My List)"
          right={<Toggle checked={settings.backupIncludeList} onChange={(v) => update({ backupIncludeList: v })} label="Include Anime List" />}
        />
      </div>

      <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Restore</p>
      <div className="rounded-2xl bg-surface p-4">
        <p className="text-sm font-medium">Restore from backup</p>
        <p className="mt-1 text-xs leading-relaxed text-txt2">
          Restore your anime list, progress, and settings from a backup file. Your current data will be merged with the file contents.
        </p>
        <button
          onClick={() => {
            haptic();
            fileRef.current?.click();
          }}
          disabled={busy}
          className="mt-3 rounded-full bg-surface2 px-4 py-2 text-sm font-medium transition hover:bg-surface disabled:opacity-50"
        >
          {busy ? "Working…" : "Restore from backup"}
        </button>
        <input
          ref={fileRef}
          type="file"
          accept="application/json,.json"
          className="hidden"
          onChange={(e) => {
            const f = e.target.files?.[0];
            if (f) doRestore(f);
            e.target.value = "";
          }}
        />
      </div>
    </div>
  );
}
