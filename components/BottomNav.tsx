"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { CalendarDays, Download, House, ListVideo, BookOpen, UserRound } from "lucide-react";
import { haptic } from "@/lib/format";
import { useSettings } from "@/lib/stores";
import { tFor } from "@/lib/i18n";

/**
 * Floating glass capsule tab bar (YTKACE Liquid-Glass parity): detached from
 * the screen edge, translucent blur, the selected tab gets a tinted lens pill
 * behind its icon, and the whole bar shrinks softly while scrolling.
 * Tabs: Home · Manga · Schedule · My List · Downloads · You.
 */
const TABS = [
  { href: "/", label: "nav_home", icon: House },
  { href: "/manga", label: "nav_manga", icon: BookOpen },
  { href: "/schedule", label: "nav_schedule", icon: CalendarDays },
  { href: "/my-list", label: "nav_mylist", icon: ListVideo },
  { href: "/downloads", label: "nav_downloads", icon: Download },
  { href: "/settings", label: "nav_you", icon: UserRound },
];

export default function BottomNav() {
  const pathname = usePathname();
  const lang = useSettings((s) => s.settings.language);
  const navTabs = useSettings((s) => s.settings.navTabs);
  const t = tFor(lang);
  const [hidden, setHidden] = useState(false);
  const lastY = useRef(0);

  // shrink + sink the capsule while scrolling down (spring-like ease), bring
  // it right back on the first upward movement — same behavior as the glass
  // tab bar shrink-on-scroll
  useEffect(() => {
    const onScroll = () => {
      const y = window.scrollY;
      const down = y - lastY.current > 6;
      const up = lastY.current - y > 4;
      if (down && y > 120) setHidden(true);
      else if (up) setHidden(false);
      lastY.current = y;
    };
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  }, []);

  const isActive = (href: string) => (href === "/" ? pathname === "/" : pathname?.startsWith(href));

  // YTKACE tab parity: the user can hide + reorder destinations in Settings →
  // Navigation (settings.navTabs = ordered hrefs; empty = default order)
  const visible = navTabs.length ? navTabs.map((href) => TABS.find((tb) => tb.href === href)).filter(Boolean) as typeof TABS : TABS;

  return (
    <nav className="fixed inset-x-0 bottom-0 z-40 md:hidden" aria-label="Primary">
      <div
        className={`glass-nav mx-auto mb-3 flex w-[min(96vw,560px)] justify-between gap-0 px-2 py-1.5 transition-transform duration-300 ease-out ${
          hidden ? "translate-y-[140%]" : "translate-y-0"
        }`}
      >
        {visible.map((tb) => {
          const active = isActive(tb.href);
          const Icon = tb.icon;
          return (
            <Link
              key={tb.href}
              href={tb.href}
              onClick={() => haptic()}
              className="relative flex min-w-0 flex-1 flex-col items-center gap-0.5 rounded-[18px] px-1 pb-1 pt-2"
              aria-current={active ? "page" : undefined}
            >
              {active && <span className="lens absolute inset-x-1 top-0 bottom-0 rounded-[18px]" aria-hidden />}
              <span className="relative z-10 flex flex-col items-center gap-0.5">
                <Icon size={21} strokeWidth={active ? 2.5 : 2} className={active ? "text-brand" : "text-white/80"} />
                <span className={`text-[10px] leading-none ${active ? "font-semibold text-brand" : "text-white/70"}`}>{t(tb.label)}</span>
              </span>
            </Link>
          );
        })}
      </div>
    </nav>
  );
}
