# KELP 2.0 — Kotlin Multiplatform Media Center

Neutral, open-source multi-platform media player and catalog aggregator built with **Kotlin Multiplatform (KMP)** and **Compose Multiplatform**, targeting **Android TV**, **Android Mobile**, **Linux**, and **Windows**.

## Architecture & Modules

- **`:shared`** — Multiplatform core & shared Compose UI:
  - **`page.kelp.core.model`** — Domain models (`Movie`, `TvShow`, `TvSeason`, `TvEpisode`, `WatchedItem`, `UpNextItem`, `AppProfile`, `LiveChannel`, `AppSettings`).
  - **`page.kelp.core.addon`** — Universal Addon & Resolver Architecture:
    - Abstract contracts: `CatalogProvider`, `StreamProvider`, `MediaSourceResolver`.
    - **Stremio Addon Protocol v3** (`StremioAddonClient`, `StremioManifest`, polymorphic resource descriptors, `/catalog`, `/meta`, `/stream` endpoints).
    - **HTTP / WebDAV Resolver** (`WebDavMediaSourceResolver` using RFC 4918 `PROPFIND` and Basic/Bearer auth).
    - **Local Disk Resolver** (`LocalDiskMediaSourceResolver` with automatic companion subtitle discovery).
    - **Declarative JSON Pipeline Resolver** (`DeclarativeJsonAddonResolver`).
    - **Dynamic Addon Registry** (`AddonRegistryManager`) with runtime installation, enabling/disabling, and priority ordering.
  - **`page.kelp.core.search`** — Intelligent Search Layer:
    - **`QueryNormalizer`** — Automatic diacritic stripping, release naming variants (dots, underscores, hyphens, brackets, compressed), year-prioritized vs. fallback buckets, leading article removal, and TMDb alias integration (`/alternative_titles` & `/translations`).
    - **`MediaTagParser` & `StreamProcessor`** — Resolution, codec, HDR, and language tag extraction, strict sequel/year/episode validation, Levenshtein fuzzy matching, and quality scoring.
    - **`ParallelStreamSearchOrchestrator`** — Concurrent querying of all active resolvers with instant streaming of deduplicated results into the UI via Kotlin `Flow<StreamSearchUpdate>`.
  - **`page.kelp.core.network`** — **TMDb API v3** (`TmdbApiClient`) and **Trakt.tv API v2** (`TraktApiClient` with OAuth2 Device Code Flow, scrobbling, and history sync).
  - **`page.kelp.core.storage`** — Multiplatform **SQLDelight / SQLite** persistence (`KelpStorageRepository`), multi-profile isolation, offline sync queue, and `UpNextCalculator`.
  - **`page.kelp.core.player`** — Multiplatform player contract (`MediaPlayerBackend`), external subtitle parser (`SRT`, `VTT`, `ASS`), automatic **Skip Intro** & **Outro / Auto-Next Episode** detector (`ChapterDetector`), **ExoPlayer (`SurfaceView`)** on Android/TV, **`libmpv` (JNA FFI)** on Desktop, and **Discord Rich Presence** IPC client.
  - **`page.kelp.core.onboarding`** — **QR Onboarding / Instant Blind Relay Sync** (`QrOnboardingSession`, `BlindRelayCrypto`, `InMemoryBlindRelayStore`, `BlindRelayClient`) using end-to-end `AES-256-GCM` encryption with `sessionId` AAD and one-time destructive reads.
- **`:androidApp`** — Android TV (`androidx.tv:tv-foundation`, `androidx.tv:tv-material`) & Android Mobile application with Leanback launcher support and native `SurfaceView` `Media3 ExoPlayer` rendering.
- **`:desktopApp`** — Windows & Linux Desktop application powered by Compose Multiplatform Desktop, `libmpv` JNA bindings, and Discord Rich Presence.

## Headless CLI Build Commands

```bash
# Run multiplatform unit tests
./gradlew :shared:jvmTest

# Build Android TV & Mobile APK
./gradlew :androidApp:assembleDebug

# Compile & package Desktop application (Linux / Windows)
./gradlew :desktopApp:compileKotlin
./gradlew :desktopApp:packageUberJarForCurrentOS
```
