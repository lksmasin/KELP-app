# KELP — Instrukce pro AI agenty

Tento dokument (společně s modulovými soubory `shared/AGENTS.md`, `androidApp/AGENTS.md`, `mobileApp/AGENTS.md`, `desktopApp/AGENTS.md` a designovou specifikací [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md)) je závazným technickým a designovým manuálem pro všechny AI agenty pracující na projektu **KELP**.

---

## 1. Přehled projektu a technologický stack

**KELP** (*Kelp Entertains Lazy People*) je moderní, neutrální open-source mediální centrum pro **Android TV**, **Android telefony a tablety**, **Linux** a **Windows** postavené na **Kotlin Multiplatform (KMP)** a **Compose Multiplatform**.

| Technologie | Verze / Konfigurace |
| --- | --- |
| Kotlin / KMP | `2.4.21` |
| Compose Multiplatform | `1.12.2` (Material3 `1.12.0-alpha03`) |
| Android TV UI | `androidx.tv:tv-material:1.1.0`, `androidx.tv:tv-foundation:1.0.0` (pouze v `:androidApp`) |
| Android Mobile UI | Material 3 + CameraX `1.4.2` + ZXing `3.5.3` + Media3 Session `1.11.1` (pouze v `:mobileApp`) |
| Android Gradle Plugin / Gradle | AGP `9.1.1` / Gradle `9.5.1` (`JDK 21+`, `jvmTarget = 17` pro Android) |
| Android SDK | `compileSdk = 37`, `targetSdk = 37`, `minSdk = 29` |
| Android aplikace ID / Verze | Sdílené `applicationId = "page.kelp"`, unikátní `versionCode`: Mobile `base*10+1` (`70001`), TV `base*10+2` (`70002`), `versionName = "7.0.0-beta.1"` (zdroj pravdy: `gradle.properties` + `KelpVersion.kt`) |
| Síť / Serializace / Korutiny | Ktor `3.6.1` (`CIO` + `OkHttp`), `kotlinx-serialization 1.12.0`, `kotlinx-coroutines 1.11.0` |
| Databáze | SQLDelight `2.4.1` (`sqlite-jdbc 3.50.1.0` na JVM, `android-driver` na Androidu), raw schema v5 (16 tabulek) bez `.sq` souborů |
| Přehrávače | Android TV & Mobile: `Media3 / ExoPlayer 1.11.1` (`SurfaceView` + AFR / MediaSession / PiP); Desktop: `libmpv` přes `JNA 5.19.1` |
| Synchronizace | Hybridní E2EE (AES-256-GCM + GZIP): LAN P2P (`ServerSocket` + UDP discovery + „Na TV“) + Zero-Knowledge Cloudflare Worker Relay (`sync-relay/`) |

---

## 2. Neporušitelná pravidla (Hard Constraints)

1. **Přísně neutrální open-source architektura:**
   - V celém repozitáři (kód, komentáře, testy, dokumentace, UI texty, defaultní hodnoty) **nesmí být natvrdo napojené ani zmiňované žádné konkrétní třetistranné hostingové nebo obsahové služby**.
   - Veškeré zdroje médií musí fungovat výhradně přes obecné otevřené protokoly (`STREMIO_V3`, `DECLARATIVE_JSON`, `WEBDAV`, `LOCAL_DISK`, `M3U`, `XTREAM`, `XMLTV EPG`).
2. **Žádné textové/grafické emoji:**
   - Nikde v UI, kódu ani dokumentaci nepoužívejte barevné/grafické emoji znaky.
   - Pro všechny ikony používejte výhradně vektorové Canvas ikony `KelpIcon(icon = KelpIconType.XXX)` ze souboru `shared/src/commonMain/kotlin/page/kelp/ui/KelpIcons.kt`. Pokud ikona chybí, přidejte novou položku do `KelpIconType` s vektorovým vykreslením na `Canvas`.
