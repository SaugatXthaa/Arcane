export interface Media {
  id: number; // AniList id
  idMal: number | null;
  title: { romaji: string; english: string | null; native?: string | null };
  cover: string;
  coverMedium?: string;
  banner: string | null;
  description: string | null;
  episodes: number | null;
  duration: number | null;
  genres: string[];
  format: string | null;
  status: string | null;
  season: string | null;
  seasonYear: number | null;
  averageScore: number | null;
  popularity: number | null;
  studio: string | null;
  isAdult?: boolean;
  nextAiringEpisode: { episode: number; timeUntilAiring: number } | null;
  trailer?: { id: string; site: string } | null;
}

export type ListStatus = "watching" | "completed" | "plan" | "on_hold" | "dropped" | "rewatching";

export interface ListEntry {
  mediaId: number;
  idMal: number | null;
  title: string;
  cover: string;
  episodes: number | null;
  status: ListStatus;
  progress: number; // episodes watched
  score: number; // 0-10
  addedAt: number;
  updatedAt: number;
  startedAt?: number | null;
  finishedAt?: number | null;
  source?: "local" | "anilist" | "mal";
}

export interface HistoryEntry {
  key: string; // `${mediaId}:${ep}`
  mediaId: number;
  idMal: number | null;
  title: string;
  cover: string;
  ep: number;
  position: number; // seconds
  duration: number; // seconds
  watchedAt: number;
  episodes: number | null;
}

export interface StreamSource {
  quality: string; // "1080p" | "720p" | "auto" ...
  url: string;
  type: "hls" | "mp4";
  label?: string;
  /** Audio lane type: "sub" = Japanese + soft subs, "hardsub" = Japanese with
   *  burned-in subs, "dub" = English dub lane (audio setting). */
  audio?: "sub" | "hardsub" | "dub";
  headers?: Record<string, string>; // upstream request headers (used server-side)
}

export interface DownloadRecord {
  key: string; // `${mediaId}:${ep}`
  mediaId: number;
  idMal: number | null;
  title: string;
  cover: string;
  ep: number;
  quality: string;
  storage: "internal" | "external";
  url: string; // playable source (opfs:// for internal, download URL for external)
  size: number | null;
  at: number;
  fileName?: string;
  dlUrl?: string; // server-side download URL (re-download / native bridge)
  status?: "queued" | "downloading" | "done" | "error";
  kind?: "hls" | "mp4";
  audio?: string; // preferred audio language the download was made with
  subs?: string; // preferred subtitle language for offline playback
}

export type UI_LANGUAGE = "en" | "es" | "ja" | "pt" | "fr" | "it" | "de";

export const UI_LANGUAGES: Array<{ code: UI_LANGUAGE; name: string; native: string }> = [
  { code: "en", name: "English", native: "English" },
  { code: "es", name: "Spanish", native: "Español" },
  { code: "ja", name: "Japanese", native: "日本語" },
  { code: "pt", name: "Portuguese", native: "Português" },
  { code: "fr", name: "French", native: "Français" },
  { code: "it", name: "Italian", native: "Italiano" },
  { code: "de", name: "German", native: "Deutsch" },
];

export interface Settings {
  // appearance
  theme: "dark" | "light" | "system";
  ambientMode: boolean;

  // content
  hideSpoilers: boolean;
  adultEcchi: boolean;

  // player
  playerEngine: "default" | "desuka"; // ARCANE default player or Desuka MPV player
  defaultQuality: string; // "auto" | "1080" | "720" | "480" | "360"
  defaultSpeed: number;
  autoplayNext: boolean;
  pauseHistory: boolean;
  audioLang: string; // "sub" | "hardsub" | "dub"
  subLang: string; // "english" | "japanese" | "none"
  subTranslateTo: string; // "off" | ISO code — real translated subtitles for every track
  defaultServer: string; // "auto" | "1".."n"
  volBrightGestures: boolean;
  fullscreenSwipe: boolean;
  holdGesture: boolean;
  holdAction: "fast_forward" | "pause" | "seek";
  // ytkace-parity player gestures
  swipeSeek: boolean; // horizontal swipe on the video scrubs through the episode
  seekRange: number; // seconds a full-width swipe covers (0 = whole video)
  doubleTapSeconds: number; // double-tap seek amount, 5–60 (ytkace default 10)
  edgeZone: number; // 0..0.5 — width of the volume/brightness edge strips
  holdSpeedRate: number; // playback rate while holding (0.25–5, ytkace 2.0)
  holdSeekSeconds: number; // per-tick seek while holding in "seek" mode
  twoFingerTap: boolean; // two-finger tap = play/pause (ytkace parity)
  doubleTapSkip: boolean;
  showSkipButton: boolean;
  autoSkipIntro: boolean;
  volumeBoost: boolean;
  autoPip: boolean; // Auto Picture-in-Picture: home-press minimizes to the floating window while playing
  videoFit: "fit" | "zoom" | "fill"; // landscape fullscreen video scaling

