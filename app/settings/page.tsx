"use client";

import { useEffect, useState, useCallback } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import { ChevronRight, Search, X } from "lucide-react";
import { avatarBackground, avatarEmoji, tFor } from "@/lib/i18n";
import { SettingsRow, SectionLabel, Toggle, ConfirmDialog } from "@/components/ui";
import { useSettings, useUI } from "@/lib/stores";
import { resetAll, getHistory } from "@/lib/db";
import { haptic, dateAgoLabel } from "@/lib/format";
import type { HistoryEntry } from "@/lib/types";

const APPEARANCE_OPTIONS = [
  { value: "system", label: "System" },
  { value: "dark", label: "Dark" },
  { value: "light", label: "Light" },
] as const;

/** Searchable-settings index (YTKACE parity): every destination + its keywords. */
const SETTINGS_INDEX = [
  { label: "Import/Export list", path: "/settings/import-export", keywords: ["list", "anilist", "mal", "export", "import", "json"] },
  { label: "Backup & Restore", path: "/settings/backup", keywords: ["backup", "restore", "data", "copy"] },
  { label: "Connected apps", path: "/settings/connections", keywords: ["login", "google", "apple", "facebook", "anilist", "mal", "account", "token"] },
  { label: "Language", path: "/settings/language", keywords: ["language", "english", "espanol", "portugues", "deutsch", "langue", "lingua", "i18n"] },
  { label: "Network & DNS", path: "/settings/network", keywords: ["dns", "doh", "network", "anti-block", "1.1.1.1", "proxy"] },
  { label: "Navigation", path: "/settings/navigation", keywords: ["tabs", "bottom bar", "hide", "reorder", "navigation", "destinations"] },
  { label: "About", path: "/settings/about", keywords: ["about", "version", "app", "info", "credits"] },
  { label: "Experimental settings", path: "/settings/experimental", keywords: ["experimental", "labs", "beta"] },
  { label: "Appearance", path: "/settings", keywords: ["theme", "dark", "light", "oled", "appearance", "system"] },
  { label: "Check for Updates", path: "/settings", keywords: ["update", "ota", "version", "upgrade"] },
  { label: "Content settings", path: "/settings/content", keywords: ["adult", "ecchi", "18+", "spoilers", "content"] },
  { label: "Playback settings", path: "/settings/player", keywords: ["player", "engine", "mpv", "desuka", "default player", "speed", "quality", "audio", "server", "autoplay"] },
  { label: "Manga reader", path: "/settings/manga-reader", keywords: ["manga reader", "page curl", "page turn", "flip", "reading direction", "rtl", "tap zones", "volume paging", "e-ink", "auto turn"] },
  { label: "Notification settings", path: "/settings/notifications", keywords: ["notification", "new episodes", "announcements", "alerts"] },
  { label: "Subtitle settings", path: "/settings/subtitles", keywords: ["subtitle", "cc", "captions", "font", "size", "outline"] },
  { label: "Download settings", path: "/settings/downloads", keywords: ["download", "parallel", "wifi", "storage", "quality"] },
  { label: "Manga settings", path: "/settings/manga", keywords: ["manga", "manhwa", "sources", "extensions", "reader", "curl", "incognito", "webtoon"] },
  { label: "Haptics", path: "/settings", keywords: ["haptics", "vibration", "feedback"] },
  { label: "Clear data", path: "/settings", keywords: ["clear", "reset", "wipe", "delete data"] },
];

