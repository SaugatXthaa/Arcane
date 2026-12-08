/**
 * Interface localization — 7 languages (es, en, ja, pt, fr, it, de),
 * covering the bottom bar, tabs, settings, download sheet, manga reader and
 * the main home surfaces. Re-Otaku language set.
 */
import type { UI_LANGUAGE } from "./types";

type Dict = Record<string, string>;

const en: Dict = {
  // bottom bar / rail
  nav_home: "Home",
  nav_manga: "Manga",
  nav_schedule: "Schedule",
  nav_mylist: "My List",
  nav_downloads: "Downloads",
  nav_you: "You",
  // home
  home_trending: "Trending",
  home_new_episodes: "New episodes",
  home_popular: "Popular",
  home_top10: "Top 10 Anime",
  home_discover: "Discover more anime",
  home_history: "Watch History",
  home_all: "All",
  home_no_items: "No items found",
  // watch
  watch_add_to_list: "Add to list",
  watch_remove_from_list: "Remove from list",
  watch_audio: "Audio",
  watch_server: "Server",
  watch_download: "Download",
  watch_downloaded: "Downloaded",
  watch_share: "Share",
  watch_episodes: "Episodes",
  watch_watch_order: "Watch order",
  watch_more: "More like this",
  watch_auto: "Auto (best available)",
  watch_preparing: "Preparing servers…",
  watch_servers_auto: "Servers appear here automatically.",
  watch_starting: "Starting playback…",
  watch_show_less: "Show less",
  watch_more_info: "...more",
  watch_see_more: "See more",
  watch_watched: "Watched",
  watch_mark_watched: "Mark as watched",
  watch_mark_unwatched: "Mark as unwatched",
  watch_ep_options: "Episode options",
  // download sheet
  dl_title: "Download",
  dl_storage: "Storage",
  dl_internal: "Internal",
  dl_external: "External",
  dl_quality: "Download quality",
  dl_best: "Best available",
  dl_queue: "Queue",
  dl_queue_1: "This episode",
  dl_queue_5: "Next 5 episodes",
  dl_queue_season: "Entire season",
  dl_audio_pref: "Audio language",
  dl_subs_pref: "Subtitles", dl_both: "Both (multi)",
  dl_sub_off: "Off",
  dl_sub_orig: "Original",
  dl_start: "Download",
  dl_redownload: "Re-download",
  dl_delete: "Delete download",
  dl_all: "Download all",
  dl_queuing: "Queuing episodes…",
  dl_queued_toast: "Batch download queued",
  // downloads page
  dl_page_title: "Downloads",
  dl_empty: "Downloaded episodes will appear here.",
  dl_queued: "Queued",
  dl_preparing: "Preparing…",
  dl_downloading: "Downloading",
  dl_downloaded: "downloaded",
  dl_delete_confirm: "Delete Episodes",
  dl_delete_body: "Are you sure you want to delete the selected episode? This cannot be undone.",
  dl_delete_btn: "Delete",
  dl_removed: "Download removed",
  // manga
  manga_title: "Manga",
  manga_search: "Search manga",
  manga_popular: "Popular",
  manga_latest: "Latest updates",
  manga_rating: "Top rated",
  manga_all: "All",
  manga_manga: "Manga",
  manga_manhwa: "Manhwa",
  manga_continue: "Continue reading",
  manga_library: "Library",
  manga_chapters: "Chapters",
  manga_read: "Read",
  manga_add_library: "Add to library",
  manga_in_library: "In library",
  manga_empty: "Your manga library is empty.",
  manga_no_results: "No results",
  manga_loading: "Loading…",
  manga_chapter: "Chapter",
  manga_page: "Page",
  manga_next: "Next chapter",
  manga_prev: "Previous chapter",
  // profile
  profile_title: "Profile",
  profile_name: "Name",
  profile_avatar: "Avatar",
  profile_edit: "Edit profile",
  profile_save: "Save",
  profile_guest: "Guest",
  profile_anilist: "Connect AniList",
  profile_anilist_desc: "Optional sign-in that syncs your watch tracking.",
  profile_connected: "Connected",
  // settings
  settings_title: "Settings",
  settings_language: "Language",
  settings_language_desc: "Seven interface languages.",
  settings_network: "Network & DNS",
  settings_network_desc: "Anti-block DNS (Cloudflare 1.1.1.1) — off by default.",
  settings_anti_block: "Anti-block DNS (Cloudflare 1.1.1.1)",
  settings_anti_block_desc: "Built-in DNS-over-HTTPS to bypass domain blocks. Falls back to system DNS automatically.",
  settings_dns_test: "Test connection",
  settings_dns_testing: "Testing…",
  settings_dns_ok: "DNS-over-HTTPS working",
  settings_dns_fail: "DoH unreachable — using system DNS",
  settings_dl_quality: "Default download quality",
  settings_appearance: "Appearance",
  settings_content: "Content settings",
  settings_player: "Player settings",
  settings_subtitles: "Subtitles",
  settings_connections: "Connections",
  settings_downloads: "Downloads",
  settings_notifications: "Notifications",
  settings_backup: "Backup & restore",
  settings_about: "About",
  settings_experimental: "Experimental",
  settings_import: "Import & export",
  // misc
  common_cancel: "Cancel",
  common_close: "Close",
  common_retry: "Retry",
  common_watch_now: "Watch now",
};

