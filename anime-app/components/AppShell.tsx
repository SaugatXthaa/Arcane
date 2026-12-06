"use client";

import { useEffect } from "react";
import { usePathname } from "next/navigation";
import { useSettings, useUI } from "@/lib/stores";
import TopBar from "./TopBar";
import MiniPlayer from "./MiniPlayer";
import BottomNav from "./BottomNav";
import DownloadMini from "./DownloadMini";

export default function AppShell({ children }: { children: React.ReactNode }) {
  const hydrate = useSettings((s) => s.hydrate);
  const toast = useUI((s) => s.toast);
  const pathname = usePathname();
  const isWatch = pathname?.startsWith("/watch");
  const isReader = pathname?.startsWith("/manga/read");

  useEffect(() => {
    hydrate();
  }, [hydrate]);

  return (
    <div className="flex min-h-screen flex-col bg-bg text-txt">
      <TopBar />
      {/* fixed top bar: reserve its height (plus the status-bar inset) so
          page content starts right below the brand row */}
      <main className={`min-w-0 flex-1 pt-[calc(56px+env(safe-area-inset-top))] ${isReader ? "pb-0" : "pb-24 md:pb-10"}`}>{children}</main>
      <MiniPlayer />
      <DownloadMini />
      <BottomNav />
      {toast && (
        <div className="fixed bottom-20 left-1/2 z-[100] toast-up -translate-x-1/2 rounded bg-[#323232] px-4 py-3 text-sm text-white shadow-lg md:bottom-6 md:left-6 md:translate-x-0">
          {toast.msg}
        </div>
      )}
    </div>
  );
}