3. **Jazyk uživatelského rozhraní = čeština:**
   - Veškeré texty viditelné uživateli (tlačítka, nadpisy, stavy, toasty, prázdné stavy, chyby) pište přirozenou češtinou s českou typografií (uvozovky `„…“`, oddělovač `  •  `, správné skloňování např. `1 řada / 2–4 řady / 5 řad`).
   - Identifikátory, názvy tříd, proměnných a komentáře v kódu pište anglicky.
4. **Bezpečnost tajných klíčů a kompatibilita Android TV updatu:**
   - **Nikdy** necommitujte `.keystore`, `.jks`, `.b64`, `key.properties`, API klíče ani hesla.
   - **Nikdy** neměňte `applicationId = "page.kelp"` a nikdy nesnižujte `versionCode` pod `10` (předchozí Flutter verze měla `versionCode = 9`; nižší číslo rozbije in-place update na Android TV).
5. **Žádné falešné ani nenapojené ovládací prvky:**
   - Nepřidávejte do obrazovek (zvláště Nastavení a Živá TV) placeholder kanály ani nefunkční přepínače. Obrazovka `TvSettingsScreen` záměrně zobrazuje pouze plně zapojené kategorie (`TvWorkingCategory`).
6. **Kompozitní klíče v seznamech a mřížkách:**
   - TMDb sdílí stejná číselná ID napříč filmy i seriály (např. `tmdb:121`). V `LazyColumn`, `LazyRow` a `LazyVerticalGrid` vždy deduplikujte a vytvářejte klíče pomocí dvojice `(type, id)` (např. `"prefix_${item.type.name}_${item.id}_$index"`), jinak Compose spadne na `IllegalArgumentException: Key was already used`.
7. **Neznámá kvalita streamu = `"?"` (nikdy `"Auto"`):**
   - Pokud `MediaTagParser` nedokáže určit rozlišení/kvalitu z názvu streamu, vrací `"?"` — nikdy `"Auto"`, protože nejde o adaptivní stream.
8. **Oddělení režimu Přehrát vs. Stáhnout ve výběru streamu:**
   - Dialog výběru streamu (`TvStreamPickerOverlay`) má přísně oddělené režimy (`StreamPickerMode.PLAY` vs. `DOWNLOAD_*`). V režimu `PLAY` nesmí být žádný přepínač do stahovacího režimu ani tlačítka pro stažení na řádcích streamů — offline stahování se spouští výhradně z tlačítek / kontextových menu „Připravit offline“ v detailu filmu, epizody nebo série.

---

## 3. Povinné seznámení s design systémem

**Před jakoukoliv úpravou UI v `androidApp/` nebo `desktopApp/` si povinně přečti kompletní specifikaci v [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md).**

Základní pilíře vizuálního jazyka KELP:
- **Čistě černé OLED plátno (`#000000`)** a **vysokokontrastní monochromatická inverze** jako primární interakční signál (neaktivní plochy tmavé/poloprůhledné `White@6%–12%` s bílým textem → fokus/hover přepíná na čistě bílé pozadí `#FFFFFF` s černým textem a ikonou `#000000`).
- **Střídmé použití akcentu:** Brandový purpurovo-červený gradient a `Crimson (#E50914)` patří výhradně na oficiální logo KELP (`KelpBrandLogo` / `KelpAppIcon`) a čtverec dospělého profilového avataru (`MatchGreen #46D369` pro dětský profil). Všechny ostatní ovládací prvky, karty, pilulky, odznaky i modály jsou **čistě monochromatické**.
- **Dvě cílové ergonomie nad jednou sdílenou logikou:**
  - **Android TV (`androidApp`)**: 10-foot ovládání D-padem, spotlight ztmavení neaktivního obsahu (`0.38f–0.50f`), 2:3 vertikální plakáty ve vyhledávání a knihovně, levě ukotvená rozbalovací 16:9 spotlight karta na domovské obrazovce, minimální počet tlačítek (3 tlačítka v přehledu detailu + kontextová boční menu přes dlouhé podržení OK / `MENU` / `INFO`), uzavřené focus pasti a OS `Dialog` izolace.
  - **Desktop (`desktopApp`)**: nulové ztmavení obsahu (`alpha = 1f`), 16:9 karty s náhledy a přímými tlačítky, okamžitý hover bez přetrvávajícího klávesnicového focusu (`DesktopInputMode.isKeyboard` + `.tvActiveState`), `BasicTextField` s podporou `Ctrl+V`, globální zoom `Ctrl +/-/0` a `F11` fullscreen.