const es: Dict = {
  nav_home: "Inicio", nav_manga: "Manga", nav_schedule: "Calendario", nav_mylist: "Mi lista", nav_downloads: "Descargas", nav_you: "Tú",
  home_trending: "Tendencias", home_new_episodes: "Nuevos episodios", home_popular: "Populares", home_top10: "Top 10 anime", home_discover: "Descubre más anime", home_history: "Historial", home_all: "Todo", home_no_items: "Sin resultados",
  watch_add_to_list: "Añadir a la lista", watch_remove_from_list: "Quitar de la lista", watch_audio: "Audio", watch_server: "Servidor", watch_download: "Descargar", watch_downloaded: "Descargado", watch_share: "Compartir", watch_episodes: "Episodios", watch_watch_order: "Orden de visionado", watch_more: "Te puede gustar", watch_auto: "Auto (mejor disponible)", watch_preparing: "Preparando servidores…", watch_servers_auto: "Los servidores aparecen automáticamente.", watch_starting: "Iniciando reproducción…", watch_show_less: "Mostrar menos", watch_more_info: "...más", watch_see_more: "Ver más", watch_watched: "Visto", watch_mark_watched: "Marcar como visto", watch_mark_unwatched: "Marcar como no visto", watch_ep_options: "Opciones del episodio",
  dl_title: "Descarga", dl_storage: "Almacenamiento", dl_internal: "Interno", dl_external: "Externo", dl_quality: "Calidad de descarga", dl_best: "Mejor disponible", dl_queue: "Cola", dl_queue_1: "Este episodio", dl_queue_5: "Siguientes 5", dl_queue_season: "Temporada completa", dl_audio_pref: "Idioma del audio", dl_subs_pref: "Subtítulos", dl_both: "Ambos (multi)", dl_sub_off: "Sin subtítulos", dl_sub_orig: "Original", dl_start: "Descargar", dl_redownload: "Volver a descargar", dl_delete: "Eliminar descarga", dl_all: "Descargar todo", dl_queuing: "Encolando episodios…", dl_queued_toast: "Descarga por lotes en cola",
  dl_page_title: "Descargas", dl_empty: "Los episodios descargados aparecerán aquí.", dl_queued: "En cola", dl_preparing: "Preparando…", dl_downloading: "Descargando", dl_downloaded: "descargado", dl_delete_confirm: "Eliminar episodios", dl_delete_body: "¿Seguro que quieres eliminar el episodio? No se puede deshacer.", dl_delete_btn: "Eliminar", dl_removed: "Descarga eliminada",
  manga_title: "Manga", manga_search: "Buscar manga", manga_popular: "Populares", manga_latest: "Últimas novedades", manga_rating: "Mejor valorados", manga_all: "Todo", manga_manga: "Manga", manga_manhwa: "Manhwa", manga_continue: "Seguir leyendo", manga_library: "Biblioteca", manga_chapters: "Capítulos", manga_read: "Leer", manga_add_library: "Añadir a la biblioteca", manga_in_library: "En la biblioteca", manga_empty: "Tu biblioteca de manga está vacía.", manga_no_results: "Sin resultados", manga_loading: "Cargando…", manga_chapter: "Capítulo", manga_page: "Página", manga_next: "Capítulo siguiente", manga_prev: "Capítulo anterior",
  profile_title: "Perfil", profile_name: "Nombre", profile_avatar: "Avatar", profile_edit: "Editar perfil", profile_save: "Guardar", profile_guest: "Invitado", profile_anilist: "Conectar AniList", profile_anilist_desc: "Inicio opcional que sincroniza tu seguimiento.", profile_connected: "Conectado",
  settings_title: "Ajustes", settings_language: "Idioma", settings_language_desc: "Siete idiomas de interfaz.", settings_network: "Red y DNS", settings_network_desc: "DNS anti-bloqueo (Cloudflare 1.1.1.1): desactivado por defecto.", settings_anti_block: "DNS anti-bloqueo (Cloudflare 1.1.1.1)", settings_anti_block_desc: "DNS-over-HTTPS integrado para saltar bloqueos. Respaldo automático al DNS del sistema.", settings_dns_test: "Probar conexión", settings_dns_testing: "Probando…", settings_dns_ok: "DNS-over-HTTPS funciona", settings_dns_fail: "DoH no disponible — usando el DNS del sistema", settings_dl_quality: "Calidad de descarga por defecto", settings_appearance: "Apariencia", settings_content: "Contenido", settings_player: "Reproductor", settings_subtitles: "Subtítulos", settings_connections: "Cuentas", settings_downloads: "Descargas", settings_notifications: "Notificaciones", settings_backup: "Copia y restauración", settings_about: "Acerca de", settings_experimental: "Experimental", settings_import: "Importar y exportar",
  common_cancel: "Cancelar", common_close: "Cerrar", common_retry: "Reintentar", common_watch_now: "Ver ahora",
};

