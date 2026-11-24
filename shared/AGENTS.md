# `shared/` — Instrukce pro sdílenou KMP vrstvu

Tento modul obsahuje veškerou byznys logiku, modely, síťovou vrstvu, neutrální enginy doplňků, parsování a skórování streamů, offline download manager, databázi SQLDelight, backendy přehrávačů a vektorové ikony.

---

## 1. Architektura stavu (`KelpAppController.kt`)

- `KelpAppController` neobsahuje jeden monolitický `UiState`, ale granulární `StateFlow` proudy (`discoveryFeed`, `detailState`, `searchState`, `liveTvState`, `streamSearchState`, `streamPickerSortMode`, `activeStream`, `nextEpisodeTarget`, `mediaLists`, `mediaListItemsByListId`, `offlineDownloads`, `offlineLiveProgress`, `offlineStorageStats`, `appSettings`, `libraryStatusMessage`).
- Nastavení (`KelpAppSettings`), historie hledání (max 10 záznamů) a zdroje Živé TV se ukládají do SQLite tabulky `metadata_cache` s 10letým TTL.
- **Vyhledávání a deduplikace:** `rankAndMergeSearchResults` vždy deduplikuje podle klíče `"${type.name}_$id"`, protože TMDb sdílí stejná číselná ID mezi filmy a seriály.
- **Offline-first chování:** Při otevírání detailu, výběru další epizody i plnění Stream Pickeru má stažená lokální kopie (`sourceAddonId = "kelp_offline"`) vždy přednost.

---

## 2. Neutrální systém doplňků (`core/addon/`)

- Podporované protokoly (`AddonProtocolType`): `STREMIO_V3`, `DECLARATIVE_JSON`, `WEBDAV`, `LOCAL_DISK`.
- **Neporušitelné pravidlo:** Nikdy nepřidávej specifickou logiku, URL, hlavičky ani názvy konkrétních třetistranných hostingových služeb do kódu, komentářů ani testů.
- `AddonRegistryManager` při instalaci z URL automaticky rozlišuje deklarativní JSON manifest (obsahuje `manifest` + `search`/`streamUrl`) od Stremio v3 (`stremio://` nebo `manifest.json`).
- `DeclarativeJsonAddonResolver` zpracovává obecné pipeline kroky (`http`, `parallel`, `if`, `set`, `clear`, `assert`, `sha1`, `sha256`, `md5`, `md5crypt`, `base64_encode`/`decode`, `url_encode`/`decode`, `regex`, `replace`), extrakci XML/JSON/HTML-regex seznamů (`listElement`, `listPattern`, `itemFilter`, `excludeWhen`), stránkování (`maxPages`, `offset`, `limit`), řetězené šablonové filtry `{{var|f1|f2}}` a automatické opakování přihlášení při vypršení tokenu jak při resolve URL, tak při vyhledávání (viz [docs/ADDON_FORMAT.md](../docs/ADDON_FORMAT.md)).
- `AddonRegistryManager` při instalaci validuje deklarativní manifest přes `DeclarativeJsonAddonResolver.validateDefinition(...)`.

---

## 3. Parsování, filtrování a řazení streamů (`core/search/`)

- **`MediaTagParser.kt`:**
  - Používej přísné hranice slov (`LB`/`RB`) a před parsováním odstraňuj koncovku kontejneru (aby např. `.ts` nebylo omylem detekováno jako Telesync).
  - Pokud rozlišení, kvalitu, kodek nebo jazyk nelze spolehlivě určit z názvu, **vždy vrať `"?"`** (nikdy `"Auto"`).
  - Rozlišuj dabing od titulků (`CZ DAB`, `CZ+SK DAB`, `CZ+EN`, `SK DAB`, `EN • CZ TIT`, `MULTI`) a extrahuj `StreamSourceTier` (`REMUX`, `BLURAY`, `WEB_DL`, `WEB_RIP`, `BDRIP`, `HDTV`, `DVDRIP`, `CAM_TS`, `UNKNOWN`), HDR (`DV`, `HDR10+`, `HDR10`, `HDR`, `HLG`), video/audio kodeky a odhadovaný bitrate (`estimateBitrateMbps`).
- **`StreamProcessor.kt`:**
  - Odmítej nevideo přípony, víceepizodní balíky (`>2` díly) a nesprávná čísla epizod (`S01E10` při hledání `S01E01`), vyžaduj shodu tokenů názvu (Levenshtein `<= 1` pro délku `>= 5`), kontroluj římské číslice/pokračování a toleranci roku `±1`.
  - Jazykové skórování musí korektně hodnotit i kombinace typu `EN + CZ titulky` (`maxOf(audioLangScore, subLangScore)`).
  - `sortStreams` vždy připíná lokální kopii (`kelp_offline`) na první místo.
  - **Plánovaný bod rozšíření:** Na konci `processAndRank` a v `KelpAppController.openStreamSelectModal` jsou zachovány poznámky `TODO(auto-select)` pro budoucí automatický výběr streamu — nemazat.

