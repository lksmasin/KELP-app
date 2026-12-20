# KELP 7 Beta

**K**elp **E**ntertains **L**azy **P**eople (`v7.0.0-beta.1`) — moderní, neutrální open-source mediální centrum postavené na **Kotlin Multiplatform** a **Compose Multiplatform** pro **Android TV**, **Android telefony a tablety**, **Linux** a **Windows**.

Nová generace **KELP 7** (přímý nástupce původní generace KELP 6) spojuje minimalistický vysokokontrastní monochromatický vzhled navržený pro 10-foot ovládání ovladačem (D-pad) na TV, nativní dotykové Material 3 rozhraní na telefonech a tabletech i plnohodnotné ovládání myší, dotykem a klávesnicí na desktopu.

---

## Hlavní funkce

- **Katalog a objevování (TMDb):** Filmy, seriály, trendy, oblíbené tituly, detail s Clear Art logy, přehled sérií a epizod s náhledy, dětský režim s věkovým filtrem.
- **Neutrální modulární systém doplňků (Addonů):** Podpora standardního protokolu **Stremio v3**, deklarativních **JSON v2** doplňků, **WebDAV** a lokálních složek. Žádné napevno zadrátované zdroje — uživatel si připojuje vlastní doplňky v Nastavení.
- **Inteligentní výběr a řazení streamů:**
  - Přesná detekce rozlišení (`4K`, `2K`, `1080p`, `720p`, `SD`), zdroje (`REMUX`, `BluRay`, `WEB-DL`, `WEBRip`, `HDTV`, `DVDRip`, `CAM`), HDR (`Dolby Vision`, `HDR10+`, `HDR10`, `HLG`), video/audio kodeků (`AV1`, `HEVC`, `H.264`, `Atmos`, `TrueHD`, `DTS-HD`, `DD+ 5.1`), jazyka dabingu vs. titulků (`CZ DAB`, `CZ+EN`, `SK DAB`, `EN • CZ TIT`, `MULTI`) a přibližného datového toku (`Mbps`).
  - Živý průběh paralelního prohledávání doplňků, dynamické filtry s počty, volba řazení (*Doporučené*, *Rozlišení*, *Jazyk CZ/SK*, *Velikost*) a volitelný automatický výběr nejlepšího streamu.
- **Nativní přehrávače na všech platformách:**
  - **Android TV & Mobile:** `Media3 / ExoPlayer` (HLS, DASH, Auto Frame Rate, MediaSession, Picture-in-Picture a dotyková gesta na telefonu).
  - **Linux & Windows:** vestavěný `libmpv` přes JNA FFI s renderováním přímo do Skia/Compose plátna.
  - **Skip Intro & Up Next:** automatická detekce kapitol a úvodních znělek s FPS/kapitolovým zarovnáním, chytré párování navazující epizody, přepínání audio stop a stylování titulků.
- **Rozšířená knihovna a plný offline režim:**
  - 4 sekce: **Rozkoukané**, **Kolekce** (*Oblíbené* + vlastní kolekce), **Stažené** a **Historie**.
  - Stahování jednotlivých filmů, epizod i celých sérií (na Android Mobile s Foreground službou a volbou stahování jen přes Wi-Fi).
  - Export a import zálohy knihovny i celého nastavení ve formátu JSON.
- **Živá TV (Live TV) & EPG:** Podpora **M3U** playlistů, **Xtream Codes API**, **XMLTV EPG** časové osy, archivu (catch-up), oblíbených kanálů a diagnostiky zdrojů.
- **Hybridní Zero-Knowledge E2EE Synchronizace:** LAN P2P synchronizace a vzdálené otevření (*„Na TV“*) + open-source Cloudflare Worker relay (`sync-relay/`) s AES-256-GCM šifrováním a párováním přes QR kód nebo 6znakový kód.
- **Profily, rodičovská kontrola, spořič a i18n:** Více profilů s PINem, avatary a dětským režimem, OLED ambientní spořič a pauzovací showcase (TV & Desktop), plná lokalizace v **češtině, slovenštině a angličtině**.

---

## Architektura projektu

```text
.
├── shared/        # Sdílená KMP logika (modely, SQLDelight SQLite v5, síť, addon enginy,
│                  # vyhledávání a řazení streamů, offline manager, E2EE sync, přehrávače, i18n)
├── androidApp/     # Nativní Android TV aplikace (androidx.tv.material3 + Media3 ExoPlayer)
├── androidUpdater/ # In-app APK aktualizátor s REQUEST_INSTALL_PACKAGES (pouze pro flavor sideload)
├── mobileApp/      # Nativní Android Mobile & Tablet aplikace (Material 3, PiP, CameraX+ZXing QR)
├── desktopApp/    # Desktopová aplikace pro Linux a Windows (Compose Desktop + libmpv)
├── sync-relay/    # Zero-Knowledge Cloudflare Worker Sync Relay (KV, E2EE)
└── .github/       # CI workflow pro testy a release buildy všech 4 platforem
```

---

## Požadavky a sestavení

