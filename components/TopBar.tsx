"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import { ArrowLeft, ArrowUpLeft, Bell, Mic, Search, X } from "lucide-react";
import Logo from "./Logo";
import { useSettings, useUI } from "@/lib/stores";
import { getSuggestions, titleOf } from "@/lib/anilist";
import type { Media } from "@/lib/types";
import { listenOnce, voiceSearchAvailable } from "@/lib/voice";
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

  // VOICE SEARCH — works on EVERY platform: the native RecognizerIntent /
  // SFSpeechRecognizer bridge inside the shells (the WebView ships no
  // SpeechRecognition), the Web Speech API in browsers, with clear toasts on
  // permission and no-speech failures.
  const [listening, setListening] = useState(false);
  const startVoice = () => {
    if (listening) return;
    setListening(true);
    listenOnce("en-US")
      .then(({ transcript }) => {
        setListening(false);
        if (transcript) {
          setQ(transcript);
          submit(transcript);
        }
      })
      .catch((e: Error) => {
        setListening(false);
        useUI.getState().showToast(e.message || "Voice search failed");
      });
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
          className={`ml-2 flex h-10 w-10 items-center justify-center rounded-full ${listening ? "animate-pulse bg-brand text-white" : "bg-surface hover:bg-surface2"}`}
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
              <span className="line-clamp-2-fix min-w-0 flex-1 text-base leading-snug">{titleOf(s)}</span>
              <ArrowUpLeft size={15} className="shrink-0 text-txt2" />
            </button>
          ))}
        </div>
      )}
    </div>
  );
}

function MobileSearch() {
  // YOUTUBE PARITY (per the reference recording): the magnifier opens a
  // FULL-SCREEN search page — back arrow, pill input with mic, keyboard up,
  // and live suggestion rows (magnifier + text + trend arrow). No zoom, no
  // pop animation; the page slides in like YouTube's. The safe-area top
  // padding keeps it below the notch (the old fixed top-0 field rode above
  // the status bar — the "search is going above of top" bug).
  const router = useRouter();
  const [open, setOpen] = useState(false);
  const [q, setQ] = useState("");
  const [sugs, setSugs] = useState<Media[]>([]);

  useEffect(() => {
    if (!open) return;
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
    }, 250);
    return () => clearTimeout(t);
  }, [q, open]);

  useEffect(() => {
    if (open) document.body.style.overflow = "hidden";
    else document.body.style.overflow = "";
    return () => {
      document.body.style.overflow = "";
    };
  }, [open]);

  const submit = (value?: string) => {
    const term = (value ?? q).trim();
    if (!term) return;
    setOpen(false);
    router.push(`/results?search_query=${encodeURIComponent(term)}`);
  };

  // voice search on the full-screen page — mic INSIDE the pill (YouTube
  // parity); native RecognizerIntent / SFSpeechRecognizer in the shells,
  // Web Speech API in browsers, result auto-submits
  const [msListening, setMsListening] = useState(false);
  const startVoice = () => {
    if (msListening) return;
    setMsListening(true);
    listenOnce("en-US")
      .then(({ transcript }) => {
        setMsListening(false);
        if (transcript) {
          setQ(transcript);
          setTimeout(() => submit(transcript), 250);
        }
      })
      .catch((e: Error) => {
        setMsListening(false);
        useUI.getState().showToast(e.message || "Voice search failed");
      });
  };

  if (!open) {
    return (
      <button onClick={() => setOpen(true)} className="rounded-full p-2 hover:bg-surface2 sm:hidden" aria-label="Search">
        <Search size={22} />
      </button>
    );
  }

  return (
    <div className="fixed inset-0 z-[70] flex flex-col bg-bg sm:hidden" style={{ paddingTop: "env(safe-area-inset-top)" }}>
      <form
        className="flex h-14 shrink-0 items-center gap-2 px-2"
        onSubmit={(e) => {
          e.preventDefault();
          submit();
        }}
      >
        <button
          type="button"
          onClick={() => {
            setOpen(false);
            setQ("");
          }}
          aria-label="Back"
          className="rounded-full p-2 hover:bg-surface2"
        >
          <ArrowLeft size={22} />
        </button>
        <div className="flex h-10 flex-1 items-center rounded-full border border-line bg-transparent pl-4">
          <input
            autoFocus
            value={q}
            onChange={(e) => setQ(e.target.value)}
            placeholder="Search ARCANE"
            enterKeyHint="search"
            className="h-full w-full bg-transparent text-base text-txt outline-none placeholder:text-txt2"
          />
          {q && (
            <button type="button" onClick={() => setQ("")} className="mx-2 rounded-full p-1 hover:bg-surface2" aria-label="Clear">
              <X size={18} />
            </button>
          )}
          <button
            type="button"
            onClick={startVoice}
            aria-label="Search with your voice"
            className={`mr-1 shrink-0 rounded-full p-2 ${msListening ? "animate-pulse text-brand" : "text-txt2 hover:bg-surface2 hover:text-txt"}`}
          >
            <Mic size={18} />
          </button>
        </div>
      </form>

      {/* suggestion rows — YouTube style */}
      <div className="flex-1 overflow-y-auto pb-8">
        {sugs.map((s) => (
          <button
            key={s.id}
            onClick={() => submit(titleOf(s))}
            className="flex w-full items-center gap-4 px-4 py-3 text-left hover:bg-surface2"
          >
            <Search size={17} className="shrink-0 text-txt2" />
            <span className="line-clamp-2-fix min-w-0 flex-1 text-[15px] leading-snug">{titleOf(s)}</span>
            <ArrowUpLeft size={16} className="shrink-0 text-txt2" />
          </button>
        ))}
        {!q.trim() && (
          <p className="px-5 py-10 text-center text-sm text-txt2">Search anime, manga and manhwa</p>
        )}
        {q.trim() && sugs.length === 0 && (
          <p className="px-5 py-10 text-center text-sm text-txt2">No suggestions — press enter to search</p>
        )}
      </div>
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
          <span className="absolute -right-0.5 top-0.5 flex h-4 min-w-4 items-center justify-center rounded-full bg-brand px-1 text-[10px] font-medium text-bg">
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

export default function TopBar() {
  // hide-on-scroll (YouTube parity): scroll down → the bar slides away and
  // page content scrolls right up to the top edge; first upward movement →
  // it slides back. The bar paints its own status-bar inset background so
  // nothing renders "above" the brand row.
  const [hidden, setHidden] = useState(false);
  const lastY = useRef(0);

  useEffect(() => {
    const onScroll = () => {
      const y = window.scrollY;
      const down = y - lastY.current > 6;
      const up = lastY.current - y > 4;
      if (down && y > 120) setHidden(true);
      else if (up || y <= 120) setHidden(false);
      lastY.current = y;
    };
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  }, []);

  useEffect(() => {
    document.body.classList.toggle("topbar-hidden", hidden);
  }, [hidden]);

  return (
    <header
      className={`topbar-slide fixed inset-x-0 top-0 z-40 bg-bg ${hidden ? "-translate-y-[110%]" : "translate-y-0"}`}
      style={{ paddingTop: "env(safe-area-inset-top)" }}
    >
      <div className="flex h-14 items-center justify-between px-2 sm:px-4">
        <div className="flex items-center">
          <Logo />
        </div>
        <SearchBox />
        <div className="flex items-center gap-1">
          <MobileSearch />
          <NotificationsBell />
        </div>
      </div>
    </header>
  );
}