const ja: Dict = {
  nav_home: "ホーム", nav_manga: "漫画", nav_schedule: "放送予定", nav_mylist: "マイリスト", nav_downloads: "ダウンロード", nav_you: "あなた",
  home_trending: "急上昇", home_new_episodes: "新エピソード", home_popular: "人気", home_top10: "トップ10アニメ", home_discover: "その他のアニメ", home_history: "視聴履歴", home_all: "すべて", home_no_items: "結果なし",
  watch_add_to_list: "リストに追加", watch_remove_from_list: "リストから削除", watch_audio: "音声", watch_server: "サーバー", watch_download: "ダウンロード", watch_downloaded: "済み", watch_share: "共有", watch_episodes: "エピソード", watch_watch_order: "視聴順", watch_more: "関連作品", watch_auto: "自動（最適）", watch_preparing: "サーバーを準備中…", watch_servers_auto: "サーバーは自動的に表示されます。", watch_starting: "再生を開始中…", watch_show_less: "折りたたむ", watch_more_info: "...続き", watch_see_more: "続きを見る", watch_watched: "視聴済み", watch_mark_watched: "視聴済みにする", watch_mark_unwatched: "未視聴にする", watch_ep_options: "エピソード設定",
  dl_title: "ダウンロード", dl_storage: "保存先", dl_internal: "内部", dl_external: "外部", dl_quality: "画質", dl_best: "最適", dl_queue: "キュー", dl_queue_1: "このエピソード", dl_queue_5: "次の5話", dl_queue_season: "シーズン全話", dl_audio_pref: "音声言語", dl_subs_pref: "字幕", dl_both: "両方 (マルチ)", dl_sub_off: "オフ", dl_sub_orig: "オリジナル", dl_start: "ダウンロード", dl_redownload: "再ダウンロード", dl_delete: "削除", dl_all: "すべてダウンロード", dl_queuing: "キューに追加中…", dl_queued_toast: "一括ダウンロードを追加しました",
  dl_page_title: "ダウンロード", dl_empty: "ダウンロードしたエピソードはここに出ます。", dl_queued: "待機中", dl_preparing: "準備中…", dl_downloading: "ダウンロード中", dl_downloaded: "完了", dl_delete_confirm: "削除", dl_delete_body: "このエピソードを削除しますか？元に戻せません。", dl_delete_btn: "削除", dl_removed: "削除しました",
  manga_title: "漫画", manga_search: "漫画を検索", manga_popular: "人気", manga_latest: "最新更新", manga_rating: "評価順", manga_all: "すべて", manga_manga: "漫画", manga_manhwa: "マンファ", manga_continue: "続きを読む", manga_library: "ライブラリ", manga_chapters: "章", manga_read: "読む", manga_add_library: "ライブラリに追加", manga_in_library: "追加済み", manga_empty: "ライブラリは空です。", manga_no_results: "結果なし", manga_loading: "読み込み中…", manga_chapter: "第", manga_page: "ページ", manga_next: "次の章", manga_prev: "前の章",
  profile_title: "プロフィール", profile_name: "名前", profile_avatar: "アバター", profile_edit: "編集", profile_save: "保存", profile_guest: "ゲスト", profile_anilist: "AniListと連携", profile_anilist_desc: "視聴記録を同期（任意）。", profile_connected: "連携済み",
  settings_title: "設定", settings_language: "言語", settings_language_desc: "7つの表示言語。", settings_network: "ネットワークとDNS", settings_network_desc: "アンチブロックDNS（Cloudflare 1.1.1.1）— 既定でオフ。", settings_anti_block: "アンチブロックDNS（Cloudflare 1.1.1.1）", settings_anti_block_desc: "内蔵DNS-over-HTTPSでブロックを回避。自動でシステムDNSに切替。", settings_dns_test: "接続テスト", settings_dns_testing: "テスト中…", settings_dns_ok: "DNS-over-HTTPS は動作中", settings_dns_fail: "DoH不可 — システムDNSを使用", settings_dl_quality: "既定のダウンロード画質", settings_appearance: "外観", settings_content: "コンテンツ", settings_player: "プレイヤー", settings_subtitles: "字幕", settings_connections: "連携", settings_downloads: "ダウンロード", settings_notifications: "通知", settings_backup: "バックアップ", settings_about: "情報", settings_experimental: "実験的", settings_import: "読み込みと書き出し",
  common_cancel: "キャンセル", common_close: "閉じる", common_retry: "再試行", common_watch_now: "再生",
};