- **HiDPI a TV škálování:** Vždy měřit unscaled viewport ve vnějším `BoxWithConstraints` **před** přepsáním `LocalDensity` pomocí `UiScaleCalculator`, aby nikdy nevznikla layoutovací smyčka a zůstalo zachováno nativní rozlišení 4K videa.

---

## 4. Mapa repozitáře a modulové instrukce

```text
.
├── AGENTS.md                   # Tento kořenový soubor (globální pravidla a mapa)
├── docs/
│   └── DESIGN_SYSTEM.md        # Kompletní detailní design systém a UI specifikace všech obrazovek
├── shared/                     # Sdílená KMP logika (viz shared/AGENTS.md)
│   └── src/
│       ├── commonMain/kotlin/page/kelp/
│       │   ├── core/addon/     # Neutrální protokoly (Stremio v3, Declarative JSON, WebDAV, Local)
│       │   ├── core/diagnostics/# KelpLogger (redakce tajných údajů), KelpDiagnosticsStore, Crash Reporter
│       │   ├── core/model/     # Modely (Media, Watch, Profile, Offline, LiveTV + M3U/Xtream/XMLTV)
│       │   ├── core/network/   # TmdbApiClient (Clear Art dle jazyka, žánry, nadcházející, trailery)
│       │   ├── core/offline/   # OfflineDownloadManager (HTTP Range + HLS + sidecary + dávky)
│       │   ├── core/onboarding/# QrBlindRelaySync (AES-GCM-256)
│       │   ├── core/player/    # MediaPlayerBackend, ChapterDetector, IntroSkipClient, NextEpisodeMatcher, ExternalPlayerLauncher
│       │   ├── core/search/    # QueryNormalizer, MediaTagParser, StreamProcessor, ParallelOrchestrator
│       │   ├── core/storage/   # KelpRepository + raw SQLDelight KelpDatabaseSchema (v5, 16 tabulek)
│       │   ├── core/update/    # AppUpdateChecker (Beta/Stable GitHub Releases kontrola, stažení, instalace)
│       │   └── ui/             # KelpAppController, KelpIcons, KelpThemeAndWidgets, UiScaleCalculator
│       ├── androidMain/        # ExoPlayerSurfaceBackend, AndroidSqliteDriver, PlatformCryptoAndIo
│       ├── jvmMain/            # LibMpvJnaBackend, JdbcSqliteDriver, PlatformCryptoAndIo
│       └── commonTest/jvmTest/ # Jednotkové testy parseru, skórování, škálování, DB, aktualizací a orchestrace
├── androidApp/                 # Nativní Android TV UI (`sideload` APK + `play` AAB, viz androidApp/AGENTS.md)
├── androidUpdater/             # In-app APK aktualizátor + `REQUEST_INSTALL_PACKAGES` (pouze pro flavor `sideload`)
├── mobileApp/                  # Nativní Android Mobile & Tablet UI (`sideload` APK + `play` AAB, viz mobileApp/AGENTS.md)
├── desktopApp/                 # Desktop UI pro Linux & Windows (viz desktopApp/AGENTS.md)
├── sync-relay/                 # Open-source Cloudflare Worker Zero-Knowledge Sync Relay (KV, E2EE)
└── .github/workflows/build.yml # CI: testy + Android TV APK/AAB + Android Mobile APK/AAB + Linux x64 + Windows x64
```

