"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import { Bell, Menu, Mic, Search, X } from "lucide-react";
import Logo from "./Logo";
import { useSettings, useUI } from "@/lib/stores";
import { getSuggestions, titleOf } from "@/lib/anilist";
import type { Media } from "@/lib/types";
import { getNextAiringFor } from "@/lib/anilist";
import { getList, getNotifSeen, setNotifSeen } from "@/lib/db";
import { countdown } from "@/lib/format";

function SearchBox() {
  const router = useRouter();
  const [q, setQ] = useState("");
  const [sugs, setSugs] = useState<Media[]>([]);
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);
  const boxRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (!q.trim()) {
      setSugs([]);
      return;
    }
    const t = setTimeout(async () => {
      try {
        setSugs(await getSuggestions(q));
      } catch {
        setSugs([]);
      }
    }, 300);
    return () => clearTimeout(t);
  }, [q]);

  useEffect(() => {
    const onDoc = (e: MouseEvent) => {
      if (!boxRef.current?.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener("mousedown", onDoc);
    return () => document.removeEventListener("mousedown", onDoc);
  }, []);

  const submit = (value?: string) => {
    const term = (value ?? q).trim();
    if (!term) return;
    setOpen(false);
    inputRef.current?.blur();
    router.push(`/results?search_query=${encodeURIComponent(term)}`);
  };

  const onKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === "Enter") {
      if (active >= 0 && sugs[active]) submit(titleOf(sugs[active]));
      else submit();
    } else if (e.key === "Escape") {
      setOpen(false);
      inputRef.current?.blur();
    } else if (e.key === "ArrowDown") {
      e.preventDefault();
      setActive((a) => Math.min(a + 1, sugs.length - 1));
    } else if (e.key === "ArrowUp") {
      e.preventDefault();
      setActive((a) => Math.max(a - 1, -1));
    }
  };

  const startVoice = () => {
    const w = window as unknown as { webkitSpeechRecognition?: new () => { lang: string; start: () => void; onresult: (e: { results: { [k: number]: { [k: number]: { transcript: string } } } }) => void }; SpeechRecognition?: new () => { lang: string; start: () => void; onresult: (e: { results: { [k: number]: { [k: number]: { transcript: string } } } }) => void } };
    const Ctor = w.SpeechRecognition || w.webkitSpeechRecognition;
    if (!Ctor) {
      useUI.getState().showToast("Voice search is not supported in this browser");
      return;
    }
    const rec = new Ctor();
    rec.lang = "en-US";
    rec.onresult = (e) => {
      const text = e.results[0][0].transcript;
      setQ(text);
      submit(text);
    };
    rec.start();
  };

  return (
    <div ref={boxRef} className="relative hidden flex-1 max-w-[640px] sm:block" data-testid="search">
      <form
        className="flex"
        onSubmit={(e) => {
          e.preventDefault();
          submit();
        }}
      >
        <div className="flex h-10 flex-1 items-center rounded-l-full border border-line bg-bg pl-4 transition-colors focus-within:border-blue-500">
          {open && <Search size={18} className="mr-2 shrink-0 text-txt2" />}
          <input
            ref={inputRef}
            value={q}
            onChange={(e) => {
              setQ(e.target.value);
              setOpen(true);
              setActive(-1);
            }}
            onFocus={() => setOpen(true)}
            onKeyDown={onKeyDown}
            placeholder="Search anime"
            className="h-full w-full bg-transparent text-base text-txt outline-none placeholder:text-txt2"
          />
          {q && (
            <button type="button" onClick={() => setQ("")} className="mr-2 rounded-full p-1 hover:bg-surface2" aria-label="Clear">
              <X size={18} />
            </button>
          )}
        </div>
        <button type="submit" className="flex h-10 w-16 items-center justify-center rounded-r-full border border-l-0 border-line bg-surface hover:bg-surface2" aria-label="Search">
          <Search size={18} />
        </button>
        <button
          type="button"
          onClick={startVoice}
          className="ml-2 flex h-10 w-10 items-center justify-center rounded-full bg-surface hover:bg-surface2"
          aria-label="Search with your voice"
        >
          <Mic size={18} />
        </button>
      </form>
      {open && sugs.length > 0 && (
        <div className="pop-in absolute left-0 right-16 top-12 z-50 overflow-hidden rounded-xl bg-[#f8f8f8] py-3 shadow-[0_4px_32px_rgba(0,0,0,0.4)] dark:bg-[#212121]">
          {sugs.map((s, i) => (
            <button
              key={s.id}
              className={`flex w-full items-center gap-4 px-4 py-1.5 text-left ${i === active ? "bg-surface2" : "hover:bg-surface2"}`}
              onMouseEnter={() => setActive(i)}
              onClick={() => submit(titleOf(s))}
            >
              <Search size={16} className="shrink-0 text-txt2" />
              <span className="line-clamp-2-fix text-base leading-snug">{titleOf(s)}</span>
            </button>
          ))}
        </div>
      )}
    </div>
  );
}