const pt: Dict = {
  nav_home: "Início", nav_manga: "Mangá", nav_schedule: "Programação", nav_mylist: "Minha lista", nav_downloads: "Downloads", nav_you: "Você",
  home_trending: "Em alta", home_new_episodes: "Novos episódios", home_popular: "Populares", home_top10: "Top 10 animes", home_discover: "Descubra mais animes", home_history: "Histórico", home_all: "Tudo", home_no_items: "Nada encontrado",
  watch_add_to_list: "Adicionar à lista", watch_remove_from_list: "Remover da lista", watch_audio: "Áudio", watch_server: "Servidor", watch_download: "Baixar", watch_downloaded: "Baixado", watch_share: "Compartilhar", watch_episodes: "Episódios", watch_watch_order: "Ordem de exibição", watch_more: "Semelhantes", watch_auto: "Auto (melhor)", watch_preparing: "Preparando servidores…", watch_servers_auto: "Os servidores aparecem automaticamente.", watch_starting: "Iniciando reprodução…", watch_show_less: "Mostrar menos", watch_more_info: "...mais", watch_see_more: "Ver mais", watch_watched: "Assistido", watch_mark_watched: "Marcar como assistido", watch_mark_unwatched: "Marcar como não assistido", watch_ep_options: "Opções do episódio",
  dl_title: "Download", dl_storage: "Armazenamento", dl_internal: "Interno", dl_external: "Externo", dl_quality: "Qualidade", dl_best: "Melhor disponível", dl_queue: "Fila", dl_queue_1: "Este episódio", dl_queue_5: "Próximos 5", dl_queue_season: "Temporada completa", dl_audio_pref: "Idioma do áudio", dl_subs_pref: "Legendas", dl_both: "Ambos (multi)", dl_sub_off: "Desativado", dl_sub_orig: "Original", dl_start: "Baixar", dl_redownload: "Baixar novamente", dl_delete: "Excluir download", dl_all: "Baixar tudo", dl_queuing: "Adicionando à fila…", dl_queued_toast: "Download em lote na fila",
  dl_page_title: "Downloads", dl_empty: "Os episódios baixados aparecerão aqui.", dl_queued: "Na fila", dl_preparing: "Preparando…", dl_downloading: "Baixando", dl_downloaded: "baixado", dl_delete_confirm: "Excluir episódios", dl_delete_body: "Excluir o episódio selecionado? Isso não pode ser desfeito.", dl_delete_btn: "Excluir", dl_removed: "Download excluído",
  manga_title: "Mangá", manga_search: "Buscar mangá", manga_popular: "Populares", manga_latest: "Atualizações", manga_rating: "Melhor avaliados", manga_all: "Tudo", manga_manga: "Mangá", manga_manhwa: "Manhwa", manga_continue: "Continuar lendo", manga_library: "Biblioteca", manga_chapters: "Capítulos", manga_read: "Ler", manga_add_library: "Adicionar à biblioteca", manga_in_library: "Na biblioteca", manga_empty: "Sua biblioteca está vazia.", manga_no_results: "Sem resultados", manga_loading: "Carregando…", manga_chapter: "Capítulo", manga_page: "Página", manga_next: "Próximo capítulo", manga_prev: "Capítulo anterior",
  profile_title: "Perfil", profile_name: "Nome", profile_avatar: "Avatar", profile_edit: "Editar perfil", profile_save: "Salvar", profile_guest: "Convidado", profile_anilist: "Conectar AniList", profile_anilist_desc: "Login opcional que sincroniza seu progresso.", profile_connected: "Conectado",
  settings_title: "Configurações", settings_language: "Idioma", settings_language_desc: "Sete idiomas de interface.", settings_network: "Rede e DNS", settings_network_desc: "DNS anti-bloqueio (Cloudflare 1.1.1.1) — desativado por padrão.", settings_anti_block: "DNS anti-bloqueio (Cloudflare 1.1.1.1)", settings_anti_block_desc: "DNS-over-HTTPS integrado para evitar bloqueios. Volta ao DNS do sistema automaticamente.", settings_dns_test: "Testar conexão", settings_dns_testing: "Testando…", settings_dns_ok: "DNS-over-HTTPS funcionando", settings_dns_fail: "DoH indisponível — usando DNS do sistema", settings_dl_quality: "Qualidade de download padrão", settings_appearance: "Aparência", settings_content: "Conteúdo", settings_player: "Player", settings_subtitles: "Legendas", settings_connections: "Contas", settings_downloads: "Downloads", settings_notifications: "Notificações", settings_backup: "Backup e restauração", settings_about: "Sobre", settings_experimental: "Experimental", settings_import: "Importar e exportar",
  common_cancel: "Cancelar", common_close: "Fechar", common_retry: "Tentar de novo", common_watch_now: "Assistir",
};