Při práci v konkrétním modulu respektuj i jeho lokální instrukce:
- [shared/AGENTS.md](shared/AGENTS.md) — sdílená logika, protokoly, databáze, synchronizace, řazení streamů, testy.
- [androidApp/AGENTS.md](androidApp/AGENTS.md) — 10-foot Android TV ergonomie, D-pad focus, `androidx.tv.material3`, Media3, podepisování.
- [mobileApp/AGENTS.md](mobileApp/AGENTS.md) — dotyková mobilní/tabletová ergonomie, Material 3, PiP, gesta, Foreground offline, CameraX+ZXing QR.
- [desktopApp/AGENTS.md](desktopApp/AGENTS.md) — `DesktopTvCompat`, myš/klávesnice, Linux HiDPI sonda, `libmpv`, balení.

---

## 5. Sestavení, testy a CI

### Povinné ověření po změnách
```bash
# 1. Jednotkové testy sdílené logiky a sync relay workeru
./gradlew :shared:jvmTest
node sync-relay/test/relay.test.mjs

# 2. Android TV a Android Mobile sestavení (`sideload` APK vs. `play` AAB bez REQUEST_INSTALL_PACKAGES)
./gradlew :androidApp:assembleSideloadDebug :androidApp:assemblePlayDebug :mobileApp:assembleSideloadDebug :mobileApp:assemblePlayDebug
# Případně release/Play AAB:
./gradlew :androidApp:assembleSideloadRelease :androidApp:bundlePlayRelease
./gradlew :mobileApp:assembleSideloadRelease :mobileApp:bundlePlayRelease

# 3. Desktop sestavení (po změně v desktopApp/ nebo shared/)
./gradlew :desktopApp:createDistributable
# Spuštění desktopové aplikace lokálně:
./gradlew :desktopApp:run
```

### Runtime závislosti přehrávače na Desktopu
- **Linux:** vyžaduje `libmpv` (`sudo dnf install mpv-libs` na Fedoře, `sudo apt install libmpv2` na Debianu/Ubuntu). Na distribucích s osekanými kodeky `LibMpvJnaBackend` automaticky přednačítá plnou `libavcodec.so.62` (RPMFusion / Flatpak `codecs-extra`).
- **Windows:** vyžaduje `mpv-2.dll` / `libmpv-2.dll` v `PATH` nebo vedle `page.kelp.exe`.

### GitHub Actions CI (`.github/workflows/build.yml`)
- Běží paralelně pro `test`, `build-android`, `build-android-mobile`, `build-linux`, `build-windows` (Node 24 nativní verze: `checkout@v7`, `setup-java@v6`, `setup-gradle@v6`, `upload-artifact@v7`, Temurin JDK 21).
- **Kritické pravidlo CI:** Na `ubuntu-latest` / `windows-latest` **nikdy nemazat** předinstalovaný Android SDK (`/usr/local/lib/android`), protože KMP `:shared` vyžaduje Android konfiguraci během Gradle configuration fáze i při desktopovém buildu. Nepoužívat zastaralou akci `android-actions/setup-android@v3` — používat předinstalovaný `$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses`.
- Android release podepisování v CI používá již existující GitHub Secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_ALIAS_PASSWORD`) předávané přímo přes `env:` bez zápisu hesel na disk.
- Workflow zatím pouze nahrává build artefakty (`KELP-android-tv-apk`, `KELP-android-mobile`, `KELP-linux-x64`, `KELP-windows-x64`) — nepublikuje release na web, dokud o to uživatel výslovně nepožádá.

---

## 6. Známé plánované body rozšíření

- **Automatický výběr nejlepšího streamu:** Připravené hook komentáře `TODO(auto-select)` najdeš v `shared/src/commonMain/kotlin/page/kelp/ui/KelpAppController.kt` (v `openStreamSelectModal`) a v `shared/src/commonMain/kotlin/page/kelp/core/search/StreamProcessor.kt` (na konci `processAndRank`).
- **Další volitelné integrace:** Discord Rich Presence a Trakt.tv byly pro vydání 7.0 Beta záměrně vynechány (nullable Trakt sloupce v DB schématu zůstávají kvůli zpětné kompatibilitě migrací) a mohou být čistě navrženy v budoucí verzi.