### Vývojové prostředí
- **JDK 21** (nebo novější)
- **Android SDK** (`compileSdk 37`, `minSdk 29`) pro `:androidApp` a `:mobileApp`
- **Linux runtime pro přehrávání videa:** nainstalovaný `libmpv` (`sudo dnf install mpv-libs` na Fedoře nebo `sudo apt install libmpv2` na Debianu/Ubuntu)
- **Windows runtime pro přehrávání videa:** knihovna `libmpv-2.dll` (CI release buildy ji automaticky přibalují do MSI instalátoru i portable ZIPu; při lokálním běhu z zdrojového kódu ji umístěte do `PATH` nebo `desktopApp/packaging/runtime-resources/windows/libmpv-2.dll`)

### Verzování (`7.0.0-beta.1`)
Jediným zdrojem pravdy pro verzi je [`gradle.properties`](gradle.properties) a [`shared/src/commonMain/kotlin/page/kelp/KelpVersion.kt`](shared/src/commonMain/kotlin/page/kelp/KelpVersion.kt):
- `kelpVersionName=7.0.0-beta.1`
- `kelpDesktopPackageVersion=7.0.0` (číselný formát `X.Y.Z` vyžadovaný nástrojem `jpackage` pro MSI/DEB/RPM)
- `kelpVersionCode=7000` → Android Mobile `70001`, Android TV `70002` (sdílený Google Play listing `page.kelp`, plynulý in-place update přes předchozí KELP 6 s `versionCode = 9`)

### Příkazy Gradle

```bash
# Spuštění všech unit testů (shared + desktop + sync-relay)
./gradlew :shared:jvmTest :desktopApp:test
node sync-relay/test/relay.test.mjs

# Spuštění Desktop aplikace lokálně (Linux / Windows)
./gradlew :desktopApp:run

# Sestavení Desktop balíků (Linux: distributable / DEB / RPM; Windows: distributable / MSI)
./gradlew :desktopApp:createDistributable
./gradlew :desktopApp:packageDeb      # Debian / Ubuntu
./gradlew :desktopApp:packageRpm      # Fedora / RHEL
./gradlew :desktopApp:packageMsi      # Windows

# Sestavení Android TV (sideload APK s in-app aktualizátorem + Google Play AAB bez REQUEST_INSTALL_PACKAGES)
./gradlew :androidApp:assembleSideloadRelease :androidApp:bundlePlayRelease

# Sestavení Android Mobile & Tablet (sideload APK s in-app aktualizátorem + Google Play AAB bez REQUEST_INSTALL_PACKAGES)
./gradlew :mobileApp:assembleSideloadRelease :mobileApp:bundlePlayRelease
```

### Podepisování Android release APK / AAB
Oba Android moduly sdílejí `applicationId = "page.kelp"` a podporují podpisový keystore přes (necommitovaný) soubor `androidApp/key.properties`:

```properties
storeFile=upload.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

Případně přes proměnné prostředí `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` a `ANDROID_KEY_ALIAS_PASSWORD`. Předáním `-PkelpRequireReleaseSigning=true` vynutíte selhání buildu, pokud release klíč chybí.

---

## Klávesové zkratky (Desktop)

| Zkratka | Akce |
| --- | --- |
| `F11` | Přepnutí režimu celé obrazovky |
| `F3` / `F4` | Hledání / Živá TV |
| `Esc` | Zpět / zavření dialogu nebo přehrávače |
| `Ctrl +` / `Ctrl -` | Zvětšení / zmenšení měřítka UI o 10 % |
| `Ctrl 0` | Reset měřítka UI na *Automaticky* |
| `Mezerník` / `Enter` | Pozastavit / spustit video v přehrávači |
| `Šipky vlevo / vpravo` | Přetočení videa v přehrávači |

Na **Android TV** dlouhým podržením tlačítka **OK** (případně tlačítkem `MENU`/`INFO`) na sérii, epizodě nebo kartě v knihovně otevřete kontextovou nabídku s dalšími možnostmi.

---

## CI / GitHub Actions

Workflow [`.github/workflows/build.yml`](.github/workflows/build.yml) paralelně sestavuje a ověřuje všechny platformy:

1. **Testy** (`:shared:jvmTest`, `:desktopApp:test`, `node sync-relay/test/relay.test.mjs`)
2. **Android TV** (`KELP-<ver>-android-tv.apk` + `KELP-<ver>-android-tv-play.aab` + `SHA256SUMS.txt`)
3. **Android Mobile** (`KELP-<ver>-android-mobile.apk` + `KELP-<ver>-android-mobile-play.aab` + `SHA256SUMS.txt`)
4. **Linux x64** (`KELP-<ver>-linux-x64.deb` + `KELP-<ver>-linux-x64.tar.gz` + `SHA256SUMS.txt`)
5. **Windows x64** (`KELP-<ver>-windows-x64.msi` + `KELP-<ver>-windows-x64-portable.zip` s přibaleným `libmpv-2.dll` + `SHA256SUMS.txt`)

Výsledné buildy jsou k dispozici v sekci **Actions → Artifacts**.

---

## Licence

Tento projekt je licencován pod licencí **MIT** — viz soubor [LICENSE](LICENSE).