const fr: Dict = {
  nav_home: "Accueil", nav_manga: "Manga", nav_schedule: "Planning", nav_mylist: "Ma liste", nav_downloads: "Téléchargements", nav_you: "Vous",
  home_trending: "Tendances", home_new_episodes: "Nouveaux épisodes", home_popular: "Populaires", home_top10: "Top 10 anime", home_discover: "Découvrir plus d'animes", home_history: "Historique", home_all: "Tout", home_no_items: "Aucun résultat",
  watch_add_to_list: "Ajouter à la liste", watch_remove_from_list: "Retirer de la liste", watch_audio: "Audio", watch_server: "Serveur", watch_download: "Télécharger", watch_downloaded: "Téléchargé", watch_share: "Partager", watch_episodes: "Épisodes", watch_watch_order: "Ordre de visionnage", watch_more: "Similaires", watch_auto: "Auto (meilleur)", watch_preparing: "Préparation des serveurs…", watch_servers_auto: "Les serveurs apparaissent automatiquement.", watch_starting: "Démarrage de la lecture…", watch_show_less: "Afficher moins", watch_more_info: "...plus", watch_see_more: "Voir plus", watch_watched: "Vu", watch_mark_watched: "Marquer comme vu", watch_mark_unwatched: "Marquer comme non vu", watch_ep_options: "Options de l'épisode",
  dl_title: "Téléchargement", dl_storage: "Stockage", dl_internal: "Interne", dl_external: "Externe", dl_quality: "Qualité", dl_best: "Meilleure disponible", dl_queue: "File", dl_queue_1: "Cet épisode", dl_queue_5: "5 suivants", dl_queue_season: "Saison complète", dl_audio_pref: "Langue audio", dl_subs_pref: "Sous-titres", dl_both: "Les deux (multi)", dl_sub_off: "Désactivés", dl_sub_orig: "Originaux", dl_start: "Télécharger", dl_redownload: "Retélécharger", dl_delete: "Supprimer", dl_all: "Tout télécharger", dl_queuing: "Mise en file…", dl_queued_toast: "Téléchargement groupé en file",
  dl_page_title: "Téléchargements", dl_empty: "Les épisodes téléchargés apparaîtront ici.", dl_queued: "En file", dl_preparing: "Préparation…", dl_downloading: "Téléchargement", dl_downloaded: "téléchargé", dl_delete_confirm: "Supprimer les épisodes", dl_delete_body: "Supprimer l'épisode sélectionné ? Action irréversible.", dl_delete_btn: "Supprimer", dl_removed: "Téléchargement supprimé",
  manga_title: "Manga", manga_search: "Rechercher un manga", manga_popular: "Populaires", manga_latest: "Dernières sorties", manga_rating: "Mieux notés", manga_all: "Tout", manga_manga: "Manga", manga_manhwa: "Manhwa", manga_continue: "Continuer la lecture", manga_library: "Bibliothèque", manga_chapters: "Chapitres", manga_read: "Lire", manga_add_library: "Ajouter à la bibliothèque", manga_in_library: "Dans la bibliothèque", manga_empty: "Votre bibliothèque est vide.", manga_no_results: "Aucun résultat", manga_loading: "Chargement…", manga_chapter: "Chapitre", manga_page: "Page", manga_next: "Chapitre suivant", manga_prev: "Chapitre précédent",
  profile_title: "Profil", profile_name: "Nom", profile_avatar: "Avatar", profile_edit: "Modifier le profil", profile_save: "Enregistrer", profile_guest: "Invité", profile_anilist: "Connecter AniList", profile_anilist_desc: "Connexion optionnelle qui synchronise votre suivi.", profile_connected: "Connecté",
  settings_title: "Paramètres", settings_language: "Langue", settings_language_desc: "Sept langues d'interface.", settings_network: "Réseau et DNS", settings_network_desc: "DNS anti-blocage (Cloudflare 1.1.1.1) — désactivé par défaut.", settings_anti_block: "DNS anti-blocage (Cloudflare 1.1.1.1)", settings_anti_block_desc: "DNS-over-HTTPS intégré pour contourner les blocages. Repli automatique sur le DNS système.", settings_dns_test: "Tester la connexion", settings_dns_testing: "Test…", settings_dns_ok: "DNS-over-HTTPS opérationnel", settings_dns_fail: "DoH indisponible — DNS système utilisé", settings_dl_quality: "Qualité de téléchargement par défaut", settings_appearance: "Apparence", settings_content: "Contenu", settings_player: "Lecteur", settings_subtitles: "Sous-titres", settings_connections: "Comptes", settings_downloads: "Téléchargements", settings_notifications: "Notifications", settings_backup: "Sauvegarde", settings_about: "À propos", settings_experimental: "Expérimental", settings_import: "Importer et exporter",
  common_cancel: "Annuler", common_close: "Fermer", common_retry: "Réessayer", common_watch_now: "Regarder",
};

