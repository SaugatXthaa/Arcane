import type { Metadata, Viewport } from "next";
import { Suspense } from "react";
import { Roboto } from "next/font/google";
import "./globals.css";
import AppShell from "@/components/AppShell";

const roboto = Roboto({
  variable: "--font-roboto",
  subsets: ["latin"],
  weight: ["300", "400", "500", "700"],
});

export const metadata: Metadata = {
  title: "ARCANE",
  description: "ARCANE — your anime, your way. A YouTube-style anime experience powered by AniList and MyAnimeList catalogs.",
};

export const viewport: Viewport = {
  themeColor: "#000000",
  width: "device-width",
  initialScale: 1,
  // native-app parity: no pinch-zoom of the whole UI, and no iOS auto-zoom
  // when focusing small search inputs (the reported "search zooms in" bug)
  maximumScale: 1,
  userScalable: false,
  viewportFit: "cover",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en" className={`${roboto.variable} h-full`} suppressHydrationWarning>
      <head>
        <script
          dangerouslySetInnerHTML={{
            __html: `(function(){try{var o=location.origin;var shell=o.indexOf('capacitor:')===0||o.indexOf('ionic:')===0||o.indexOf('anime:')===0;var t=localStorage.getItem('anime-theme-cache');var d=shell?true:(t?t==='dark':true);if(d){document.documentElement.classList.add('dark');document.documentElement.style.colorScheme='dark'}}catch(e){document.documentElement.classList.add('dark')}})()`,
          }}
        />
      </head>
      <body className="min-h-full bg-bg text-txt">
        <Suspense fallback={<div className="flex min-h-screen items-center justify-center bg-bg text-txt2">Loading ARCANE…</div>}>
          <AppShell>{children}</AppShell>
        </Suspense>
      </body>
    </html>
  );
}
