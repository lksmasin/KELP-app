# KELP

**K**elp **E**ntertains **L**azy **P**eople — moderní, neutrální open-source mediální centrum postavené na **Kotlin Multiplatform** a **Compose Multiplatform** pro **Android TV**, **Linux** a **Windows**.

Aplikace spojuje minimalistický vysokokontrastní monochromatický vzhled navržený pro 10-foot ovládání ovladačem (D-pad) s plnohodnotným ovládáním myší a klávesnicí na desktopu a tabletech.

---

## Hlavní funkce

- **Katalog a objevování (TMDb):** Filmy, seriály, trendy, oblíbené tituly, detail s Clear Art logy, přehled sérií a epizod s náhledy.
- **Neutrální modulární systém doplňků (Addonů):** Podpora standardního protokolu **Stremio v3**, deklarativních **JSON** doplňků, **WebDAV** a lokálních složek. Žádné napevno zadrátované zdroje — uživatel si připojuje vlastní doplňky v Nastavení.
- **Inteligentní výběr a řazení streamů:**
  - Přesná detekce rozlišení (`4K`, `2K`, `1080p`, `720p`, `SD`), zdroje (`REMUX`, `BluRay`, `WEB-DL`, `WEBRip`, `HDTV`, `DVDRip`, `CAM`), HDR (`Dolby Vision`, `HDR10+`, `HDR10`, `HLG`), video/audio kodeků (`AV1`, `HEVC`, `H.264`, `Atmos`, `TrueHD`, `DTS-HD`, `DD+ 5.1`), jazyka dabingu vs. titulků (`CZ DAB`, `CZ+EN`, `SK DAB`, `EN • CZ TIT`, `MULTI`) a přibližného datového toku (`Mbps`).
  - Živý průběh paralelního prohledávání doplňků, dynamické filtry s počty, volba řazení (*Doporučené*, *Rozlišení*, *Jazyk CZ/SK*, *Velikost*) a spodní náhled celého názvu souboru.
- **Nativní přehrávač s pokročilými funkcemi:**
  - **Android TV:** `Media3 / ExoPlayer` (včetně HLS, DASH, Auto Frame Rate a hardwarového dekódování).
  - **Linux & Windows:** vestavěný `libmpv` přes JNA FFI s renderováním přímo do Skia/Compose plátna.
  - **Skip Intro & Up Next:** automatická detekce kapitol a úvodních znělek, chytré párování navazující epizody podle zdroje, kvality i podobnosti velikosti souboru, přepínání audio stop a stylování titulků.
- **Rozšířená knihovna a plný offline režim:**
  - 4 přehledné sekce: **Rozkoukané**, **Kolekce** (výchozí *Oblíbené* + libovolné vlastní kolekce), **Stažené** a **Historie**.
  - Stahování jednotlivých filmů, epizod i celých sérií (včetně dávkového párování streamů, lokální cache plakátů/titulků, pozastavení/navázání, limitu úložiště a plnohodnotného přehrávání bez internetu).
  - Export a import zálohy knihovny ve formátu JSON.
- **Živá TV (Live TV):** Podpora **M3U** playlistů, **Xtream Codes API** a **XMLTV EPG** s živým programovým průvodcem.
- **Více profilů, Trakt.tv & Discord Rich Presence:** Izolovaná historie, knihovna a doplňky pro každý profil, podpora Trakt.tv a zobrazení aktuálně sledovaného obsahu na Discordu.
- **Automatické HiDPI škálování UI:** Detekce reálného měřítka na 4K Linux tabletech a monitorech (`Xft.dpi` / `GDK_SCALE` / `QT_SCALE_FACTOR` / referenční viewport), pojistka 960×540 dp pro Android TV, živé nastavení měřítka UI a písma bez restartu.

---

## Architektura projektu

```text
.
├── shared/        # Sdílená KMP logika (modely, SQLDelight SQLite, síť, addon enginy,
│                  # vyhledávání a řazení streamů, offline download manager, přehrávače, testy)
├── androidApp/    # Nativní Android TV aplikace (androidx.tv.material3 + Media3 ExoPlayer)
├── desktopApp/    # Desktopová aplikace pro Linux a Windows (Compose Desktop + libmpv)
└── .github/       # CI workflow pro testy a buildy Android TV, Linux a Windows
```

---

## Požadavky a sestavení

### Vývojové prostředí
- **JDK 21** (nebo novější)
- **Android SDK** (`compileSdk 37`, `minSdk 29`) pro modul `:androidApp`
- **Linux runtime pro přehrávání videa:** nainstalovaný `libmpv` (např. `sudo dnf install mpv-libs` na Fedoře nebo `sudo apt install libmpv2` na Debianu/Ubuntu)
- **Windows runtime pro přehrávání videa:** knihovna `mpv-2.dll` / `libmpv-2.dll` v systémové `PATH` nebo vedle spustitelného souboru `page.kelp.exe`

### Příkazy Gradle

```bash
# Spuštění sdílených unit testů
./gradlew :shared:jvmTest

# Spuštění Desktop aplikace (Linux / Windows)
./gradlew :desktopApp:run

# Sestavení samostatného balíku pro Linux / Windows
./gradlew :desktopApp:createDistributable

# Sestavení Android TV APK (debug)
./gradlew :androidApp:assembleDebug

# Sestavení Android TV APK (release — podepsané přes key.properties nebo env proměnné)
./gradlew :androidApp:assembleRelease
```

### Podepisování Android TV release APK
Build konfigurace v [androidApp/build.gradle.kts](androidApp/build.gradle.kts) používá `applicationId = "page.kelp"` a `versionCode >= 10` pro plynulou aktualizaci přes předchozí verze aplikace. Pro lokální podepsaný release vytvořte (necommitovaný) soubor `androidApp/key.properties`:

```properties
storeFile=upload.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

Případně předejte proměnné prostředí `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` a `ANDROID_KEY_ALIAS_PASSWORD`.

---

## Klávesové zkratky (Desktop)

| Zkratka | Akce |
| --- | --- |
| `F11` | Přepnutí režimu celé obrazovky |
| `Esc` | Zpět / zavření dialogu nebo přehrávače |
| `Ctrl +` / `Ctrl -` | Zvětšení / zmenšení měřítka UI o 10 % |
| `Ctrl 0` | Reset měřítka UI na *Automaticky* |
| `Mezerník` / `Enter` | Pozastavit / spustit video v přehrávači |
| `Šipky vlevo / vpravo` | Přetočení videa v přehrávači |

Na **Android TV** dlouhým podržením tlačítka **OK** (případně tlačítkem `MENU`/`INFO`) na sérii, epizodě nebo kartě v knihovně otevřete kontextovou nabídku s dalšími možnostmi.

---

## CI / GitHub Actions

Workflow [`.github/workflows/build.yml`](.github/workflows/build.yml) při každém pushi do větve `v2-kotlin` (a při ručním spuštění `workflow_dispatch`) paralelně spouští:

1. **Testy** (`:shared:jvmTest`)
2. **Android TV Release APK** (`:androidApp:assembleRelease`, podepsané z repository secrets `ANDROID_KEYSTORE_*`)
3. **Linux x64 balík** (`:desktopApp:createDistributable` → `KELP-linux-x64.zip`)
4. **Windows x64 balík** (`:desktopApp:createDistributable` → `KELP-windows-x64.zip`)

Výsledné buildy jsou ke stažení přímo v sekci **Actions → Artifacts** (bez automatického nasazování na web).

---

## Licence

Tento projekt je licencován pod licencí **MIT** — viz soubor [LICENSE](LICENSE).