  // notifications
  notifAnnouncements: boolean;
  notifNewEpisodes: boolean;
  notifAppUpdates: boolean;

  // bottom navigation (YTKACE tab parity: hide + reorder destinations)
  navTabs: string[]; // ordered hrefs; empty = default order

  // subtitles
  subFontFamily: string;
  subFontWeight: "normal" | "bold";
  subFontSize: number; // percent 50-200
  subVertical: number; // percent 0-100 (from top)
  subOutline: number; // 0-4 dp
  subBgOpacity: number; // 0-100
  subTextColor: string;
  subOutlineColor: string;
  subDelay: number; // seconds -5..5

  // downloads
  dlWifiOnly: boolean;
  dlDefaultQuality: "1080p" | "720p" | "480p"; // default pick in the download sheet
  dlParallel: number; // concurrent internal downloads (2x speed = 4)

  // network
  antiBlockDns: boolean; // DNS-over-HTTPS via Cloudflare 1.1.1.1 (anti-block), OFF by default

  // interface language (7 languages)
  language: UI_LANGUAGE;

  // profile (make it yours)
  profileName: string;
  profileAvatar: string; // avatar id from AVATAR_SET

  // Desuka MPV player (mpv-desuka feature set)
  dsShaderMode: number; // 0 off · 1-6 Anime4K modes (mpv-desuka keybindings)
  dsDeband: boolean; // deband + noise hooks (mpv-desuka "b" keybind)
  dsOsdDuration: number; // osd-duration (ms)
  dsWatchLater: boolean; // resume-playback — continue where you left off
  dsCursorAutohide: boolean; // cursor-autohide (ms 1500 when on)
  dsUiLanguage: "en" | "es"; // modernx language
  dsToast: boolean; // toast_enabled (modernx)
  dsVolumeBar: "vertical" | "horizontal"; // volume_bar_orientation (modernx)
  dsCompactMode: boolean; // compact_mode (modernx)
  dsShowShaderButton: boolean; // show_shader_button (modernx)
  dsShowSubEditButton: boolean; // show_subedit_button (modernx)
  dsShowInfoButton: boolean; // info_button (modernx)
  dsShowScreenshotButton: boolean; // screenshot_button (modernx)
  dsThumbnail: boolean; // thumbfast seek preview
  dsSubScale: number; // sub-scale percent (50-200)
  dsSubPos: number; // sub-pos percent from top (0-100)
  dsAudioDelay: number; // audio-delay seconds (-5..5)
  dsVolumeInit: number; // volume init (0-100)

  // misc
  haptics: boolean;
  discordRpc: boolean;
  shareWatching: boolean;
  backupFrequency: "never" | "daily" | "weekly" | "monthly";
  backupIncludeList: boolean;
  lastBackupAt: number | null;

  // streaming sources (integrated providers)
  // PhoeniX ships built in (lib/streams.ts DEFAULT_PHOENIX) — an empty value
  // means "use the built-in instance"; extra addon URLs can still be appended.
  phoenixServers: string;

  // accounts
  anilistClientId: string;
  anilistToken: string;
  anilistUserName: string;
  anilistAvatar: string;
  malClientId: string;
  malToken: string;
  malRefreshToken: string;
  malUserName: string;
  malAvatar: string;

  // social login (Google / Apple / Facebook)
  googleClientId: string;
  appleClientId: string;
  facebookAppId: string;
  loginProvider: "" | "google" | "apple" | "facebook";
  loginName: string;
  loginEmail: string;
  loginPicture: string;

  // manga reader (native Tachimanga page-curl parity)
  mangaPageTurn: "curl" | "scroll" | "paged" | "webtoon"; // curl = 3D page flip (default), scroll = vertical, paged = classic LTR/RTL pager, webtoon = long strip
  mangaReadingDirection: "rtl" | "ltr"; // Japanese manga reads right-to-left
  mangaAutoTurnSec: number; // hands-free auto page turn interval (0 = off; 3/5/8/12)
  mangaVolumeTurn: boolean; // hardware volume buttons turn pages
  mangaTapZones: boolean; // left/right tap zones curl pages

