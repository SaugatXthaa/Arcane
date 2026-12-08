"use client";

import { PageHeader } from "@/components/ui";
import { useSettings } from "@/lib/stores";
import { UI_LANGUAGES } from "@/lib/types";
import { tFor } from "@/lib/i18n";
import { haptic } from "@/lib/format";

/** Settings › Language — the seven interface languages (Re-Otaku set). */
export default function LanguageSettingsPage() {
  const { settings, update } = useSettings();
  const t = tFor(settings.language);
  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title={t("settings_language")} />
      <p className="mb-3 px-1 text-sm text-txt2">{t("settings_language_desc")}</p>
      <div className="overflow-hidden rounded-2xl">
        {UI_LANGUAGES.map((l, i) => (
          <button
            key={l.code}
            onClick={() => {
              haptic();
              update({ language: l.code });
            }}
            className={`flex w-full items-center justify-between px-4 py-3.5 text-left text-[15px] hover:bg-surface2 ${i === 0 ? "" : "border-t border-line"} ${settings.language === l.code ? "bg-surface2" : ""}`}
          >
            <span>
              <span className="font-medium">{l.native}</span>
              <span className="ml-2 text-xs text-txt2">{l.name}</span>
            </span>
            {settings.language === l.code && <span className="font-bold">✓</span>}
          </button>
        ))}
      </div>
    </div>
  );
}
