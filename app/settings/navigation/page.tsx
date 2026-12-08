"use client";

/**
 * Settings → Navigation — YTKACE tab parity: hide and reorder the bottom
 * destinations. Each tab has a visibility toggle plus up/down ordering; the
 * arrangement persists in settings.navTabs (ordered hrefs; "You" always
 * stays available so settings are never unreachable).
 */

import { useState } from "react";
import { ArrowDown, ArrowUp, Eye, EyeOff } from "lucide-react";
import { SettingsRow } from "@/components/ui";
import { useSettings, useUI } from "@/lib/stores";
import { haptic } from "@/lib/format";

const TABS = [
  { href: "/", label: "Home" },
  { href: "/manga", label: "Manga" },
  { href: "/schedule", label: "Schedule" },
  { href: "/my-list", label: "My List" },
  { href: "/downloads", label: "Downloads" },
  { href: "/settings", label: "You" },
];

export default function NavigationSettings() {
  const { settings, update, hydrated } = useSettings();
  const showToast = useUI((s) => s.showToast);
  const [, force] = useState(0);

  if (!hydrated) return <div className="py-16 text-center text-sm text-txt2">Loading…</div>;

  const current: string[] = settings.navTabs.length ? settings.navTabs : TABS.map((x) => x.href);

  const persist = (next: string[]) => {
    // "You" can be moved but never removed — settings stay reachable
    const safe = next.includes("/settings") ? next : [...next, "/settings"];
    update({ navTabs: safe });
    force((n) => n + 1);
  };

  const toggle = (href: string) => {
    haptic();
    if (href === "/settings") {
      showToast("You tab always stays on");
      return;
    }
    if (current.includes(href)) persist(current.filter((h) => h !== href));
    else persist([...current, href]);
  };

  const move = (href: string, dir: -1 | 1) => {
    haptic();
    const idx = current.indexOf(href);
    const to = idx + dir;
    if (idx < 0 || to < 0 || to >= current.length) return;
    const next = [...current];
    [next[idx], next[to]] = [next[to], next[idx]];
    persist(next);
  };

  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <h1 className="px-1 pb-3 pt-2 text-2xl font-bold">Navigation</h1>
      <p className="mb-4 px-1 text-sm text-txt2">Choose which destinations appear in the bottom bar and in which order — same as the YTKACE tab manager.</p>
      <div className="overflow-hidden rounded-2xl">
        {TABS.map((tb, i) => {
          const on = current.includes(tb.href);
          return (
            <SettingsRow
              key={tb.href}
              first={i === 0}
              last={i === TABS.length - 1}
              title={tb.label}
              right={
                <span className="flex items-center gap-1">
                  <button
                    onClick={() => move(tb.href, -1)}
                    disabled={!on || current.indexOf(tb.href) === 0}
                    className="rounded-full p-1.5 text-txt2 hover:bg-surface2 disabled:opacity-30"
                    aria-label={`Move ${tb.label} up`}
                  >
                    <ArrowUp size={16} />
                  </button>
                  <button
                    onClick={() => move(tb.href, 1)}
                    disabled={!on || current.indexOf(tb.href) === current.length - 1}
                    className="rounded-full p-1.5 text-txt2 hover:bg-surface2 disabled:opacity-30"
                    aria-label={`Move ${tb.label} down`}
                  >
                    <ArrowDown size={16} />
                  </button>
                  <button
                    onClick={() => toggle(tb.href)}
                    className={`rounded-full p-1.5 ${on ? "text-brand" : "text-txt2"} hover:bg-surface2`}
                    aria-label={`${on ? "Hide" : "Show"} ${tb.label}`}
                  >
                    {on ? <Eye size={16} /> : <EyeOff size={16} />}
                  </button>
                </span>
              }
            />
          );
        })}
      </div>
    </div>
  );
}
