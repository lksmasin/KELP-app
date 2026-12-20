# `mobileApp/` — Instrukce pro Android telefony a tablety (Touch-first UI)

Před jakoukoliv změnou UI v tomto modulu si přečti kompletní designovou specifikaci v [../docs/DESIGN_SYSTEM.md](../docs/DESIGN_SYSTEM.md).

---

## 1. Cílová platforma, Google Play a oddělení od Android TV

- Tento modul je **zcela oddělený** od `:androidApp` (Android TV) a **nesmí** přidávat závislosti `androidx.tv:tv-material`, `androidx.tv:tv-foundation`, Leanback bannery ani `LEANBACK_LAUNCHER`.
- Používá nativní **Compose Material 3** (`ModalBottomSheet`, `PullToRefreshBox`, `Switch`, adaptivní `MobileLayoutClass`: Compact `< 600.dp`, Medium `600–839.dp`, Expanded `>= 840.dp`).
- **Sdílený Google Play listing (`page.kelp`):**
  - `applicationId = "page.kelp"` — sdílí stejnou aplikaci a podpisový keystore s `:androidApp`.
  - **Unikátní `versionCode`:** Mobilní build vždy končí číslicí **`1`** (`baseVersionCode * 10 + 1`, např. `70001`), zatímco Android TV build vždy končí **`2`** (`70002`), aby šly oba AAB balíčky nahrát pod jedinou aplikaci `page.kelp` (standardní track *Telefony a tablety* + dedikovaný track *Pouze Android TV*).
  - Všechny volitelné hardwarové funkce (`android.hardware.camera`) mají `android:required="false"`.

---

## 2. Architektura mobilního běhu

- **`MobileAppHolder.kt`:** Procesový držitel singletonu `KelpAppController`, stavu Picture-in-Picture (`isInPipMode`) a `ConnectivityManager` monitoringu Wi-Fi (`isOnWifi` pro politiku *Stahovat pouze přes Wi-Fi*). Při startu nastavuje `PlatformRuntimeHints.devicePlatformKindOverride = "ANDROID_MOBILE"`.
- **`MobileActivity.kt`:**
  - OLED `enableEdgeToEdge` + podpora výřezu displeje (`LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`).
  - Automatické přepínání orientace do `sensorLandscape` při spuštění videa (ovladatelné v Nastavení a ručním tlačítkem v OSD).
  - **Picture-in-Picture (PiP)** s akcemi `-10 s / Pauza-Přehrát / +10 s` přes `PictureInPictureParams` + `BroadcastReceiver`.
  - **Media3 `MediaSession`** napojená na sdílený `ExoPlayerSurfaceBackend` (ovládání sluchátky, Audio Focus a pauza při odpojení sluchátek).
  - Deep link `kelp://pair?...` pro okamžité spárování synchronizace.
- **`KelpDownloadForegroundService.kt`:** Foreground service typu `dataSync`, který udržuje `OfflineDownloadManager` naživu při zamčeném displeji a zobrazuje živý průběh stahování v systémové notifikaci s tlačítkem *Pozastavit vše*.

---

## 3. Závazná dotyková UI/UX pravidla

1. **OLED černá a nulové spotlight ztmavování:**
   - Pozadí je `#000000`, všechny prvky mají `alpha = 1.0f` (žádné TV ztmavování neaktivních řad).
   - Primární CTA tlačítka a vybrané pilulky jsou invertovány na čistou bílou `#FFFFFF` s černým textem a ikonou `#000000`.
   - Brandový akcent patří výhradně na `KelpBrandLogo` / `KelpAppIcon` a profilový avatar (`#E50914` dospělý / `#46D369` dětský).
2. **Navigace:**
   - Telefon (`COMPACT`): horní lišta (`KelpBrandLogo`, tlačítko rychlé synchronizace, profilový avatar otevírající profilový sheet) + spodní 4položková lišta (*Domů*, *Hledat*, *TV*, *Knihovna*).
   - Tablet / Foldable (`MEDIUM` / `EXPANDED`): levý `NavigationRail` (`78.dp`) + adaptivní mřížky (`GridCells.Adaptive`).
3. **Dotykový přehrávač (`MobilePlayerScreen.kt`):**
   - Gesta: dvojklik vlevo/vpravo (`±10 s`), vertikální tah vlevo (jas okna), vertikální tah vpravo (hlasitost), horizontální tah (seek), dlouhé podržení (`2×` rychlost), pinch-to-zoom (`Přizpůsobit / Vyplnit`), zámek obrazovky (`LOCK`), PiP, otočení, rychlost `0.5×–2.0×`, Audio/Titulky/Díly v `ModalBottomSheet`.
   - Na telefonech je AFR ve výchozím stavu vypnuté (`autoFrameRateEnabled = false`), aby nedocházelo k problikávání LTPO displejů.
4. **QR skener (`MobileQrScannerScreen.kt`):**
   - Čistě open-source **CameraX + ZXing-Core** (nulová závislost na Google Play Services), s přepínačem svítilny a ručním zadáním 6znakového kódu.
5. **Neporušitelná pravidla sdílená s TV/Desktopem:**
   - Přísné oddělení `StreamPickerMode.PLAY` vs. `DOWNLOAD_*` (žádná tlačítka stahování v režimu `PLAY`).
   - Kompozitní klíče `(type, id, index)` ve všech seznamech a mřížkách.
   - Nula emoji — výhradně `KelpIcon` z `shared`.

---

## 4. Ověření po úpravě

```bash
./gradlew :mobileApp:assembleSideloadDebug :mobileApp:assemblePlayDebug
# Pro vydání sideload APK a Google Play AAB (bez REQUEST_INSTALL_PACKAGES):
./gradlew :mobileApp:assembleSideloadRelease :mobileApp:bundlePlayRelease
```
