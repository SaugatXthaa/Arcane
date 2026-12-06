"use client";

import { useState } from "react";
import { PageHeader, SettingsRow, Toggle } from "@/components/ui";
import { useSettings, useUI } from "@/lib/stores";
import { exportMalXml, downloadFile } from "@/lib/malxml";
import { pullAniList, pullMalList } from "@/lib/sync";
import { exportBackup } from "@/lib/db";
import { haptic } from "@/lib/format";
import type { ListStatusAlias } from "@/lib/oauth";

const STATUSES: { id: ListStatusAlias; label: string }[] = [
  { id: "watching", label: "Watching" },
  { id: "plan", label: "Plan to watch" },
  { id: "completed", label: "Completed" },
  { id: "on_hold", label: "On hold" },
  { id: "dropped", label: "Dropped" },
  { id: "rewatching", label: "Rewatching" },
];

/** Settings › Import/Export list — MAL-compatible XML + JSON + provider pull. */
export default function ImportExportPage() {
  const { settings, update } = useSettings();
  const showToast = useUI((s) => s.showToast);
  const [mode, setMode] = useState<"import" | "export">("import");
  const [provider, setProvider] = useState<"AL" | "MAL">("AL");
  const [username, setUsername] = useState("");
  const [clean, setClean] = useState(false);
  const [filters, setFilters] = useState<Record<ListStatusAlias, boolean>>({
    watching: true,
    plan: true,
    completed: true,
    on_hold: true,
    dropped: true,
    rewatching: true,
  });
  const [busy, setBusy] = useState(false);

  const doImport = async () => {
    setBusy(true);
    try {
      let res;
      if (provider === "AL") res = await pullAniList(settings);
      else res = await pullMalList(settings);
      showToast(`Imported ${res.pulled} entries (${res.added} new, ${res.updated} updated)`);
      if (username.trim()) update({ profileName: username.trim() });
    } catch (e) {
      showToast(e instanceof Error ? e.message : "Import failed — connect the service first");
    } finally {
      setBusy(false);
    }
  };

  const doExportXml = async () => {
    const xml = await exportMalXml(settings.profileName || "ARCANE User");
    downloadFile(xml, `${settings.profileName || "animelist"}.xml`, "application/xml");
    showToast("Exported MAL-compatible XML");
  };

  const doExportJson = async () => {
    const backup = await exportBackup();
    downloadFile(JSON.stringify(backup, null, 2), `${settings.profileName || "anime"}-backup.json`, "application/json");
    showToast("Exported JSON backup");
  };

  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title="Import/Export list" />

      <div className="mb-4 flex rounded-full bg-surface p-1">
        {(["import", "export"] as const).map((m) => (
          <button
            key={m}
            onClick={() => {
              haptic();
              setMode(m);
            }}
            className={`flex-1 rounded-full py-2 text-sm font-medium capitalize ${mode === m ? "bg-txt text-bg" : "text-txt2"}`}
          >
            {m}
          </button>
        ))}
      </div>

      {mode === "import" ? (
        <>
          <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Username</p>
          <div className="flex items-center gap-2">
            <div className="flex rounded-full bg-surface p-1">
              {(["AL", "MAL"] as const).map((p) => (
                <button
                  key={p}
                  onClick={() => setProvider(p)}
                  className={`rounded-full px-4 py-1.5 text-sm font-medium ${provider === p ? "bg-txt text-bg" : "text-txt2"}`}
                >
                  {p}
                </button>
              ))}
            </div>
            <input
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              placeholder={provider === "AL" ? "AniList username" : "MyAnimeList username"}
              className="h-11 flex-1 rounded-xl border border-line bg-surface px-4 text-sm outline-none focus:border-txt"
            />
          </div>

          <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Options</p>
          <div className="overflow-hidden rounded-2xl">
            <SettingsRow
              first
              last
              title="Clean import"
              summary="Delete your existing anime list before import; otherwise items will merge seamlessly."
              right={<Toggle checked={clean} onChange={setClean} label="Clean import" />}
            />
          </div>

          <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Status filter</p>
          <div className="overflow-hidden rounded-2xl">
            {STATUSES.map((s, i) => (
              <SettingsRow
                key={s.id}
                first={i === 0}
                last={i === STATUSES.length - 1}
                title={s.label}
                right={<Toggle checked={filters[s.id]} onChange={(v) => setFilters((f) => ({ ...f, [s.id]: v }))} label={s.label} />}
              />
            ))}
          </div>

          <div className="mt-5">
            <button
              onClick={doImport}
              disabled={busy}
              className="w-full !rounded-full bg-txt px-4 py-2 text-sm font-medium text-bg transition hover:opacity-90 !py-3 disabled:opacity-50"
            >
              {busy ? "Importing…" : "Import List"}
            </button>
            <p className="mt-3 px-1 text-xs leading-relaxed text-txt2">
              Unmapped anime fields will be skipped automatically. This process safely syncs in the background but may take a moment.
            </p>
          </div>
        </>
      ) : (
        <>
          <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Export format</p>
          <div className="overflow-hidden rounded-2xl">
            <SettingsRow
              first
              title="MAL-compatible XML"
              summary="animetitle XML that MyAnimeList can import directly."
              onClick={doExportXml}
            />
            <SettingsRow
              last
              title="JSON backup"
              summary="Full local backup: list, history, progress and settings."
              onClick={doExportJson}
            />
          </div>
          <p className="mt-3 px-1 text-xs leading-relaxed text-txt2">
            Exports download straight to your device. Re-import them any time from Backup &amp; Restore.
          </p>
        </>
      )}
    </div>
  );
}