const it: Dict = {
  nav_home: "Home", nav_manga: "Manga", nav_schedule: "Programma", nav_mylist: "La mia lista", nav_downloads: "Download", nav_you: "Tu",
  home_trending: "Tendenze", home_new_episodes: "Nuovi episodi", home_popular: "Popolari", home_top10: "Top 10 anime", home_discover: "Scopri altri anime", home_history: "Cronologia", home_all: "Tutto", home_no_items: "Nessun risultato",
  watch_add_to_list: "Aggiungi alla lista", watch_remove_from_list: "Rimuovi dalla lista", watch_audio: "Audio", watch_server: "Server", watch_download: "Scarica", watch_downloaded: "Scaricato", watch_share: "Condividi", watch_episodes: "Episodi", watch_watch_order: "Ordine di visione", watch_more: "Simili", watch_auto: "Auto (migliore)", watch_preparing: "Preparazione dei server…", watch_servers_auto: "I server appaiono automaticamente.", watch_starting: "Avvio della riproduzione…", watch_show_less: "Mostra meno", watch_more_info: "...altro", watch_see_more: "Vedi altro", watch_watched: "Visto", watch_mark_watched: "Segna come visto", watch_mark_unwatched: "Segna come non visto", watch_ep_options: "Opzioni episodio",
  dl_title: "Download", dl_storage: "Memoria", dl_internal: "Interna", dl_external: "Esterna", dl_quality: "Qualità", dl_best: "Migliore disponibile", dl_queue: "Coda", dl_queue_1: "Questo episodio", dl_queue_5: "Prossimi 5", dl_queue_season: "Stagione completa", dl_audio_pref: "Lingua audio", dl_subs_pref: "Sottotitoli", dl_both: "Entrambi (multi)", dl_sub_off: "Disattivati", dl_sub_orig: "Originali", dl_start: "Scarica", dl_redownload: "Riscarica", dl_delete: "Elimina download", dl_all: "Scarica tutto", dl_queuing: "Accodamento…", dl_queued_toast: "Download in blocco in coda",
  dl_page_title: "Download", dl_empty: "Gli episodi scaricati appariranno qui.", dl_queued: "In coda", dl_preparing: "Preparazione…", dl_downloading: "Scaricamento", dl_downloaded: "scaricato", dl_delete_confirm: "Elimina episodi", dl_delete_body: "Eliminare l'episodio selezionato? Non è annullabile.", dl_delete_btn: "Elimina", dl_removed: "Download eliminato",
  manga_title: "Manga", manga_search: "Cerca manga", manga_popular: "Popolari", manga_latest: "Ultimi aggiornamenti", manga_rating: "Più votati", manga_all: "Tutto", manga_manga: "Manga", manga_manhwa: "Manhwa", manga_continue: "Continua a leggere", manga_library: "Libreria", manga_chapters: "Capitoli", manga_read: "Leggi", manga_add_library: "Aggiungi alla libreria", manga_in_library: "Nella libreria", manga_empty: "La tua libreria è vuota.", manga_no_results: "Nessun risultato", manga_loading: "Caricamento…", manga_chapter: "Capitolo", manga_page: "Pagina", manga_next: "Capitolo successivo", manga_prev: "Capitolo precedente",
  profile_title: "Profilo", profile_name: "Nome", profile_avatar: "Avatar", profile_edit: "Modifica profilo", profile_save: "Salva", profile_guest: "Ospite", profile_anilist: "Collega AniList", profile_anilist_desc: "Accesso opzionale che sincronizza i tuoi progressi.", profile_connected: "Collegato",
  settings_title: "Impostazioni", settings_language: "Lingua", settings_language_desc: "Sette lingue dell'interfaccia.", settings_network: "Rete e DNS", settings_network_desc: "DNS anti-blocco (Cloudflare 1.1.1.1) — disattivato per impostazione predefinita.", settings_anti_block: "DNS anti-blocco (Cloudflare 1.1.1.1)", settings_anti_block_desc: "DNS-over-HTTPS integrato per aggirare i blocchi. Ripiego automatico sul DNS di sistema.", settings_dns_test: "Prova connessione", settings_dns_testing: "Verifica…", settings_dns_ok: "DNS-over-HTTPS attivo", settings_dns_fail: "DoH non disponibile — DNS di sistema in uso", settings_dl_quality: "Qualità di download predefinita", settings_appearance: "Aspetto", settings_content: "Contenuti", settings_player: "Lettore", settings_subtitles: "Sottotitoli", settings_connections: "Account", settings_downloads: "Download", settings_notifications: "Notifiche", settings_backup: "Backup e ripristino", settings_about: "Informazioni", settings_experimental: "Sperimentale", settings_import: "Importa ed esporta",
  common_cancel: "Annulla", common_close: "Chiudi", common_retry: "Riprova", common_watch_now: "Guarda",
};

