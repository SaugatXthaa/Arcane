"use client";

/**
 * Voice search — works on EVERY platform ARCANE ships on.
 *
 * Priority chain:
 *   1. NATIVE bridge — Android APK: AnimeNative.startVoiceSearch() runs the
 *      system RecognizerIntent (Google's speech engine, no per-app model
 *      needed); iOS: the same method name drives SFSpeechRecognizer once the
 *      Swift plugin build lands. The WebView itself ships NO SpeechRecognition,
 *      so the native path is the only reliable one inside the shells.
 *   2. Web Speech API (webkitSpeechRecognition) — Chrome/Edge/Safari browser.
 *   3. Rejected with a clear reason so the UI can fall back gracefully.
 */

export interface VoiceSearchResult {
  transcript: string;
}

interface NativeVoiceBridge {
  startVoiceSearch(): Promise<{ transcript?: string }>;
}

interface WebSpeechRecognition {
  lang: string;
  interimResults: boolean;
  maxAlternatives: number;
  start(): void;
  stop(): void;
  abort(): void;
  onresult: ((e: { results: { [k: number]: { [k: number]: { transcript: string }; isFinal: boolean }; length: number } }) => void) | null;
  onerror: ((e: { error?: string }) => void) | null;
  onend: (() => void) | null;
}

type WebSpeechCtor = new () => WebSpeechRecognition;

function nativeVoice(): NativeVoiceBridge | null {
  if (typeof window === "undefined") return null;
  const w = window as unknown as {
    AnimeNative?: NativeVoiceBridge;
    Capacitor?: { isNativePlatform?: () => boolean; Plugins?: { AnimeNative?: NativeVoiceBridge } };
  };
  if (w.AnimeNative?.startVoiceSearch) return w.AnimeNative;
  if (w.Capacitor?.isNativePlatform?.() && w.Capacitor.Plugins?.AnimeNative?.startVoiceSearch) {
    return w.Capacitor.Plugins.AnimeNative;
  }
  return null;
}

function webSpeechCtor(): WebSpeechCtor | null {
  if (typeof window === "undefined") return null;
  const w = window as unknown as { SpeechRecognition?: WebSpeechCtor; webkitSpeechRecognition?: WebSpeechCtor };
  return w.SpeechRecognition || w.webkitSpeechRecognition || null;
}

/** True when any voice path exists on this device (drives mic visibility). */
export function voiceSearchAvailable(): boolean {
  return !!nativeVoice() || !!webSpeechCtor();
}

/** Listen once, resolve with the transcript. Rejects with a human message. */
export function listenOnce(lang = "en-US"): Promise<VoiceSearchResult> {
  return new Promise((resolve, reject) => {
    const native = nativeVoice();
    if (native) {
      native
        .startVoiceSearch()
        .then((r) => {
          if (r?.transcript) resolve({ transcript: r.transcript });
          else reject(new Error("no speech recognized"));
        })
        .catch((e: unknown) => {
          const msg = (e as Error)?.message || "voice search failed";
          reject(new Error(msg));
        });
      return;
    }

    const Ctor = webSpeechCtor();
    if (!Ctor) {
      reject(new Error("Voice search is not supported on this device"));
      return;
    }
    let rec: WebSpeechRecognition;
    try {
      rec = new Ctor();
    } catch {
      reject(new Error("Voice search is not supported on this device"));
      return;
    }
    let settled = false;
    const done = (fn: () => void) => {
      if (settled) return;
      settled = true;
      try {
        rec.onresult = null;
        rec.onerror = null;
        rec.onend = null;
        rec.abort();
      } catch {
        /* already stopped */
      }
      fn();
    };
    rec.lang = lang;
    rec.interimResults = true;
    rec.maxAlternatives = 1;
    rec.onresult = (e) => {
      // prefer the final result, fall back to the best interim transcript
      for (let i = e.results.length - 1; i >= 0; i--) {
        const alt = e.results[i][0];
        if (alt?.transcript) {
          if (!e.results[i].isFinal && i > 0) continue;
          const text = alt.transcript.trim();
          if (text) {
            done(() => resolve({ transcript: text }));
            return;
          }
        }
      }
    };
    rec.onerror = (e) => {
      const code = e?.error || "unknown";
      const msg =
        code === "not-allowed" || code === "service-not-allowed"
          ? "Microphone permission denied — allow mic access to search with your voice"
          : code === "no-speech"
            ? "Didn't hear anything — try again"
            : code === "network"
              ? "Voice service unreachable — check your connection"
              : "Voice search failed";
      done(() => reject(new Error(msg)));
    };
    rec.onend = () => {
      done(() => reject(new Error("Didn't hear anything — try again")));
    };
    try {
      rec.start();
    } catch {
      done(() => reject(new Error("Voice search failed to start")));
    }
  });
}