---

## 4. Databáze SQLDelight (`core/storage/KelpRepository.kt`) a Synchronizace (`core/sync/`)

- Repozitář **nepoužívá `.sq` soubory** — schéma je definováno přímo přes `KelpDatabaseSchema` (`version = 3L`, 12 tabulek + 7 indexů: `user_profiles`, `watched_items`, `sync_queue`, `metadata_cache`, `installed_addons`, `watchlist_items`, `media_lists`, `media_list_items`, `offline_downloads`, `sync_tombstones`, `sync_peers`, `sync_remote_etags`).
- Veškerý přístup k DB chrání `dbLock`; všechna data jsou izolována per-profile (`profile_id`).
- Při změně schématu zvyš `version` a přidej bezestratovou migraci v `migrate(...)`.
- Periodické ukládání postupu každých 10 s nesmí zbytečně spouštět plný reload tabulek na UI vlákně ani odpalovat sync mutation hook.
- **Hybridní Zero-Knowledge Synchronizace (`core/sync/`):**
  - `SyncCrypto.kt`: z jednoho 256bitového `SyncKey` odvozuje doménově oddělené `vaultId`, `authToken`, `lanGroupHash` a lokální `encKey256` (AES-256-GCM + GZIP).
  - `SyncMergeEngine.kt`: čisté, deterministické LWW + 90denní tombstones sloučení napříč profily, `watched_items`, kolekcemi, doplňky (vynechává `LOCAL_DISK`), zdroji Živé TV (vynechává `isLocal`) a sdílenými nastaveními.
  - `LanSyncTransport` (`androidMain` / `jvmMain`): lehký `ServerSocket` HTTP/1.1 + UDP multicast/broadcast discovery + šifrované vzdálené otevření (`remote-open`, „Na TV“).
  - `RelaySyncClient.kt`: komunikace se slepou šifrovanou schránkou `sync-relay/` (per-device bloby s ETag cache + 5minutové jednorázové 6znakové párovací kódy).
  - `:shared` nesmí záviset na `androidx.tv.*` (zůstává neutrální pro `:androidApp` i `:mobileApp`).

---

## 5. Offline manažer a přehrávače (`core/offline/`, `core/player/`)

- **`OfflineDownloadManager`:** Podporuje obnovitelné progresivní HTTP stahování (`.part` + `Range`, re-resolve při `401/403/410`, atomické přejmenování) i HLS `.m3u8` (přepis lokálního `index.m3u8`), ukládá sidecary (`poster.jpg`, `backdrop.jpg`, `still.jpg`, `clearlogo.png`, max 8 titulků, kapitoly) a hlídá bezpečnostní rezervu `250 MiB` + uživatelský limit GB.
- **`ExoPlayerSurfaceBackend.android.kt` (`androidMain`):** Media3 `ExoPlayer` + `SurfaceView`, AFR (`surface.setFrameRate`), odolný `MediaCodecSelector` (vylučuje rozbité emulátorové kodeky a zkouší až 2× SW fallback).
- **`LibMpvJnaBackend.jvm.kt` (`jvmMain`):** JNA FFI k `libmpv`, vynucuje `LC_NUMERIC="C"`, přednačítá `libavcodec.so.62` (`RTLD_NOW | RTLD_GLOBAL`) na Linuxu, renderuje SW `1280×720 BGRA_8888` double-buffered do Skia `Bitmap` bez per-frame alokací, titulky kreslí přes Compose OSD ze `sub-text` (`sub-visibility=no`).

---

## 6. Sdílené UI utility (`ui/`) a testy

- **Ikony (`KelpIcons.kt`):** Nové ikony přidávej jako `Canvas` vektorové cesty do `KelpIconType` s `strokeWidth = (w * 0.095f).coerceAtLeast(1.6f)`.
- **Škálování (`UiScaleCalculator.kt`):** Zůstává čistá, bezstavová a deterministická funkce testovatelná v JVM unit testech.
- **Obrázky (`KelpThemeAndWidgets.kt`):** Dodržuj rozpočet `KelpImageMemoryCache` (`90` položek / `56 MiB`).
- **Testy:** Po každé změně v `shared/` spusť `./gradlew :shared:jvmTest` a pro novou parsovací, řadící, škálovací nebo DB logiku dopiš unit testy v `shared/src/commonTest` nebo `shared/src/jvmTest`.