const de: Dict = {
  nav_home: "Start", nav_manga: "Manga", nav_schedule: "Zeitplan", nav_mylist: "Meine Liste", nav_downloads: "Downloads", nav_you: "Du",
  home_trending: "Trends", home_new_episodes: "Neue Folgen", home_popular: "Beliebt", home_top10: "Top-10-Anime", home_discover: "Mehr Anime entdecken", home_history: "Verlauf", home_all: "Alle", home_no_items: "Keine Ergebnisse",
  watch_add_to_list: "Zur Liste hinzufügen", watch_remove_from_list: "Aus Liste entfernen", watch_audio: "Ton", watch_server: "Server", watch_download: "Herunterladen", watch_downloaded: "Geladen", watch_share: "Teilen", watch_episodes: "Folgen", watch_watch_order: "Reihenfolge", watch_more: "Ähnliche", watch_auto: "Auto (beste)", watch_preparing: "Server werden vorbereitet…", watch_servers_auto: "Server erscheinen automatisch.", watch_starting: "Wiedergabe startet…", watch_show_less: "Weniger anzeigen", watch_more_info: "...mehr", watch_see_more: "Mehr ansehen", watch_watched: "Gesehen", watch_mark_watched: "Als gesehen markieren", watch_mark_unwatched: "Als ungesehen markieren", watch_ep_options: "Folgenoptionen",
  dl_title: "Download", dl_storage: "Speicher", dl_internal: "Intern", dl_external: "Extern", dl_quality: "Qualität", dl_best: "Beste verfügbar", dl_queue: "Warteschlange", dl_queue_1: "Diese Folge", dl_queue_5: "Nächste 5", dl_queue_season: "Ganze Staffel", dl_audio_pref: "Tonsprache", dl_subs_pref: "Untertitel", dl_both: "Beide (multi)", dl_sub_off: "Aus", dl_sub_orig: "Original", dl_start: "Herunterladen", dl_redownload: "Erneut laden", dl_delete: "Download löschen", dl_all: "Alle herunterladen", dl_queuing: "Warteschlange…", dl_queued_toast: "Stapel-Download in Warteschlange",
  dl_page_title: "Downloads", dl_empty: "Heruntergeladene Folgen erscheinen hier.", dl_queued: "In Warteschlange", dl_preparing: "Vorbereitung…", dl_downloading: "Lädt", dl_downloaded: "geladen", dl_delete_confirm: "Folgen löschen", dl_delete_body: "Ausgewählte Folge löschen? Das kann nicht rückgängig gemacht werden.", dl_delete_btn: "Löschen", dl_removed: "Download entfernt",
  manga_title: "Manga", manga_search: "Manga suchen", manga_popular: "Beliebt", manga_latest: "Neueste Updates", manga_rating: "Bestbewertet", manga_all: "Alle", manga_manga: "Manga", manga_manhwa: "Manhwa", manga_continue: "Weiterlesen", manga_library: "Bibliothek", manga_chapters: "Kapitel", manga_read: "Lesen", manga_add_library: "Zur Bibliothek", manga_in_library: "In Bibliothek", manga_empty: "Deine Bibliothek ist leer.", manga_no_results: "Keine Ergebnisse", manga_loading: "Lädt…", manga_chapter: "Kapitel", manga_page: "Seite", manga_next: "Nächstes Kapitel", manga_prev: "Vorheriges Kapitel",
  profile_title: "Profil", profile_name: "Name", profile_avatar: "Avatar", profile_edit: "Profil bearbeiten", profile_save: "Speichern", profile_guest: "Gast", profile_anilist: "AniList verbinden", profile_anilist_desc: "Optionale Anmeldung, die deinen Fortschritt synchronisiert.", profile_connected: "Verbunden",
  settings_title: "Einstellungen", settings_language: "Sprache", settings_language_desc: "Sieben Sprachen für die Oberfläche.", settings_network: "Netzwerk & DNS", settings_network_desc: "Anti-Block-DNS (Cloudflare 1.1.1.1) — standardmäßig aus.", settings_anti_block: "Anti-Block-DNS (Cloudflare 1.1.1.1)", settings_anti_block_desc: "Integriertes DNS-over-HTTPS umgeht Sperren. Automatischer Fallback auf System-DNS.", settings_dns_test: "Verbindung testen", settings_dns_testing: "Teste…", settings_dns_ok: "DNS-over-HTTPS aktiv", settings_dns_fail: "DoH nicht erreichbar — System-DNS aktiv", settings_dl_quality: "Standard-Downloadqualität", settings_appearance: "Erscheinungsbild", settings_content: "Inhalte", settings_player: "Player", settings_subtitles: "Untertitel", settings_connections: "Konten", settings_downloads: "Downloads", settings_notifications: "Benachrichtigungen", settings_backup: "Backup & Wiederherstellung", settings_about: "Über", settings_experimental: "Experimentell", settings_import: "Import & Export",
  common_cancel: "Abbrechen", common_close: "Schließen", common_retry: "Erneut versuchen", common_watch_now: "Ansehen",
};