  // multi-source manga engine (Yomou parity)
  mangaSourcesInstalled: string[]; // enabled source ids (empty = MangaDex default)
  mangaSourcesPinned: string[]; // pinned sources float to the top of pickers
  mangaSourcesDisabled: string[]; // hidden from browse/search
  mangaLangFilter: string; // "all" or a language code filter for the catalog
  mangaIncognito: boolean; // read without touching history
  mangaEInk: boolean; // e-ink reader mode (gray + no animations)
  mangaGap: number; // gap between pages in webtoon/scroll mode (px)
  mangaCrop: number; // % of page height cropped from the bottom (0-30)
  mangaFit: "width" | "screen" | "original"; // page fit mode
  mangaDownloadQuality: "original" | "compressed"; // offline page storage
  mangaDownloadParallel: number; // simultaneous chapter downloads (1-6)
}

export const SUB_FONTS = ["Default", "Trebuchet", "Inter", "Open Sans", "Verdana", "Georgia", "Courier New"];

export const DEFAULT_SETTINGS: Settings = {
  // "dark", NOT "system": ARCANE is black-first (head script paints the root
  // dark before hydration) — a "system" default let devices reporting a
  // light scheme flip the whole app to WHITE after hydration, which is the
  // "white screens with visible text in all tabs" report. The head script
  // and the store must agree. Users can still pick Light in Settings.
  theme: "dark",
  ambientMode: false,

  playerEngine: "default",

  // manga reader (3D page-curl book mode is the default)
  mangaPageTurn: "curl",
  mangaReadingDirection: "rtl",
  mangaAutoTurnSec: 0,
  mangaVolumeTurn: true,
  mangaTapZones: true,

  // multi-source manga engine
  mangaSourcesInstalled: [],
  mangaSourcesPinned: [],
  mangaSourcesDisabled: [],
  mangaLangFilter: "all",
  mangaIncognito: false,
  mangaEInk: false,
  mangaGap: 8,
  mangaCrop: 0,
  mangaFit: "width",
  mangaDownloadQuality: "original",
  mangaDownloadParallel: 3,

  dsShaderMode: 0,
  dsDeband: false,
  dsOsdDuration: 1500,
  dsWatchLater: true,
  dsCursorAutohide: true,
  dsUiLanguage: "en",
  dsToast: true,
  dsVolumeBar: "vertical",
  dsCompactMode: false,
  dsShowShaderButton: true,
  dsShowSubEditButton: true,
  dsShowInfoButton: true,
  dsShowScreenshotButton: true,
  dsThumbnail: true,
  dsSubScale: 100,
  dsSubPos: 90,
  dsAudioDelay: 0,
  dsVolumeInit: 100,

  hideSpoilers: false,
  // adult content stays OFF by default — mixed in with normal results only
  // when the user turns it on in Settings › Content
  adultEcchi: false,

  defaultQuality: "auto",
  defaultSpeed: 1,
  autoplayNext: true,
  pauseHistory: false,
  audioLang: "sub",
  subLang: "english",
  subTranslateTo: "off",
  defaultServer: "auto",
  volBrightGestures: true,
  fullscreenSwipe: true,
  holdGesture: true,
  holdAction: "fast_forward",
  swipeSeek: true,
  seekRange: 90,
  doubleTapSeconds: 10,
  edgeZone: 0.3,
  holdSpeedRate: 2.0,
  holdSeekSeconds: 10,
  twoFingerTap: true,
  doubleTapSkip: true,
  showSkipButton: true,
  autoSkipIntro: false,
  autoPip: true,
  volumeBoost: false,
  videoFit: "fit",

  notifAnnouncements: true,
  notifNewEpisodes: true,
  notifAppUpdates: true,

  // bottom navigation (YTKACE tab parity: hide + reorder destinations)
  navTabs: [],

  subFontFamily: "Default",
  subFontWeight: "normal",
  subFontSize: 100,
  subVertical: 90,
  subOutline: 2,
  subBgOpacity: 25,
  subTextColor: "#ffffff",
  subOutlineColor: "#000000",
  subDelay: 0,

  dlWifiOnly: false,
  dlDefaultQuality: "1080p",
  dlParallel: 4,

  antiBlockDns: false,

  language: "en",

  profileName: "Guest",
  profileAvatar: "a01",

  haptics: true,
  discordRpc: false,
  shareWatching: false,
  backupFrequency: "never",
  backupIncludeList: true,
  lastBackupAt: null,

  phoenixServers: "",

  anilistClientId: "",
  anilistToken: "",
  anilistUserName: "",
  anilistAvatar: "",
  malClientId: "",
  malToken: "",
  malRefreshToken: "",
  malUserName: "",
  malAvatar: "",

  googleClientId: "",
  appleClientId: "",
  facebookAppId: "",
  loginProvider: "",
  loginName: "",
  loginEmail: "",
  loginPicture: "",
};
