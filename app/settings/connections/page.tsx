"use client";

import { useEffect, useState } from "react";
import { PageHeader } from "@/components/ui";
import { useSettings, useUI } from "@/lib/stores";
import { anilistAuthorizeUrl, anilistViewer, startMalAuth, redirectUri } from "@/lib/oauth";
import { CircleX, CircleCheck, RefreshCw } from "lucide-react";

/** Settings › Connected apps — AniList / MAL sync + social sign-in IDs. */
export default function ConnectionsPage() {
  const { settings, update } = useSettings();
  const showToast = useUI((s) => s.showToast);
  const [busy, setBusy] = useState(false);
  const [origin, setOrigin] = useState("");

  useEffect(() => {
    setOrigin(window.location.origin);
  }, []);
  const base = `${origin}${redirectUri()}`.replace(/settings\/connections\/?$/, "settings/connections");

  const connectAniList = () => {
    if (!settings.anilistClientId) {
      showToast("Set your AniList Client ID first");
      return;
    }
    window.location.href = anilistAuthorizeUrl(settings.anilistClientId);
  };

  const connectMal = () => {
    if (!settings.malClientId) {
      showToast("Set your MyAnimeList Client ID first");
      return;
    }
    window.location.href = startMalAuth(settings.malClientId);
  };

  const refresh = async () => {
    setBusy(true);
    try {
      if (settings.anilistToken) {
        const v = await anilistViewer(settings.anilistToken);
        update({ anilistUserName: v.name });
      }
      showToast("Connections refreshed");
    } catch {
      showToast("Refresh failed — token may have expired");
    } finally {
      setBusy(false);
    }
  };

  const Connected = ({ on }: { on: boolean }) => (
    <span className="flex items-center gap-1 text-sm text-txt2">
      {on ? <CircleCheck size={16} className="text-emerald-500" /> : <CircleX size={16} />}
      {on ? "Connected" : "Not connected"}
    </span>
  );

  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title="Connected apps" />

      <div className="flex flex-col gap-4">
        <div className="rounded-2xl bg-surface p-4">
          <div className="flex items-center gap-3">
            <span className="flex h-10 w-10 items-center justify-center rounded-full bg-txt text-sm font-bold text-bg">A</span>
            <div className="min-w-0 flex-1">
              <p className="text-[15px] font-semibold">AniList</p>
              <p className="text-xs leading-relaxed text-txt2">Sync your watch status and completed episodes with AniList.</p>
            </div>
          </div>
          <div className="mt-3 flex flex-wrap items-center gap-2">
            <Connected on={!!settings.anilistToken} />
            {settings.anilistToken ? (
              <button
                onClick={() => update({ anilistToken: "", anilistUserName: "", anilistAvatar: "" })}
                className="rounded-full bg-surface2 px-4 py-2 text-sm font-medium transition hover:bg-surface"
              >
                Disconnect
              </button>
            ) : (
              <button onClick={connectAniList} className="rounded-full bg-txt px-4 py-2 text-sm font-medium text-bg transition hover:opacity-90">
                Connect
              </button>
            )}
            {settings.anilistUserName && <span className="text-sm text-txt2">as {settings.anilistUserName}</span>}
          </div>
        </div>

        <div className="rounded-2xl bg-surface p-4">
          <div className="flex items-center gap-3">
            <span className="flex h-10 w-10 items-center justify-center rounded-full bg-txt text-sm font-bold text-bg">M</span>
            <div className="min-w-0 flex-1">
              <p className="text-[15px] font-semibold">MyAnimeList</p>
              <p className="text-xs leading-relaxed text-txt2">Sync your watch status and completed episodes with MyAnimeList.</p>
            </div>
          </div>
          <div className="mt-3 flex flex-wrap items-center gap-2">
            <Connected on={!!settings.malToken} />
            {settings.malToken ? (
              <button
                onClick={() => update({ malToken: "", malRefreshToken: "", malUserName: "", malAvatar: "" })}
                className="rounded-full bg-surface2 px-4 py-2 text-sm font-medium transition hover:bg-surface"
              >
                Disconnect
              </button>
            ) : (
              <button onClick={connectMal} className="rounded-full bg-txt px-4 py-2 text-sm font-medium text-bg transition hover:opacity-90">
                Connect
              </button>
            )}
            {settings.malUserName && <span className="text-sm text-txt2">as {settings.malUserName}</span>}
          </div>
        </div>
      </div>

      <div className="mt-4 rounded-2xl bg-surface p-4">
        <p className="text-sm font-medium">AniList Client ID</p>
        <input
          value={settings.anilistClientId}
          onChange={(e) => update({ anilistClientId: e.target.value })}
          placeholder="e.g. 12345"
          className="mt-2 h-10 w-full rounded-lg border border-line bg-bg px-3 text-sm outline-none focus:border-txt"
        />
        <p className="mt-2 text-xs leading-relaxed text-txt2">
          Create a client at anilist.co/settings/developer with redirect URI:{" "}
          <code className="rounded bg-surface2 px-1">{base}</code>
        </p>
      </div>

      <div className="mt-4 rounded-2xl bg-surface p-4">
        <p className="text-sm font-medium">MyAnimeList Client ID</p>
        <input
          value={settings.malClientId}
          onChange={(e) => update({ malClientId: e.target.value })}
          placeholder="e.g. abc123def456"
          className="mt-2 h-10 w-full rounded-lg border border-line bg-bg px-3 text-sm outline-none focus:border-txt"
        />
        <p className="mt-2 text-xs leading-relaxed text-txt2">
          Register an app at myanimelist.net/apiconfig with redirect URI:{" "}
          <code className="rounded bg-surface2 px-1">{base}</code>
        </p>
      </div>

      <div className="mt-5">
        <button
          onClick={refresh}
          disabled={busy}
          className="flex w-full items-center justify-center gap-2 !rounded-full bg-surface px-4 py-2 text-sm font-medium text-txt transition !py-3 hover:bg-surface2 disabled:opacity-50"
        >
          <RefreshCw size={16} className={busy ? "animate-spin" : ""} /> Refresh connections
        </button>
      </div>

      <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">Social sign-in</p>
      <div className="flex flex-col gap-3 rounded-2xl bg-surface p-4">
        <p className="text-xs leading-relaxed text-txt2">
          Used by the Login button in Settings. Register your own app with each provider and paste its ID here. Redirect URI for all three:{" "}
          <code className="mx-1 rounded bg-surface2 px-1">
            (google) {origin}/oauth/google/callback.html · (apple) {origin}/oauth/apple/callback.html · (facebook) {origin}/oauth/facebook/callback.html
          </code>
        </p>
        <div>
          <p className="text-sm font-medium">Google Client ID</p>
          <input
            value={settings.googleClientId}
            onChange={(e) => update({ googleClientId: e.target.value })}
            placeholder="xxxx.apps.googleusercontent.com"
            className="mt-1.5 h-10 w-full rounded-lg border border-line bg-bg px-3 text-sm outline-none focus:border-txt"
          />
        </div>
        <div>
          <p className="text-sm font-medium">Apple Services ID</p>
          <input
            value={settings.appleClientId}
            onChange={(e) => update({ appleClientId: e.target.value })}
            placeholder="com.example.service"
            className="mt-1.5 h-10 w-full rounded-lg border border-line bg-bg px-3 text-sm outline-none focus:border-txt"
          />
        </div>
        <div>
          <p className="text-sm font-medium">Facebook App ID</p>
          <input
            value={settings.facebookAppId}
            onChange={(e) => update({ facebookAppId: e.target.value })}
            placeholder="1234567890"
            className="mt-1.5 h-10 w-full rounded-lg border border-line bg-bg px-3 text-sm outline-none focus:border-txt"
          />
        </div>
      </div>

      <p className="mt-3 px-1 text-xs leading-relaxed text-txt2">
        Your connections are encrypted and stored on this device. Connecting is optional — ARCANE works fully without any account, and your
        local lists and progress stay local unless you connect.
      </p>
    </div>
  );
}
