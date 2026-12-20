# `androidApp/` — Instrukce pro Android TV (10-foot UI)

Před jakoukoliv změnou UI v tomto modulu si přečti kompletní designovou specifikaci v [../docs/DESIGN_SYSTEM.md](../docs/DESIGN_SYSTEM.md).

---

## 1. Cílová platforma a knihovny

- Používej nativní **`androidx.tv.material3`** (`Surface`, `Card`, `ListItem`, `TabRow`, `Tab`, `Switch`, `Text`) a `androidx.tv.foundation`.
- Vstupní aktivity:
  - `TvActivity.kt` (`LEANBACK_LAUNCHER`, `sensorLandscape`, celoobrazovkový režim bez systémových lišt, `FLAG_KEEP_SCREEN_ON`).
  - `MainActivity.kt` (`LAUNCHER`, `enableEdgeToEdge()`, podpora Picture-in-Picture).
- `applicationId = "page.kelp"`, `minSdk = 29`, `compileSdk = 37`, `targetSdk = 37`.
- **Kompatibilita in-place updatu:** `versionCode` musí zůstat `>= 10` (předchozí Flutter verze měla `versionCode = 9`). Release podepisování v `androidApp/build.gradle.kts` načítá `androidApp/key.properties` nebo env proměnné `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_ALIAS_PASSWORD` a pro lokální dev bezpečně padá na `debug`.

---

## 2. Závazná 10-foot Android TV designová pravidla

1. **Spotlight ztmavování a monochromatická inverze:**
   - Čistě černé pozadí (`#000000`), aktivní/fokusovaný prvek v seznamech, pilulkách a dialozích se invertuje na **`#FFFFFF` pozadí + `#000000` text a ikonu**.
   - Fokusované obrazové karty mají ostrý **`2.dp Color.White`** rámeček (nikdy červený ani barevný) a `alpha = 1.0f`.
   - Neaktivní řady/karty se ztmavují (`0.38f–0.50f`), neaktivní levý sloupec v Knihovně/Nastavení na `0.42f–0.55f`.
2. **Přísně deterministická D-pad navigace (Zero Focus Leak):**
   - Každý okrajový widget v řadách, mřížkách i seznamech musí v `onPreviewKeyEvent` (na `KeyEvent.ACTION_DOWN`) zachytit směry mimo hranici (`return true`) nebo explicitně zavolat `targetRequester.requestFocus()`.
   - Vždy propojuj horní lištu přes `LocalTvActiveTabFocusRequester` (šipka Nahoru z první řady obsahu) a `LocalTvContentEntryFocusRequester` (šipka Dolů z libovolné záložky v `TabRow`).
   - Profilový avatar v horní liště musí mít `canFocus = false` (menu se otevírá stiskem Doleva ze záložky Hledání).
   - Na obrazovce `SETTINGS` musí být horní `TabRow` skrytý, aby šipka Nahoru nikdy nepřepnula záložku.
3. **Izolace modálů a bočních panelů:**
   - Boční akční menu (`TvTrappedSideSheetDialog`), zadávání názvu kolekce (`TvCustomTextInputDialog`) i výběr streamů (`TvStreamPickerOverlay`) musí běžet v nativním OS **`Dialog(properties = DialogProperties(usePlatformDefaultWidth = false))`**, aby focus nemohl utéct do vrstvy za dialogem.
   - Při otevření Detailu nebo Přehrávače dostane hlavní vrstva `TvChromeScaffold` `focusProperties { canFocus = false }`, ale zůstane v kompozici pro zachování scrollu.
   - Ve `TvStreamPickerOverlay` vyžaduj auto-focus na 1. položku pouze jednou pro `(pickerMode, activeFilter, sortMode)`, aby pozdější výsledky z pomalejších doplňků nikdy neukradly focus.
4. **Minimalismus bez přehlcených tlačítek:**
   - **Domů (`KelpTvHomeScreen.kt`):** levě ukotvená rozbalovací 16:9 karta (`398×224.dp` na `x = 56.dp`, vykukující předchozí plakát `42.dp` zleva, vpravo `2:3` plakáty `150×224.dp`, pod kartou metadata + synopse).
   - **Detail Overview:** maximálně **3 tlačítka** v jedné řadě (Primární akce, Kolekce, `Další` → `TvTrappedSideSheetDialog`).
   - **Série a Epizody / Knihovna:** pravý náhled epizody má **0 tlačítek** (pouze `16:9` still, název, metadata, popis). Sekundární akce (offline stahování, dávkové stažení série, označení zhlédnutí, kolekce) se otevírají **dlouhým podržením OK (`onLongClick`)** nebo klávesami `KEYCODE_MENU`, `KEYCODE_INFO`, `KEYCODE_BOOKMARK`.
   - **Vyhledávání (`TvSearchScreen`):** levý sloupec `236.dp` s kompaktní 6×6 klávesnicí + scrollovatelnou historií, vpravo přesně 4 sloupce pravých `2:3` plakátů (`aspectRatio(2f / 3f)`) s kompozitním klíčem `(type, id, index)`.
   - **Přehrávač (`TvPlayerScreen`):** spodní transportní řada vykukuje zespodu (`offsetY = 22.dp`, `alpha = 0.42f`) a vyjede nahoru při fokusu (`220 ms`).
5. **Škálování 960×540 dp:**
   - `KelpTvRootApp.kt` vyhodnocuje `UiScaleCalculator.computeAndroidTvScale(...)` ve vnějším `BoxWithConstraints` před přepsáním `LocalDensity`. Zachovávej toto pořadí, aby certifikované Android TV měly `1.0×` a necertifikované boxy byly automaticky ochráněny.

---

## 3. Ověření po úpravě

```bash
./gradlew :androidApp:assembleSideloadDebug :androidApp:assemblePlayDebug
# Před vydáním / při změně build.gradle.kts také:
./gradlew :androidApp:assembleSideloadRelease :androidApp:bundlePlayRelease
```