function MobileSearch() {
  const router = useRouter();
  const [open, setOpen] = useState(false);
  const [q, setQ] = useState("");
  return (
    <div className="sm:hidden">
      {open ? (
        <form
          className="fixed inset-x-0 top-0 z-[60] flex h-14 items-center gap-3 bg-bg px-3"
          onSubmit={(e) => {
            e.preventDefault();
            setOpen(false);
            if (q.trim()) router.push(`/results?search_query=${encodeURIComponent(q.trim())}`);
          }}
        >
          <button type="button" onClick={() => setOpen(false)} aria-label="Back" className="rounded-full p-2 hover:bg-surface2">
            <X size={20} />
          </button>
          <input autoFocus value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search anime" className="h-9 flex-1 rounded-full border border-line bg-transparent px-4 text-base outline-none" />
          <button type="submit" aria-label="Search" className="rounded-full p-2 hover:bg-surface2">
            <Search size={20} />
          </button>
        </form>
      ) : (
        <button onClick={() => setOpen(true)} className="rounded-full p-2 hover:bg-surface2" aria-label="Search">
          <Search size={22} />
        </button>
      )}
    </div>
  );
}

function NotificationsBell() {
  const [open, setOpen] = useState(false);
  const [items, setItems] = useState<{ mediaId: number; title: string; cover: string; ep: number; timeUntil: number }[]>([]);
  const [unseen, setUnseen] = useState(0);
  const ref = useRef<HTMLDivElement>(null);
  const settings = useSettings((s) => s.settings);

  useEffect(() => {
    const onDoc = (e: MouseEvent) => {
      if (!ref.current?.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener("mousedown", onDoc);
    return () => document.removeEventListener("mousedown", onDoc);
  }, []);

  const load = async () => {
    const list = await getList();
    const watching = list.filter((e) => e.status === "watching" || e.status === "plan");
    if (!watching.length) {
      setItems([]);
      setUnseen(0);
      return;
    }
    let next: Record<number, { episode: number; timeUntilAiring: number }>;
    try {
      next = await getNextAiringFor(watching.slice(0, 40).map((e) => e.mediaId));
    } catch {
      setItems([]);
      setUnseen(0);
      return;
    }
    const seen = await getNotifSeen();
    const rows = Object.entries(next)
      .map(([id, v]) => {
        const entry = watching.find((e) => e.mediaId === Number(id));
        return entry ? { mediaId: entry.mediaId, title: entry.title, cover: entry.cover, ep: v.episode, timeUntil: v.timeUntilAiring } : null;
      })
      .filter(Boolean) as typeof items;
    rows.sort((a, b) => a.timeUntil - b.timeUntil);
    setItems(rows);
    setUnseen(rows.filter((r) => !seen[`${r.mediaId}:${r.ep}`]).length);
  };

  const markAll = async () => {
    const seen = await getNotifSeen();
    for (const r of items) seen[`${r.mediaId}:${r.ep}`] = Date.now();
    await setNotifSeen(seen);
    setUnseen(0);
  };

  return (
    <div className="relative" ref={ref}>
      <button
        onClick={() => {
          setOpen((o) => !o);
          if (!open) load();
        }}
        className="relative rounded-full p-2 hover:bg-surface2"
        aria-label="Notifications"
      >
        <Bell size={22} />
        {unseen > 0 && (
          <span className="absolute -right-0.5 top-0.5 flex h-4 min-w-4 items-center justify-center rounded-full bg-brand px-1 text-[10px] font-medium text-white">
            {unseen}
          </span>
        )}
      </button>
      {open && (
        <div className="pop-in absolute right-0 top-12 z-50 w-[380px] max-w-[92vw] rounded-xl bg-[#f8f8f8] shadow-[0_4px_32px_rgba(0,0,0,0.4)] dark:bg-[#212121]">
          <div className="flex items-center justify-between border-b border-line px-4 py-3">
            <span className="text-base font-medium">Notifications</span>
            {items.length > 0 && (
              <button onClick={markAll} className="text-xs text-txt2 hover:text-txt">
                Mark all as read
              </button>
            )}
          </div>
          <div className="max-h-[420px] overflow-y-auto py-2">
            {items.length === 0 ? (
              <div className="px-4 py-10 text-center text-sm text-txt2">
                {settings.anilistToken || settings.malToken || true ? "New episode alerts for anime in your list will appear here." : ""}
              </div>
            ) : (
              items.map((r) => {
                const seen = unseen === 0;
                return (
                  <Link
                    key={`${r.mediaId}:${r.ep}`}
                    href={`/watch?v=${r.mediaId}&ep=${Math.max(1, r.ep - 1)}`}
                    onClick={() => setOpen(false)}
                    className="flex gap-3 px-4 py-3 hover:bg-surface2"
                  >
                    {/* eslint-disable-next-line @next/next/no-img-element */}
                    <img src={r.cover} alt="" className="h-[54px] w-20 rounded object-cover" />
                    <div className="min-w-0 flex-1">
                      <p className="line-clamp-2-fix text-sm leading-snug">{r.title}</p>
                      <p className="mt-1 text-xs text-txt2">
                        Episode {r.ep} {r.timeUntil > 0 ? `airs in ${countdown(r.timeUntil)}` : "is airing now"}
                      </p>
                    </div>
                    {!seen && <span className="mt-2 h-2 w-2 shrink-0 rounded-full bg-brand" />}
                  </Link>
                );
              })
            )}
          </div>
        </div>
      )}
    </div>
  );
}

function AvatarMenu() {
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLDivElement>(null);
  const settings = useSettings((s) => s.settings);
  const update = useSettings((s) => s.update);
  const name = settings.anilistUserName || settings.malUserName;
  const letter = name ? name[0].toUpperCase() : "A";

  useEffect(() => {
    const onDoc = (e: MouseEvent) => {
      if (!ref.current?.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener("mousedown", onDoc);
    return () => document.removeEventListener("mousedown", onDoc);
  }, []);

  return (
    <div className="relative" ref={ref}>
      <button onClick={() => setOpen((o) => !o)} className="ml-1 flex h-8 w-8 items-center justify-center rounded-full bg-brand text-sm font-medium text-white" aria-label="Account">
        {letter}
      </button>
      {open && (
        <div className="pop-in absolute right-0 top-11 z-50 w-[300px] rounded-xl bg-[#f8f8f8] py-2 shadow-[0_4px_32px_rgba(0,0,0,0.4)] dark:bg-[#212121]">
          <div className="flex items-center gap-3 border-b border-line px-4 pb-3">
            <span className="flex h-10 w-10 items-center justify-center rounded-full bg-brand text-white">{letter}</span>
            <div>
              <p className="text-sm font-medium">{name || "Guest"}</p>
              <p className="text-xs text-txt2">Local account — no sign-in required</p>
            </div>
          </div>
          <div className="pt-2">
            {[
              { label: "My List", href: "/my-list" },
              { label: "History", href: "/history" },
              { label: "Settings", href: "/settings" },
              { label: "Explore", href: "/explore" },
              { label: "Schedule", href: "/schedule" },
            ].map((l) => (
              <Link key={l.label} href={l.href} onClick={() => setOpen(false)} className="block px-4 py-2.5 text-sm hover:bg-surface2">
                {l.label}
              </Link>
            ))}
            <button
              className="block w-full px-4 py-2.5 text-left text-sm hover:bg-surface2"
              onClick={() => {
                update({ theme: settings.theme === "dark" ? "light" : "dark" });
                setOpen(false);
              }}
            >
              Appearance: {settings.theme === "dark" ? "Dark" : "Light"} theme
            </button>
            <div className="border-t border-line px-4 pt-2">
              <p className="py-2 text-xs text-txt2">
                Connected: {settings.anilistToken ? `AniList (${settings.anilistUserName || "linked"})` : "AniList not connected"}
                {settings.malToken ? ` • MyAnimeList (${settings.malUserName || "linked"})` : " • MyAnimeList not connected"}
              </p>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

export default function TopBar() {
  const toggleSidebar = useUI((s) => s.toggleSidebar);
  const setMobileNav = useUI((s) => s.setMobileNav);

  return (
    <header className="sticky top-0 z-40 flex h-14 items-center justify-between bg-bg px-2 sm:px-4">
      <div className="flex items-center gap-1 sm:gap-4">
        <button
          onClick={() => {
            if (window.innerWidth < 768) setMobileNav(true);
            else toggleSidebar();
          }}
          className="rounded-full p-2 hover:bg-surface2"
          aria-label="Menu"
        >
          <Menu size={24} />
        </button>
        <Logo />
      </div>
      <SearchBox />
      <div className="flex items-center gap-1">
        <MobileSearch />
        <NotificationsBell />
        <AvatarMenu />
      </div>
    </header>
  );
}
