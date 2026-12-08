"use client";

/**
 * Manga settings — manga/manhwa-only settings (opened from the gear on the
 * manga tab). Extensions manager (source catalog), reader, downloads,
 * incognito + stats, all Yomou-parity.
 */

import { useEffect, useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import { ArrowLeft, Check, Pin, Search, X } from "lucide-react";
import { PageHeader, SettingsRow, SectionLabel, Toggle } from "@/components/ui";
import { useSettings, useUI } from "@/lib/stores";
import { fetchCatalog, sourceHealth, MANGA_LANGS, type MangaSourceRow } from "@/lib/manga/client";
import { haptic } from "@/lib/format";

export default function MangaSettingsPage() {
  const { settings, update } = useSettings();
  const router = useRouter();
  const [catalog, setCatalog] = useState<MangaSourceRow[]>([]);
  const [q, setQ] = useState("");
  const [lang, setLang] = useState(settings.mangaLangFilter || "all");
  const [health, setHealth] = useState<Record<string, boolean | "pending">>({});
  const adult = settings.adultEcchi;

  useEffect(() => {
    fetchCatalog(adult).then(setCatalog).catch(() => setCatalog([]));
  }, [adult]);

  const installed = new Set(settings.mangaSourcesInstalled || []);
  const pinned = new Set(settings.mangaSourcesPinned || []);
  const disabled = new Set(settings.mangaSourcesDisabled || []);

  const filtered = useMemo(() => {
    const needle = q.trim().toLowerCase();
    return catalog.filter((s) => {
      if (!adult && s.nsfw) return false;
      if (lang !== "all" && !(s.lang === lang || (lang === "en" && s.lang.startsWith("en")))) return false;
      if (needle && !s.name.toLowerCase().includes(needle) && !s.base.toLowerCase().includes(needle) && !s.language.toLowerCase().includes(needle)) return false;
      return true;
    });
  }, [catalog, q, lang, adult]);

  const stateLabel = (s: MangaSourceRow): string => {
    if (disabled.has(s.id)) return "disabled";
    if (installed.size === 0 || installed.has(s.id)) return "enabled";
    return "not installed";
  };

  const toggleInstalled = (id: string) => {
    haptic();
    const next = new Set(settings.mangaSourcesInstalled || []);
    if (next.has(id)) next.delete(id);
    else next.add(id);
    update({ mangaSourcesInstalled: Array.from(next) });
  };

  const togglePin = (id: string) => {
    haptic();
    const next = new Set(settings.mangaSourcesPinned || []);
    if (next.has(id)) next.delete(id);
    else next.add(id);
    update({ mangaSourcesPinned: Array.from(next) });
  };

  const toggleDisabled = (id: string) => {
    haptic();
    const next = new Set(settings.mangaSourcesDisabled || []);
    if (next.has(id)) next.delete(id);
    else next.add(id);
    update({ mangaSourcesDisabled: Array.from(next) });
  };

  const checkHealth = async (id: string) => {
    setHealth((h) => ({ ...h, [id]: "pending" }));
    const r = await sourceHealth(id, adult);
    setHealth((h) => ({ ...h, [id]: r.ok }));
  };

  return (
    <div className="mx-auto max-w-[760px] px-3 pb-10 sm:px-4">
      <button onClick={() => router.back()} className="mb-1 flex items-center gap-1.5 rounded-full py-2 pr-3 text-sm text-txt2 hover:text-txt">
        <ArrowLeft size={16} /> Back
      </button>
      <PageHeader title="Manga settings" />

      {/* reader */}
      <SectionLabel>Reader</SectionLabel>
      <div className="overflow-hidden rounded-2xl">
        <div className="border-b border-line bg-surface px-4 py-3.5">
          <p className="text-[15px]">Default reader</p>
          <p className="mt-0.5 text-xs text-txt2">3D page curl is the ARCANE default; the classic reader is the secondary</p>
          <div className="mt-2 flex flex-wrap gap-1.5">
            {([
              { v: "curl", l: "3D page curl" },
              { v: "paged", l: "Paged (LTR/RTL)" },
              { v: "scroll", l: "Vertical scroll" },
              { v: "webtoon", l: "Webtoon strip" },
            ] as const).map((o) => (
              <button
                key={o.v}
                onClick={() => update({ mangaPageTurn: o.v })}
                className={`rounded-full px-3.5 py-1.5 text-[12px] font-medium ${settings.mangaPageTurn === o.v ? "bg-txt text-bg" : "bg-surface2"}`}
              >
                {o.l}
              </button>
            ))}
          </div>
        </div>
        <div className="border-b border-line bg-surface px-4 py-3.5">
          <p className="text-[15px]">Reading direction</p>
          <div className="mt-2 flex gap-1.5">
            {([
              { v: "rtl", l: "Right-to-left (Japanese)" },
              { v: "ltr", l: "Left-to-right (Western)" },
            ] as const).map((o) => (
              <button
                key={o.v}
                onClick={() => update({ mangaReadingDirection: o.v })}
                className={`rounded-full px-3.5 py-1.5 text-[12px] font-medium ${settings.mangaReadingDirection === o.v ? "bg-txt text-bg" : "bg-surface2"}`}
              >
                {o.l}
              </button>
            ))}
          </div>
        </div>
        <SettingsRow title="Tap zones turn pages" right={<Toggle checked={settings.mangaTapZones} onChange={(v) => update({ mangaTapZones: v })} label="Tap zones" />} />
        <SettingsRow title="Volume keys turn pages" right={<Toggle checked={settings.mangaVolumeTurn} onChange={(v) => update({ mangaVolumeTurn: v })} label="Volume paging" />} />
        <SettingsRow title="E-ink mode (grayscale, no animations)" right={<Toggle checked={settings.mangaEInk} onChange={(v) => update({ mangaEInk: v })} label="E-ink" />} last />
      </div>

      {/* extensions — source catalog */}
      <SectionLabel>Extensions ({filtered.length} sources)</SectionLabel>
      <div className="rounded-2xl bg-surface p-3">
        <div className="mb-2 flex h-9 items-center gap-2 rounded-full border border-line px-3">
          <Search size={15} className="text-txt2" />
          <input
            value={q}
            onChange={(e) => setQ(e.target.value)}
            placeholder="Search sources by name, site or language"
            className="h-full w-full bg-transparent text-sm outline-none"
          />
        </div>
        <div className="no-scrollbar mb-2 flex gap-1.5 overflow-x-auto pb-1">
          {MANGA_LANGS.slice(0, 12).map((l) => (
            <button
              key={l.code}
              onClick={() => {
                setLang(l.code);
                update({ mangaLangFilter: l.code });
              }}
              className={`shrink-0 rounded-full px-3 py-1 text-[12px] font-medium ${lang === l.code ? "bg-txt text-bg" : "bg-surface2"}`}
            >
              {l.label}
            </button>
          ))}
        </div>
        <p className="mb-2 text-[11px] leading-relaxed text-txt2">
          Pin a source to float it on the manga tab. Disable hides it everywhere. Health dots test the source live (Cloudflare-protected sources show a challenge you solve once).
        </p>
        <div className="max-h-[420px] overflow-y-auto rounded-xl">
          {filtered.slice(0, 400).map((s, i, arr) => {
            const st = stateLabel(s);
            const dot = health[s.id];
            return (
              <div key={s.id} className={`flex items-center gap-2 border-b border-line px-2 py-2 ${i === arr.length - 1 ? "border-b-0" : ""}`}>
                {/* eslint-disable-next-line @next/next/no-img-element */}
                {s.icon ? <img src={s.icon} alt="" className="h-7 w-7 shrink-0 rounded-md" referrerPolicy="no-referrer" /> : <span className="h-7 w-7 shrink-0 rounded-md bg-surface2" />}
                <div className="min-w-0 flex-1">
                  <p className="truncate text-[13px] font-medium">
                    {s.name}
                    {s.nsfw && <span className="ml-1.5 rounded bg-red-950 px-1 text-[9px] font-bold text-red-300">18+</span>}
                  </p>
                  <p className="truncate text-[11px] text-txt2">
                    {s.language} · {s.engine}
                    {dot === "pending" ? " · testing…" : dot === true ? " · healthy" : dot === false ? " · unreachable" : ""}
                  </p>
                </div>
                <button
                  onClick={() => checkHealth(s.id)}
                  className={`h-2.5 w-2.5 shrink-0 rounded-full ${dot === true ? "bg-emerald-500" : dot === false ? "bg-red-500" : dot === "pending" ? "animate-pulse bg-amber-400" : "bg-txt/20"}`}
                  aria-label="Test source"
                  title="Test this source"
                />
                <button
                  onClick={() => togglePin(s.id)}
                  className={`shrink-0 rounded-full p-1.5 ${pinned.has(s.id) ? "bg-brand/15 text-brand" : "text-txt2 hover:bg-surface2"}`}
                  aria-label="Pin source"
                >
                  <Pin size={15} />
                </button>
                <button
                  onClick={() => toggleDisabled(s.id)}
                  className={`shrink-0 rounded-full p-1.5 ${disabled.has(s.id) ? "bg-red-950/40 text-red-300" : "text-txt2 hover:bg-surface2"}`}
                  aria-label="Enable or disable source"
                >
                  {disabled.has(s.id) ? <X size={15} /> : <Check size={15} />}
                </button>
                <button
                  onClick={() => toggleInstalled(s.id)}
                  className={`shrink-0 rounded-full px-2.5 py-1 text-[11px] font-semibold ${st === "enabled" ? "bg-surface2" : "bg-brand text-bg"}`}
                >
                  {st === "enabled" ? "Added" : "Add"}
                </button>
              </div>
            );
          })}
          {filtered.length === 0 && <p className="px-2 py-6 text-center text-sm text-txt2">No sources match.</p>}
        </div>
      </div>

      {/* downloads */}
      <SectionLabel>Manga downloads</SectionLabel>
      <div className="overflow-hidden rounded-2xl">
        <div className="border-b border-line bg-surface px-4 py-3.5">
          <p className="text-[15px]">Parallel chapter downloads</p>
          <div className="mt-2 flex gap-1.5">
            {[1, 2, 3, 4, 6].map((n) => (
              <button
                key={n}
                onClick={() => update({ mangaDownloadParallel: n })}
                className={`h-8 w-8 rounded-full text-[13px] font-semibold ${settings.mangaDownloadParallel === n ? "bg-txt text-bg" : "bg-surface2"}`}
              >
                {n}
              </button>
            ))}
          </div>
        </div>
        <SettingsRow
          last
          title="Offline page storage"
          right={
            <button
              onClick={() => update({ mangaDownloadQuality: settings.mangaDownloadQuality === "original" ? "compressed" : "original" })}
              className="rounded-full bg-surface2 px-3 py-1.5 text-sm font-medium"
            >
              {settings.mangaDownloadQuality === "original" ? "Original" : "Compressed"}
            </button>
          }
        />
      </div>

      {/* privacy */}
      <SectionLabel>Privacy</SectionLabel>
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow
          first
          last
          title="Incognito mode (read without history)"
          right={<Toggle checked={settings.mangaIncognito} onChange={(v) => update({ mangaIncognito: v })} label="Incognito" />}
        />
      </div>

      <p className="mt-6 px-1 text-xs leading-relaxed text-txt2">
        Sources come from the ARCANE extensions catalog (keiyoushi/Yomou-compatible). Multi-source search runs one query across every enabled source; missing titles fall back to the Alternatives pass.
      </p>
      
    </div>
  );
}
