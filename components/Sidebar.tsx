"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { CalendarDays, Download, Home, ListVideo, BookOpen, UserRound } from "lucide-react";
import { useSettings } from "@/lib/stores";
import { tFor } from "@/lib/i18n";

/**
 * Desktop nav rail (icon + label, glass-clean). Tabs: Home · Manga ·
 * Schedule · My List · Downloads · You — same order as the mobile glass
 * capsule. The header keeps just brand name, search and notifications.
 */
const RAIL = [
  { href: "/", label: "nav_home", icon: Home },
  { href: "/manga", label: "nav_manga", icon: BookOpen },
  { href: "/schedule", label: "nav_schedule", icon: CalendarDays },
  { href: "/my-list", label: "nav_mylist", icon: ListVideo },
  { href: "/downloads", label: "nav_downloads", icon: Download },
  { href: "/settings", label: "nav_you", icon: UserRound },
];

export default function Sidebar() {
  const pathname = usePathname();
  const lang = useSettings((s) => s.settings.language);
  const t = tFor(lang);
  const railHidden = pathname?.startsWith("/watch") || pathname?.startsWith("/results") || pathname?.startsWith("/manga/read");
  if (railHidden) return null;
  return (
    <nav className="sticky top-14 hidden h-[calc(100vh-56px)] w-[72px] shrink-0 flex-col items-center gap-1 pt-1 md:flex">
      {RAIL.map((r) => {
        const active = r.href === "/" ? pathname === "/" : pathname?.startsWith(r.href);
        const Icon = r.icon;
        return (
          <Link
            key={r.href}
            href={r.href}
            className={`flex w-16 flex-col items-center gap-1 rounded-lg py-4 text-[10px] ${active ? "bg-surface2 font-semibold text-brand" : "hover:bg-surface2"}`}
          >
            <Icon size={22} />
            {t(r.label)}
          </Link>
        );
      })}
    </nav>
  );
}