export default function SettingsHub() {
  const { settings, update, hydrated } = useSettings();
  const showToast = useUI((s) => s.showToast);
  const router = useRouter();
  const [clearOpen, setClearOpen] = useState(false);
  const [search, setSearch] = useState("");
  const t = tFor(settings.language);
  const [name, setName] = useState("");

  // YouTube "You" page data: history shelf
  const [history, setHistory] = useState<HistoryEntry[]>([]);

  useEffect(() => {
    setName(settings.loginName || settings.anilistUserName || settings.malUserName || "");
  }, [settings.loginName, settings.anilistUserName, settings.malUserName]);

  // YouTube "You" page data loader. Runs once settings are hydrated, again on
  // focus/visibility (coming back from the player updates the shelf), and
  // once more shortly after a cold open — the very first IndexedDB read after
  // a full page load can race the database open and come back empty.
  const loadYouData = useCallback(async () => {
    try {
      const h = await getHistory();
      setHistory(h);
    } catch {
      /* storage unavailable — the page still works without the shelf */
    }
  }, []);

  useEffect(() => {
    if (!hydrated) return;
    let cancelled = false;
    loadYouData().then(() => {
      // cold-open safety net: re-read once if the first pass saw nothing
      setTimeout(() => {
        if (cancelled) return;
        getHistory().then((h) => {
          if (!cancelled && h.length) setHistory((prev) => (prev.length === h.length ? prev : h));
        });
      }, 1200);
    });
    const onShow = () => {
      if (!cancelled) loadYouData();
    };
    window.addEventListener("focus", onShow);
    document.addEventListener("visibilitychange", onShow);
    return () => {
      cancelled = true;
      window.removeEventListener("focus", onShow);
      document.removeEventListener("visibilitychange", onShow);
    };
  }, [hydrated, loadYouData]);

  if (!hydrated) return <div className="py-16 text-center text-sm text-txt2">Loading…</div>;

  const providerLabel =
    settings.loginProvider === "google"
      ? "Google"
      : settings.loginProvider === "apple"
        ? "Apple"
        : settings.loginProvider === "facebook"
          ? "Facebook"
          : settings.anilistToken
            ? "AniList"
            : settings.malToken
              ? "MyAnimeList"
              : "";

  const appearanceLabel = APPEARANCE_OPTIONS.find((o) => o.value === settings.theme)?.label || "System";

  const cycleAppearance = () => {
    const order = ["system", "dark", "light"] as const;
    const next = order[(order.indexOf(settings.theme) + 1) % 3];
    update({ theme: next });
    showToast(`Appearance: ${APPEARANCE_OPTIONS.find((o) => o.value === next)?.label}`);
  };

  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <div className="md:hidden">
        <h1 className="px-1 pb-3 pt-2 text-2xl font-bold">{t("nav_you")}</h1>
      </div>
      <h1 className="mb-4 hidden text-2xl font-bold md:block">{t("nav_you")}</h1>

      {/* profile — make it yours */}
      <button onClick={() => router.push("/profile")} className="flex w-full items-center gap-4 rounded-2xl bg-surface p-4 text-left hover:bg-surface2">
        {settings.loginPicture || settings.anilistAvatar || settings.malAvatar ? (
          // eslint-disable-next-line @next/next/no-img-element
          <img
            src={settings.loginPicture || settings.anilistAvatar || settings.malAvatar}
            alt=""
            className="h-14 w-14 shrink-0 rounded-full object-cover"
            referrerPolicy="no-referrer"
          />
        ) : (
          <span
            className="flex h-14 w-14 items-center justify-center rounded-full text-2xl"
            style={{ background: avatarBackground(settings.profileAvatar) }}
          >
            {avatarEmoji(settings.profileAvatar)}
          </span>
        )}
        <div className="min-w-0 flex-1">
          <p className="truncate text-lg font-semibold">{settings.profileName || t("profile_guest")}</p>
          {name ? (
            <p className="truncate text-sm text-txt2">
              {providerLabel ? `Signed in with ${providerLabel}` : "Signed in"}
              {settings.loginEmail ? ` · ${settings.loginEmail}` : ""}
            </p>
          ) : (
            <p className="text-sm text-txt2">{t("profile_edit")}</p>
          )}
        </div>
        <ChevronRight size={18} className="shrink-0 text-txt2" />
      </button>

      {/* settings search — clearly separated from the profile card above:
          gap + outlined field + search icon (visible, not merged) */}
      <div className="mb-5 mt-3">
        <div className="flex items-center rounded-full border border-line bg-surface px-4">
          <Search size={16} className="mr-2 shrink-0 text-txt2" />
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search settings"
            className="w-full bg-transparent py-3 text-base outline-none placeholder:text-txt2"
            aria-label="Search settings"
          />
          {search && (
            <button type="button" onClick={() => setSearch("")} className="ml-2 rounded-full p-1 hover:bg-surface2" aria-label="Clear search">
              <X size={14} />
            </button>
          )}
        </div>
        {search.trim() && (
          <div className="mt-2 overflow-hidden rounded-2xl">
            {SETTINGS_INDEX.filter((s) => s.label.toLowerCase().includes(search.trim().toLowerCase()) || s.keywords.some((k) => k.includes(search.trim().toLowerCase()))).map((s, i, arr) => (
              <SettingsRow key={s.label} first={i === 0} last={i === arr.length - 1} title={s.label} onClick={() => { setSearch(""); router.push(s.path); }} />
            ))}
            {SETTINGS_INDEX.every((s) => !s.label.toLowerCase().includes(search.trim().toLowerCase()) && !s.keywords.some((k) => k.includes(search.trim().toLowerCase()))) && (
              <p className="px-4 py-3 text-sm text-txt2">No settings match &ldquo;{search.trim()}&rdquo;.</p>
            )}
          </div>
        )}
      </div>

      {/* History shelf — YouTube "You" page parity: horizontal thumbnails
          with EP badge + red watched progress, See-all chevron */}
      {history.length > 0 && (
        <section className="mt-5">
          <div className="mb-1 flex items-center justify-between">
            <h2 className="text-[17px] font-bold">History</h2>
            <Link
              href="/history"
              onClick={() => haptic()}
              className="flex items-center gap-0.5 text-sm text-txt2 hover:text-txt"
            >
              See all <ChevronRight size={18} />
            </Link>
          </div>
          <div className="no-scrollbar -mx-3 flex gap-3 overflow-x-auto px-3 pb-2 sm:mx-0 sm:px-0">
            {history.slice(0, 12).map((h) => (
              <button
                key={h.key}
                onClick={() => {
                  haptic();
                  router.push(`/watch?v=${h.mediaId}&ep=${h.ep}`);
                }}
                className="w-[150px] shrink-0 text-left sm:w-[168px]"
              >
                <div className="relative aspect-video w-full overflow-hidden rounded-xl bg-surface2">
                  {/* eslint-disable-next-line @next/next/no-img-element */}
                  <img src={h.cover} alt="" loading="lazy" className="absolute inset-0 h-full w-full object-cover" />
                  <span className="absolute bottom-1.5 right-1.5 rounded bg-black/80 px-1.5 py-0.5 text-[11px] font-medium text-white">EP {h.ep}</span>
                  <div className="absolute bottom-0 left-0 right-0 h-[3px] bg-white/25">
                    <div className="h-full bg-red-600" style={{ width: `${Math.min(100, (h.position / (h.duration || 1)) * 100)}%` }} />
                  </div>
                </div>
                <p className="mt-1.5 line-clamp-2 text-[13px] font-medium leading-snug">{h.title}</p>
                <p className="mt-0.5 text-[11px] text-txt2">{dateAgoLabel(h.watchedAt)}</p>
              </button>
            ))}
          </div>
        </section>
      )}

      {/* App section */}
      <SectionLabel>App</SectionLabel>
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow first title="Import/Export list" onClick={() => router.push("/settings/import-export")} />
        <SettingsRow title="Backup & Restore" onClick={() => router.push("/settings/backup")} />
        <SettingsRow title="Connected apps" onClick={() => router.push("/settings/connections")} />
        <SettingsRow title={t("settings_language")} onClick={() => router.push("/settings/language")} />
        <SettingsRow title={t("settings_network")} onClick={() => router.push("/settings/network")} />
        <SettingsRow title="Navigation" onClick={() => router.push("/settings/navigation")} />
        <SettingsRow title="About" onClick={() => router.push("/settings/about")} />
        <SettingsRow title="Experimental settings" onClick={() => router.push("/settings/experimental")} />
        <SettingsRow title="Appearance" right={<button onClick={cycleAppearance} className="rounded-full bg-surface2 px-3 py-1.5 text-sm font-medium">{appearanceLabel}</button>} />
        <SettingsRow
          last
          title="Check for Updates"
          onClick={() => showToast("You're up to date!")}
        />
      </div>

      {/* Preferences section */}
      <SectionLabel>Preferences</SectionLabel>
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow first title="Content settings" onClick={() => router.push("/settings/content")} />
        <SettingsRow title="Playback settings" onClick={() => router.push("/settings/player")} />
        <SettingsRow title="Manga reader" onClick={() => router.push("/settings/manga-reader")} />
        <SettingsRow title="Notification settings" onClick={() => router.push("/settings/notifications")} />
        <SettingsRow title="Subtitle settings" onClick={() => router.push("/settings/subtitles")} />
        <SettingsRow title="Download settings" onClick={() => router.push("/settings/downloads")} />
        <SettingsRow title="Haptics" right={<Toggle checked={settings.haptics} onChange={(v) => update({ haptics: v })} label="Haptics" />} />
        <SettingsRow last danger title="Clear data" onClick={() => setClearOpen(true)} />
      </div>

      <p className="mt-6 px-1 text-xs leading-relaxed text-txt2">
        ARCANE works fully without an account. Your lists, progress, and settings stay on this device unless you connect an external service
        like AniList or MyAnimeList.
      </p>

      <ConfirmDialog
        open={clearOpen}
        title="Clear data"
        body="You'll lose your anime list, watch history, search history, and cached files. Are you sure you want to start fresh?"
        confirmLabel="Clear"
        onCancel={() => setClearOpen(false)}
        onConfirm={async () => {
          await resetAll();
          setClearOpen(false);
          showToast("Whoosh! All data cleared.");
        }}
      />
    </div>
  );
}