const DICTS: Record<UI_LANGUAGE, Dict> = { en, es, ja, pt, fr, it, de };

/** Translate a key in the active language; falls back to English, then the key. */
export function tFor(lang: UI_LANGUAGE): (key: string) => string {
  const d = DICTS[lang] || en;
  return (key: string) => d[key] ?? en[key] ?? key;
}

export function translate(lang: UI_LANGUAGE, key: string): string {
  return tFor(lang)(key);
}

/** The 48 built-in avatar set (Re-Otaku parity: 48 avatars at first launch). */
export const AVATAR_SET: string[] = [
  "a01","a02","a03","a04","a05","a06","a07","a08","a09","a10","a11","a12",
  "b01","b02","b03","b04","b05","b06","b07","b08","b09","b10","b11","b12",
  "c01","c02","c03","c04","c05","c06","c07","c08","c09","c10","c11","c12",
  "d01","d02","d03","d04","d05","d06","d07","d08","d09","d10","d11","d12",
];

const AVATAR_EMOJI: Record<string, string> = {
  a01:"🦊",a02:"🐱",a03:"🐼",a04:"🐸",a05:"🦉",a06:"🐺",a07:"🦝",a08:"🐯",a09:"🐰",a10:"🐻",a11:"🐨",a12:"🦁",
  b01:"🌸",b02:"🔥",b03:"⚡",b04:"🌙",b05:"⭐",b06:"☄️",b07:"🌊",b08:"🍃",b09:"🌹",b10:"🍀",b11:"🍁",b12:"🌻",
  c01:"🍅",c02:"🍜",c03:"🍡",c04:"🍙",c05:"🍵",c06:"🍱",c07:"🍧",c08:"🥟",c09:"🍓",c10:"🍡",c11:"🥠",c12:"🍥",
  d01:"🎴",d02:"🕹️",d03:"🎧",d04:"🎮",d05:"📼",d06:"🎯",d07:"🥷",d08:"🧲",d09:"💎",d10:"🚀",d11:"🛡️",d12:"👑",
};

export function avatarEmoji(id: string): string {
  return AVATAR_EMOJI[id] || "🦊";
}

const AVATAR_BG: string[] = [
  "linear-gradient(135deg,#e53935,#ffb300)","linear-gradient(135deg,#8e24aa,#3949ab)","linear-gradient(135deg,#00897b,#7cb342)",
  "linear-gradient(135deg,#f4511e,#d81b60)","linear-gradient(135deg,#1e88e5,#00acc1)","linear-gradient(135deg,#5e35b1,#d81b60)",
  "linear-gradient(135deg,#43a047,#fdd835)","linear-gradient(135deg,#fb8c00,#e53935)","linear-gradient(135deg,#3949ab,#00acc1)",
  "linear-gradient(135deg,#d81b60,#8e24aa)","linear-gradient(135deg,#00acc1,#43a047)","linear-gradient(135deg,#f4511e,#fb8c00)",
];

export function avatarBackground(id: string): string {
  const n = AVATAR_SET.indexOf(id) >= 0 ? AVATAR_SET.indexOf(id) : 0;
  return AVATAR_BG[n % AVATAR_BG.length];
}

/** MangaDex translated languages chosen per interface language. */
export function mangaLangsFor(lang: UI_LANGUAGE): string[] {
  const map: Record<UI_LANGUAGE, string[]> = {
    en: ["en"], es: ["es-la","es","en"], ja: ["ja","en"], pt: ["pt-br","pt","en"],
    fr: ["fr","en"], it: ["it","en"], de: ["de","en"],
  };
  return map[lang] || ["en"];
}
