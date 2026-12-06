"use client";

import { useEffect, useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import { ChevronRight, Pencil } from "lucide-react";
import { PageHeader, PillButton } from "@/components/ui";
import { useSettings, useUI } from "@/lib/stores";
import { AVATAR_SET, avatarBackground, avatarEmoji, tFor } from "@/lib/i18n";
import { haptic } from "@/lib/format";

/**
 * Profile — "Make it yours": name, avatar (48 built-ins), preferences and the
 * optional AniList connection that syncs watch tracking.
 */
export default function ProfilePage() {
  const { settings, update, hydrated } = useSettings();
  const t = useMemo(() => tFor(settings.language), [settings.language]);
  const showToast = useUI((s) => s.showToast);
  const router = useRouter();
  const [name, setName] = useState(settings.profileName);
  const [dirty, setDirty] = useState(false);

  useEffect(() => {
    setName(settings.profileName);
  }, [settings.profileName]);

  if (!hydrated) return <div className="py-16 text-center text-sm text-txt2">Loading…</div>;

  const connected = !!(settings.anilistToken || settings.malToken);
  const connectedName = settings.anilistUserName || settings.malUserName || "";

  const save = async () => {
    await update({ profileName: name.trim() || t("profile_guest") });
    setDirty(false);
    showToast(t("profile_save"));
  };

  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title={t("profile_title")} />

      {/* identity card */}
      <div className="flex items-center gap-4 rounded-2xl bg-surface p-4">
        <span
          className="flex h-14 w-14 shrink-0 items-center justify-center rounded-full text-2xl"
          style={{ background: avatarBackground(settings.profileAvatar) }}
          aria-label={t("profile_avatar")}
        >
          {avatarEmoji(settings.profileAvatar)}
        </span>
        <div className="min-w-0 flex-1">
          <p className="truncate text-[17px] font-semibold">{settings.profileName || t("profile_guest")}</p>
          <p className="text-xs text-txt2">
            {connected ? `${t("profile_connected")}: ${connectedName}` : t("profile_guest")}
          </p>
        </div>
        <Link href="/settings/connections" className="shrink-0 rounded-full bg-bg px-3.5 py-2 text-[13px] font-medium">
          {connected ? connectedName ? t("profile_connected") : "" : t("profile_anilist")}
        </Link>
      </div>

      {/* name */}
      <div className="mt-4 rounded-2xl bg-surface p-4">
        <p className="mb-2 flex items-center gap-1.5 text-[13px] font-medium"><Pencil size={14} /> {t("profile_name")}</p>
        <div className="flex gap-2">
          <input
            value={name}
            onChange={(e) => {
              setName(e.target.value);
              setDirty(true);
            }}
            placeholder={t("profile_guest")}
            className="h-10 flex-1 rounded-full border border-line bg-bg px-4 text-sm outline-none"
          />
          <button
            onClick={save}
            disabled={!dirty}
            className="rounded-full bg-txt px-5 text-sm font-semibold text-bg disabled:opacity-50"
          >
            {t("profile_save")}
          </button>
        </div>
      </div>

      {/* avatar picker — 48 built-ins */}
      <div className="mt-4 rounded-2xl bg-surface p-4">
        <p className="mb-3 text-[13px] font-medium">{t("profile_avatar")}</p>
        <div className="grid grid-cols-8 gap-2">
          {AVATAR_SET.map((a) => (
            <button
              key={a}
              onClick={() => {
                haptic();
                update({ profileAvatar: a });
                showToast(t("profile_avatar"));
              }}
              className={`flex aspect-square items-center justify-center rounded-full text-xl transition-transform hover:scale-110 ${settings.profileAvatar === a ? "ring-2 ring-txt ring-offset-2 ring-offset-surface" : ""}`}
              style={{ background: avatarBackground(a) }}
              aria-label={`avatar ${a}`}
            >
              {avatarEmoji(a)}
            </button>
          ))}
        </div>
      </div>

      {/* preferences summary */}
      <div className="mt-4 overflow-hidden rounded-2xl">
        <Link href="/settings/language" className="flex items-center justify-between border-b border-line bg-surface px-4 py-3.5 text-[15px] hover:bg-surface2">
          {t("settings_language")} <ChevronRight size={16} className="text-txt2" />
        </Link>
        <Link href="/settings" className="flex items-center justify-between bg-surface px-4 py-3.5 text-[15px] hover:bg-surface2">
          {t("settings_title")} <ChevronRight size={16} className="text-txt2" />
        </Link>
      </div>

      {/* AniList connect callout (Re-Otaku parity) */}
      {!connected && (
        <div className="mt-4 rounded-2xl bg-surface p-4">
          <p className="text-[15px] font-semibold">{t("profile_anilist")}</p>
          <p className="mt-1 text-[13px] leading-relaxed text-txt2">{t("profile_anilist_desc")}</p>
          <PillButton primary className="mt-3 w-full" onClick={() => router.push("/settings/connections")}>
            {t("profile_anilist")}
          </PillButton>
        </div>
      )}
    </div>
  );
}
