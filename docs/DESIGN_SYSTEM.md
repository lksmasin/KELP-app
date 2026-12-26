# KELP — Detailní design systém a UI/UX specifikace

Tento dokument je jediným zdrojem pravdy pro vizuální jazyk, layout, typografii, interakce, animace a rozdíly mezi **Android TV (10-foot UI)** a **Desktopem (Linux / Windows)** v projektu KELP. Každá nová obrazovka, dialog nebo komponenta musí tento systém přesně dodržovat.

---

## 1. Filozofie designu

KELP kombinuje **minimalistickou kinematografickou estetiku na čistě černém OLED plátně** s **extrémně čitelným vysokokontrastním monochromatickým ovládáním**.

### 5 základních pilířů
1. **Čistá OLED černá (`#000000`) jako plátno:** Pozadí aplikace není šedé ani modrošedé — je to `#000000`, aby vynikly filmové plakáty, 16:9 backdrop fotky, Clear Art loga a samotné video bez rušivého chromu.
2. **Monochromatická inverze místo barevného chaosu:** Interaktivní prvky (tlačítka, položky seznamů, filtrační pilulky, karty streamů, klávesy virtuální klávesnice, boční panely) jsou v klidu tmavé nebo jemně průsvitné bílé (`White@5%–12%`) s bílým textem. Při fokusu (TV) nebo hoveru (Desktop) se **ostře invertují na čistě bílou plochu (`#FFFFFF`) s černým textem a černou ikonou (`#000000`)**. Výsledek je okamžitě čitelný ze 3 metrů na TV i na 4K tabletu bez potřeby barevných efektů.
3. **Chirurgická střídmost akcentní barvy:** Červená `Crimson (#E50914)` / brandový purpurovo-červený gradient se **nepoužívá** na tlačítka, focus rámečky ani odznaky. Je vyhrazena výhradně pro:
   - oficiální logo KELP (`KelpBrandLogo` / `KelpAppIcon`) v pravém horním rohu hlavní lišty, patičce bočního menu a okně O aplikaci,
   - avatar dospělého profilu v levém horním rohu (dětský profil používá `MatchGreen #46D369`).
4. **Dvě specializované ergonomie nad stejným vizuálním jazykem:**
   - **Android TV:** *Spotlight přístup* — jasně svítí (`alpha = 1.0f`) pouze aktivní karta/sloupec, okolí se jemně ztmavuje (`0.38f–0.55f`). Minimum tlačítek na obrazovce, sekundární akce schované do fokusově uzavřených bočních listů (`TvTrappedSideSheetDialog`) přes dlouhé podržení **OK** (`MENU` / `INFO`).
   - **Desktop:** *Přímá kontrola bez ztmavení* — nulové spotlight ztmavování (`alpha = 1.0f`), jednotné širokoúhlé `16:9` karty, hover aktualizuje náhledy bez nutnosti klikat, přímá akční tlačítka, skutečná textová pole `BasicTextField` s podporou `Ctrl+V` a okamžitá změna měřítka přes `Ctrl +/-/0`.
5. **Nula vizuálního šumu a nula emoji:** Žádné duplicitní nadpisy nad obrázky, žádné štítky typu „K FILM“ na Clear Art logu, žádné textové/grafické emoji — výhradně vektorové ikony `KelpIcon` a čistá česká typografie.

---

## 2. Barevný systém a elevační žebříček

### 2.1 Paleta `TvPalette` (sdílená definice v `TvThemeAndChrome.kt` na obou platformách)

| Token | Hex / ARGB | Skutečné použití v UI |
| --- | --- | --- |
| `Background` | `#FF000000` | Hlavní pozadí všech obrazovek (čistá OLED černá) |
| `BackgroundElevated` | `#FF121212` | Zvýšené bloky (např. hlavička offline úložiště) |
| `Surface` / `SurfaceCard` | `#FF181818` | Pozadí neaktivních karet, fallback plakátů |
| `SurfaceElevated` | `#FF202020` | Sekundární zvýšený povrch |
| `SurfaceFocused` | `#FF242424` | Zvýrazněný tmavý povrch |
| `Divider` / `CardBorder` / `BadgeBg` / `PillActive` | `#FF282828` | Aktivní pilulka v horním `TabRow`, jemné dělící čáry (`1.dp`), avatar v bočním menu |
| `TextPrimary` | `#FFFFFFFF` | Primární nadpisy, aktivní texty, bílé ohraničení plakátů ve fokusu |
| `TextSecondary` | `#FFB3B3B3` | Popisky, synopse, neaktivní záložky |
| `TextMuted` | `#FF757575` | Sekundární metadata, oddělovače `•`, nápovědy |
| `Scrim` | `#CC000000` | Tmavý překryv (`Black@80%`) |
| `Crimson` | `#FFE50914` | **Pouze** avatar dospělého profilu a `MaterialTheme.colorScheme.primary` (logo KELP používá vlastní oficiální gradient `#C80082 → #D20522` v `KelpBranding.kt`) |
| `MatchGreen` | `#FF46D369` | **Pouze** avatar dětského profilu (`isKids == true`) |
| `CrimsonBright`, `CrimsonGlow`, `Gold`, `Gold4K`, `CyanHdr`, `BorderFocused` | `#FFFF1F2D`, `#44E50914`, `#FFF5C518`, `#FF00E5FF`, `#FFE50914` | Definovány v `TvPalette` jako rezerva/legacy, ale v moderních monochromatických obrazovkách se **záměrně nepoužívají** na odznaky ani focus rámečky (focus rámeček karet je vždy `Color.White`, odznaky jsou monochromatické). |

### 2.2 Přesný monochromatický povrchový žebříček (Surface & Glass Ladder)

| Úroveň / Kontext | Barva pozadí | Rámeček (Border) | Text / Ikona |
| --- | --- | --- | --- |
| Kořenové plátno | `#000000` | — | `#FFFFFF` |
| Levý navigační šuplík (Drawer) | `#0A0A0A` | — | `#FFFFFF` / `#B3B3B3` |
| Pravý akční side-sheet (`TvTrappedSideSheetDialog`) | `#0E0E0E` | `1.dp White@14%` | `#FFFFFF` / `#9A9A9A` |
| Patička inspektora / profilový box / OSK modal | `#101010` | `1.dp White@8%–18%` | `#FFFFFF` / `#8E8E8E` |
| Offline hlavička / zoom toast | `#121212` (`#E6121212` toast) | `1.dp White@12%–25%` | `#FFFFFF` / `#969696` |
| Karta „Další díl“ (Up Next) / Karta knihovny / Still box | `#141414` (`@96%` Up Next) | `1.dp White@16%–28%` | `#FFFFFF` |
| Neaktivní karta streamu / řádek seznamu / pilulka | `White@5%–8%` | `1.dp White@10%–12%` (volitelně) | `#FFFFFF` / `White@62%` |
| Vybraná (selected) položka seznamu / aktivní pilulka | `#1A1A1A`–`#222222` nebo `White@16%–20%` | `1.dp White@30%–48%` | `#FFFFFF` |
| Primární monochromatické tlačítko (klid) | `White@12%` | `1.dp White@20%` | `#FFFFFF` |
| **Fokusovaný / Hoverovaný interaktivní prvek** | **`#FFFFFF` (čistá bílá)** | **`Border.None`** | **`#000000` (čistá černá)** |
| **Fokusovaná obrazová karta (plakát / 16:9)** | `#181818` / `#1E1E1E` | **`2.dp Color.White`** | Obraz `alpha = 1.0f` |

### 2.3 Scrimy a gradienty nad obrazy

- **Full-screen modály (Správa účtů, O aplikaci):** `Black@96%`
- **Výběr streamu (`TvStreamPickerOverlay`):** `Black@94%`
- **Modály přehrávače (Audio / Titulky / Díly / Možnosti):** `Black@90%`
- **Chybová obrazovka přehrávače:** `Black@85%`
- **Dialog virtuální klávesnice (Kolekce):** `Black@78%`
- **Pozadí pravého bočního sheetu (`TvTrappedSideSheetDialog`):** `Black@68%`
- **Levá navigační zásuvka (Drawer scrim):** `Brush.horizontalGradient(Black@94%, Black@65%, Transparent)`
- **Detail media — celoobrazovkový backdrop:** kombinace dvou gradientů přes sebe:
  1. Horizontální: `0.0 -> Black@94%`, `0.50 -> Black@(1 - backdropAlpha)` (`backdropAlpha = 0.55f` na Overview, `0.30f` na Seasons/Episodes), `1.0 -> Black@55%`.
  2. Vertikální: `0.0 -> Black@65%`, `0.45 -> Transparent`, `1.0 -> Black@94%`.
- **Domovská 16:9 karta (čitelnost Clear Art):**
  - Android TV: `Brush.verticalGradient(Transparent, Black@20%, Black@78%)`
  - Desktop: `Brush.verticalGradient(Transparent, Black@18%, Black@84%)`
- **Přehrávač OSD (pouze spodní gradient):**
  - `Brush.verticalGradient(0.0 -> Transparent, 0.42 -> Transparent, 0.68 -> Black@45%, 0.86 -> Black@(bottomAlpha * 0.82), 1.0 -> Black@bottomAlpha)` kde `bottomAlpha = 0.92f` (rozbaleno) / `0.78f` (sbaleno).

### 2.4 Inverzní pravidlo odznaků (Stream Picker & Offline)

Na kartách streamů se používají výhradně **2 monochromatické úrovně odznaků**:
1. **Zvýrazněný odznak (`emphasized = true`)** — pro `V ZAŘÍZENÍ` a CZ/SK jazykové odznaky (`CZ DAB`, `CZ+SK DAB`, `CZ+EN`, `SK DAB`, `EN • CZ TIT`):
   - Karta v klidu: pozadí `#FFFFFF`, text `#000000`, `FontWeight.Black`.
   - Karta ve fokusu/hoveru (bílé pozadí): pozadí `#000000`, text `#FFFFFF`, `FontWeight.Black`.
2. **Standardní technický odznak (`emphasized = false`)** — pro `DOPORUČENO`, `NÍZKÁ KVALITA`, `3D`, HDR (`DV`, `HDR10+`, `HDR10`, `HLG`), video kodek + bitovou hloubku (`HEVC 10bit`, `AV1`), audio (`TrueHD Atmos 7.1`, `DD+ 5.1`), edice (`IMAX`, `EXTENDED`):
   - Karta v klidu: pozadí `White@12%`, text `White@90%`, `FontWeight.SemiBold`.
   - Karta ve fokusu/hoveru: pozadí `Black@10%`, text `#000000`, `FontWeight.SemiBold`.

---

## 3. Typografie a mikrotexty

Používá se výchozí bezpatkové systémové písmo Compose / Material3 (`FontFamily.Default`). Veškeré velikosti se škálují globálně přes `LocalDensity` (`effectiveFontScale`).

| Role | Velikost | Váha | Řádkování / MaxLines | Barva (klid) | Kde se používá |
| --- | --- | --- | --- | --- | --- |
| Detail hlavní titul (fallback bez Clear Art) | `34.sp` | `Bold` | max 2 | `#FFFFFF` | Detail Overview |
| Živá TV detail kanálu | `32.sp` | `SemiBold` | max 1–2 | `#FFFFFF` | Live TV pravý sloupec |
| Název videa v přehrávači | `30.sp` | `Bold` | max 1 | `#FFFFFF` | Player OSD Row 1 |
| Brand logo `KELP` (`KelpBrandLogo`) | výška `26.dp` (horní lišta) / `18.dp` (drawer) | Vektor SVG | — | Gradient `#C80082→#D20522` + `#FFFFFF` | Horní lišta vpravo, patička bočního menu |
| Hlavička obrazovky / Modálu | `24–26.sp` | `SemiBold` | 1 | `#FFFFFF` | Nastavení, Správa účtů, O aplikaci |
| Clear Art textový fallback (TV Home) | `22.sp` | `Black` | max 2 | `#FFFFFF` | TV Home 16:9 karta |
| Hlavička knihovny / Side-sheetu / Stream Pickeru | `20–21.sp` | `SemiBold`/`Bold` | max 1–2 | `#FFFFFF` | Knihovna, Side Sheet, Stream Picker, Player Modal |
| Nadpis řady katalogu | `19.sp` (TV) / `20.sp` (Desktop) | `Bold` | 1 | `#FFFFFF` | Domů / Filmy / Seriály |
| Vyhledávací pole (query) | `18.sp` (TV) / `20.sp` (Desktop) | `SemiBold` (`Italic` placeholder) | 1 | `#FFFFFF` / `#757575` | Hledání |
| Název epizody v náhledu / Up Next | `17–19.sp` | `Bold` | max 1–2 | `#FFFFFF` | Detail Epizody, Up Next karta |
| Položka horního menu (`TabRow`) | `15.sp` | `Bold` (vybraná) / `Medium` | 1 | `#FFFFFF` / `#B3B3B3` | Top bar |
| Položka seznamu / Rozlišení streamu | `14–15.sp` | `SemiBold` (`Black` pro rozlišení) | 1 | `#FFFFFF` | Nastavení, Série, Epizody, Streamy, Živá TV |
| Primární tlačítko / Synopse detailu | `14.sp` | `SemiBold` (btn) / `Normal` (`lh=20.sp`, max 4) | 1 / 4 | `#FFFFFF` / `White@76%` | Detail, akční tlačítka |
| Metadata tagy / Synopse Home / Čas přehrávače | `13.sp` | `SemiBold`/`Bold` (tagy), `Normal` (`lh=19.sp` TV) | 1 / 3 | `#FFFFFF` / `#B3B3B3` | Home metadata, Player timeline, Zoom toast |
| Podpůrný text / Filtrační pilulka / Inspektor názvu | `12.sp` | `Medium`/`Bold` | max 1–2 | `White@65%–90%` / `#8E8E8E` | Pilulky, podtitulky, patička stream pickeru |
| Nápovědy (long-press, Zpět) / Sekundární meta | `11.sp` | `Normal`/`Medium` | 1 | `White@40%–52%` / `#707070` | Patičky a hinty |
| Mikro-odznaky (`CZ DAB`, `OFFLINE`, `FILM`, `REMUX`) | `9–10.sp` | `Black` / `Bold` / `SemiBold` | 1 | Inverzní nebo `Black@80%` | Karty plakátů a streamů |

### Pravidla českého copywritingu
- Oddělovač v metadatech je vždy oboustranně odsazená tečka: `"  •  "` (v hustších řádcích `" • "`).
- České uvozovky: `„text“` (nikdy rovné `"text"` v uživatelských větách).
- Elipsa pro probíhající akci nebo zástupný text: typografická `…` (např. `"Načítání nabídky…"`, `"Hledejte filmy nebo seriály…"`).
- České tvary množného čísla u počtů sérií: `1 řada`, `2–4 řady`, `5+ řad`.
- Formátování epizod: `S01E05` v technických kódech (Stream Picker, Detail meta), `S1, E5` v přehrávači a Rozkoukaných, `S1:E5` v malých rohových odznacích plakátů.

---

## 4. Rozestupy, zaoblení, rámečky a animace

### 4.1 Vnější okraje a mřížka rozestupů

| Kontext | Horizontální padding | Vertikální padding | Mezera mezi prvky |
| --- | --- | --- | --- |
| Horní lišta (`TvChromeScaffold`) | `48.dp` | `22.dp` | `6.dp` mezi záložkami (Desktop) |
| Home `LazyColumn` | řady ukotveny na `56.dp` (TV) / `48.dp` (Desktop) | `top = 8.dp`, `bottom = 72.dp` | `28.dp` mezi řadami; `14.dp` (TV) / `18.dp` (Desktop) mezi kartami |
| Detail media | `48.dp` | `28.dp` | `10.dp` tlačítka, `36–40.dp` mezi sloupci epizod, `6.dp` řádky |
| Stream Picker | `36.dp` (TV, max `860.dp`) / `40.dp` (Desktop, max `920.dp`) | `22–24.dp` | `10–12.dp` bloky, `7.dp` pilulky & karty |
| Vyhledávání | `40.dp` (TV) / `44.dp` (Desktop) | `8.dp top`, `12.dp bottom` | `24.dp` (TV) / `32.dp` (Desktop) sloupce; `14×16.dp` (TV) / `18×20.dp` (Desktop) mřížka |
| Knihovna | `40.dp` (TV) / `44.dp` (Desktop) | `10–14.dp` | `28.dp` sloupce; `16.dp` (TV) / `16×18.dp` (Desktop) mřížka |
| Živá TV | `48.dp` | `12.dp` | `32.dp` sloupce, `8.dp` skupinové pilulky, `4.dp` kanály |
| Přehrávač OSD | `56.dp` | `bottom = 0..26.dp` (animace) | `14.dp` řádky OSD, `10.dp` spodní pilulky, `12.dp` kruhová tlačítka |
| Nastavení | `56.dp` | `36.dp` | `56.dp` mezi sloupci, `4–6.dp` položky |
| Pravý side-sheet (`420.dp`) | `24.dp` | `28.dp` | `14.dp` bloky, `6.dp` akční řádky |

### 4.2 Hierarchie zaoblení rohů (`RoundedCornerShape`)

- **`4.dp`:** Profilový avatar (`TvProfileAvatarSquare`), malé odznaky (`CZ DAB`, `OFFLINE`, `FILM`, `S1:E2`), mini akce (`Vymazat`).
- **`6.dp`:** Klávesy virtuální klávesnice, položky historie vyhledávání, kompaktní filtrační pilulky ve Stream Pickeru, přepínače sérií, titulkový box, logo kanálu v Živé TV, `Zpět` tlačítko v Desktop Nastavení.
- **`8.dp`:** Standardní TV plakáty a rozbalovací 16:9 karty na Home, Android TV vyhledávací plakáty, detailové still náhledy, `TvMonochromeActionButton`, `ListItem` (Desktop shim), filtrační pilulky v Knihovně, patička inspektora streamů, Zoom toast.
- **`9.dp`:** Karta streamu (`TvRichStreamCard`).
- **`10.dp`:** Desktop 16:9 karty (Home, Hledání, Knihovna), Android TV plakátové karty v Knihovně, box profilových statistik a hlavička offline úložiště.
- **`14.dp`:** Plovoucí karta „Další díl“ (Up Next), centrovaný dialog virtuální klávesnice (`TvCustomTextInputDialog`).
- **`50%` (Plná pilulka) / `CircleShape`:** Záložky horního `TabRow`, pilulky Živé TV (`TvLiveMonochromePill`), `Switch` (`42×24.dp` + `18.dp` kroužek), kruhová tlačítka titulků/audia v přehrávači (`44.dp`), transportní tlačítka přehrávače (`TvPlayerPillButton`), scroll šipky na Desktop Home (`30.dp`).

### 4.3 Časování animací (Motion Tokens)

Žádné přehnané pružiny ani pomalé přechody — ovládání na TV i Desktopu musí působit okamžitě a svižně:
- **`120 ms` (`tween`):** Desktop `Surface` / `Card` / `ListItem` hover & focus scale (`1.01f`–`1.04f`).
- **`140 ms` (`tween`):** Desktop Home 16:9 hover scale (`1.03f`), Android TV Search poster alpha.
- **`150–160 ms` (`tween`):** Spotlight alpha ztmavování (`0.38f`/`0.42f`/`0.48f`/`0.55f`), `Crossfade` pozadí na Android TV Home.
- **`180 ms` (`tween`):** Rozbalení šířky levé karty na Android TV Home (`150.dp ↔ 398.dp`), přechod alfy sloupců v Nastavení.
- **`220 ms` (`tween`):** Vysunutí spodní řady transportních tlačítek přehrávače (`offsetY 22.dp → 0.dp`, `alpha 0.42f → 1.0f`), progress bar hledání doplňků ve Stream Pickeru.

---

## 5. Ikonografie a práce s médii

### 5.1 Vektorový systém `KelpIcon` (`shared/.../ui/KelpIcons.kt`)
- Obsahuje **55 ručně kreslených Canvas vektorových ikon** (`KelpIconType`).
- Výpočet tloušťky tahu: `strokeWidth = (w * 0.095f).coerceAtLeast(1.6f)`, zaoblené konce (`StrokeCap.Round`, `StrokeJoin.Round`).
- Standardní velikosti:
  - `9.dp`: mini play/pause uvnitř `18.dp` kroužku na časové ose přehrávače.
  - `12–13.dp`: filtrační/řadící pilulky, tlačítko vymazat, scroll šipky Desktop Home.
  - `14–16.dp`: `TvMonochromeActionButton`, pilulky přehrávače, levý panel Knihovny, boční akční sheet, řádek hledání.
  - `18–20.dp`: ikona lupy v horním `TabRow`, levý navigační šuplík, kategorie Nastavení, kruhová tlačítka přehrávače.

### 5.2 Obrázky, Clear Art a poměry stran (`KelpThemeAndWidgets.kt`)
- Všechny vzdálené i lokální obrázky (`file://`, lokální cesta, relativní TMDb `/path.jpg` → fallback na `w500`, HTTP/HTTPS) se načítají výhradně přes `KelpAsyncImage` / `TvAsyncPoster` s globální LRU cache `KelpImageMemoryCache` (**limit 90 bitmap / 56 MiB** + deduplikace paralelních stažení).
- **Přísné pravidlo poměru stran:**
  - Plakáty (filmy/seriály na TV) **musí mít vždy poměr `2:3`** (`aspectRatio(2f / 3f)` nebo fixní rozměry typu `150.dp × 224.dp`, `148.dp × 216.dp`). Nikdy nevytvářej úzké proužky ani roztažené plakáty!
  - Epizodní náhledy (stills), backdrop karty na Desktopu a rozbalená karta na TV Home **musí mít vždy poměr `16:9`** (`aspectRatio(16f / 9f)`, `398×224`, `320×180`, `310×174`).
  - Clear Art loga vždy s `ContentScale.Fit` a omezením `widthIn` + `heightIn`, nikdy `Crop`, vždy s čitelným typografickým fallbackem (`summary.title`).

---

## 6. Fyzika fokusu, hoveru a vstupu (Android TV vs. Desktop)

### 6.1 Android TV — D-pad pravidla (nepřekročitelná!)
1. **Žádný únik fokusu (Focus Trapping):** Každý okrajový prvek zachytává příslušné směry v `onPreviewKeyEvent` (při `ACTION_DOWN`) a vrací `true` na slepých hranicích, nebo deterministicky přesouvá focus na explicitní `FocusRequester`.
2. **Propojení s horní lištou:**
   - `LocalTvActiveTabFocusRequester`: stisk **Nahoru** z první řady obsahu vždy vrátí focus na **aktuálně vybranou záložku** v horním `TabRow` (nikdy na profilový avatar!).
   - `LocalTvContentEntryFocusRequester`: stisk **Dolů** z libovolné záložky v horním `TabRow` deterministicky skočí do hlavního vstupního prvku aktivní obrazovky.
   - Profilový avatar vlevo má `canFocus = false` — do bočního menu se vstupuje stiskem **Doleva** ze záložky Hledání (lupa).
3. **Izolace overlayů a modálů:**
   - Boční akční menu (`TvTrappedSideSheetDialog`), virtuální klávesnice (`TvCustomTextInputDialog`) i výběr streamů (`TvStreamPickerOverlay`) na Android TV běží uvnitř nativního OS `Dialog(properties = DialogProperties(usePlatformDefaultWidth = false))` — focus tak nemůže nikdy utéct na pozadí ani do `TabRow`.
   - Hlavní vrstva `TvChromeScaffold` zůstává v kompozici (kvůli zachování scrollu), ale při otevření Detailu nebo Přehrávače dostane `focusProperties { canFocus = false }`.
4. **Dlouhé podržení OK + `MENU`/`INFO`/`BOOKMARK`:** Všude, kde jsou na TV skryté sekundární akce (Série, Epizody, karty Knihovny), reaguje karta jak na `onLongClick`, tak na klávesy `KEYCODE_MENU`, `KEYCODE_INFO` a `KEYCODE_BOOKMARK`. Pod seznamem je nenápadná nápověda `"Pro více možností podržte tlačítko OK"` (`11.sp White@40%–42%`).
5. **Stabilita fokusu při asynchronním načítání:** Např. ve `TvStreamPickerOverlay` se automatický focus na 1. položku vyžádá **pouze jednou** pro danou kombinaci `(pickerMode, activeFilter, sortMode)`, aby později doručené streamy z pomalejších doplňků nikdy neukradly uživateli focus.

### 6.2 Desktop — Myš + Klávesnice bez kolizí (`DesktopTvCompat.kt`)
1. **`DesktopInputMode.isKeyboard`:** Kořenový modifier `.trackDesktopInputMode()` přepne na `true` při stisku šipek nebo `Tab`, a zpět na `false` při jakémkoliv pohybu myši, kliknutí nebo scrollu kolečkem.
2. **Jednotné zvýraznění `isActive`:** Shimy `Surface`, `Card`, `ListItem`, `Tab` i modifier `.tvActiveState` počítají:
   ```kotlin
   val isActive = isHovered || (isFocused && DesktopInputMode.isKeyboard)
   ```
   Díky tomu při práci s myší **nikdy nezůstávají zaseknuté focus rámečky** na posledně kliknutém prvku.
3. **Interakce v režimu myši:**
   - Záložky v horním `TabRow` a sekce v Knihovně/Nastavení se v režimu myši přepínají **kliknutím** (nikoliv náhodným přejetím), zatímco náhled epizody a EPG kanálu se aktualizuje živě při hoveru (`onHoverChanged`).
   - Všechny klikatelné prvky používají kurzor `PointerIcon.Hand`.
   - `ESC` prochází LIFO zásobníkem `DesktopBackDispatcher` (přes `BackHandler`), `F11` přepíná fullscreen, `F3` otevírá Hledání, `F4` Živou TV.

---

## 7. Systém škálování UI a HiDPI (`UiScaleCalculator.kt` + `DesktopDisplayScale.kt`)

**Architektonický vzor (povinný v obou `KelpTvRootApp.kt`):**
1. Vnější `BoxWithConstraints` změří **neškálované** rozměry viewportu a systémovou `LocalDensity`.
2. Čistá funkce `UiScaleCalculator.computeDesktopScale(...)` / `computeAndroidTvScale(...)` vypočte `UiScaleDiagnostics` (`effectiveDensity`, `effectiveFontScale`).
3. Vnitřní `CompositionLocalProvider(LocalUiScaleDiagnostics provides ..., LocalDensity provides overriddenDensity)` obalí celé téma a UI.
   - **Proč:** Měření probíhá před přepsáním `LocalDensity` → **nulová zpětnovazební smyčka**, a samotný nativní video povrch (`SurfaceView` / `libmpv`) není škálováním UI degradován (4K video zůstává ostré).

### Parametry podle platformy
- **Desktop (referenční plocha `1920×1080 dp`):**
  - Pokud OS/AWT již hlásí HiDPI (`awtScale > 1.05f`, např. Windows HiDPI / macOS Retina / Linux s `GDK_SCALE=2`), **nikdy nedvojnásobí měřítko** (`effectiveOsHint = 1f`).
  - Pokud AWT hlásí `1.0` (časté na 4K Linux tabletech pod Waylandem/XWaylandem), `DesktopDisplayScale.probe()` zjišťuje reálný faktor ze 4 zdrojů (bere maximum): (1) `GDK_SCALE * GDK_DPI_SCALE`, `QT_SCALE_FACTOR`, `ELM_SCALE`, (2) `xrdb -query` → `Xft.dpi / 96f`, (3) `Toolkit.screenResolution / 96f`, (4) fyzické rozlišení `>= 2400×1350` → `min(W/1920, H/1080)`.
  - Počáteční okno: `1440×900` logických `dp` vynásobených zjištěným Linux HiDPI faktorem (max `88 %` šířky × `86 %` výšky, min `960×600`).
  - Manuální rozsah v Nastavení: `70–275 %` (presety `auto, 85, 100, 115, 125, 150, 175, 200, 225, 250 %`), písmo `75–150 %`.
  - **Okamžité klávesové zkratky:** `Ctrl +` / `Ctrl -` (±10 %, rozsah `75–250 %`), `Ctrl 0` (reset na *Automaticky*) + pravý horní toast na `1800 ms` (`#E6121212`, `1.dp White@25%`, `8.dp` rohy, `13.sp SemiBold`).
- **Android TV (referenční plocha `960×540 dp`):**
  - Certifikované Android TV normalizuje OS na `960×540 dp` → `appliedFactor = 1.0f`.
  - Pojistka pro necertifikované TV boxy / tablety hlásící chybnou hustotu: při `vpW > 1060 && vpH > 600` škáluje `min(vpW/960, vpH/540)` (`1.0..2.5×`); při `vpW < 820 && vpH < 460` zmenšuje `0.75..1.0×`.
  - Manuální rozsah: UI `75–160 %` (presety `auto, 85, 95, 100, 110, 120, 130, 140 %`), písmo `80–140 %`.

---

## 8. Kompletní specifikace obrazovek (Android TV vs. Desktop)

### 8.1 Globální chrom (`TvChromeScaffold` v `TvThemeAndChrome.kt`)
- **Horní lišta (`48.dp H × 22.dp V`, skryta na obrazovce `SETTINGS`):**
  - **Vlevo:** Avatar profilu (`KelpProfileAvatar`, `28.dp` čtverec, `RoundedCornerShape(4.dp)`, výchozí `#E50914` dospělý / `#46D369` dětský nebo jedna z 8 kurátorovaných barev avataru + bílý monogram iniciál nebo vektorová `KelpIcon`) + šipka `▾` (`12.sp #B3B3B3`).
  - **Uprostřed:** `TabRow` s 6 položkami: `SEARCH` (pouze lupa `18.dp`, `14×8.dp` pad), `Domů`, `Filmy`, `Seriály`, `TV`, `Knihovna` (`15.sp`, `18×8.dp` pad, aktivní pilulka `#282828`, na Desktopu hover `#1F1F1F` / aktivní hover `#383838`).
  - **Vpravo:** Oficiální vektorové logo KELP (`KelpBrandLogo(height = 26.dp)`, magentovo-červený Play symbol + bílý nápis `KELP`).
- **Levý navigační šuplík (`340.dp` šířka, `#0A0A0A`, `24×32.dp` pad):**
  - Hlavička aktivního profilu (`38.dp` `KelpProfileAvatar`, jméno + typ účtu / PIN), scrollovatelný seznam profilů k rychlému přepnutí (aktuální má `CHECK`, zamčené PINem mají `LOCK`), `"Přepnout profil"` (otevře celoobrazovkové *„Kdo se dívá?“*), `"Spravovat profily"`, `1.dp #282828` oddělovač, `"Nastavení"`, `"O aplikaci"`, `"Ukončit aplikaci"` (ikona `KelpIconType.POWER` s čistým uložením dat a ukončením aplikace), a dole nefokusovatelná brandová patička (`KelpBrandLogo(18.dp)` + `KelpVersion.DISPLAY`, aktuálně `v7.0.0-beta.3`).
  - **Správa profilů a „Kdo se dívá?“ (`KelpTvProfilesScreen.kt`, `KelpDesktopProfilesScreen.kt`, `MobileProfilesScreen.kt`):**
    - Volitelná startovní brána *„Kdo se dívá?“* (režimy `Při více profilech` / `Vždy` / `Nikdy`) s kartami `KelpProfileAvatar` (`136–144.dp` TV/Desktop, adaptivní mřížka Mobil), kartou `+ Přidat profil` a přepínačem do režimu úprav.
    - Plnohodnotný editor profilu (na Android TV v nativním OS `Dialog` s uzavřeným D-padem): jméno + rychlé presety, kurátorovaná paleta 8 avatarových barev, styl (iniciály nebo vektorová `KelpIcon`), dětský režim se skutečným TMDb filtrováním obsahu a volbou věkového limitu (`7+` / `12+`), 4místný solený `SHA-256` PIN zámek (chrání přepnutí profilu i vstup z dětského profilu do Nastavení/Správy profilů), per-profile preference jazyka/audia/titulků/streamů, kopírování doplňků mezi profily, přehled dat profilu a bezpečné vymazání/smazání s potvrzovacím dialogem včetně úklidu offline složky na disku.
  - Modál *O aplikaci*: centrovaný sloupec `560.dp` nad `Black@96%` (zobrazuje oficiální ikonu `KelpAppIcon(56.dp)`).

### 8.2 Domů / Filmy / Seriály (`KelpTvHomeScreen.kt`)
- Bez samostatného horního hero banneru — **hlavním spotlightem je samotná 1. řada**.
- Sekce na **Domů**: *Doporučujeme k přehrání* (`UpNext` + `Trending`), *Dnešní hlavní výběr pro vás*, *Populární filmy*, *Populární seriály*, *Právě přidané novinky*. Záložky **Filmy** a **Seriály** zobrazují 4 filtrované řady.
- **Android TV (`TvLeftPinnedPosterRow`):**
  - Aktivní karta je **trvale ukotvena na `x = 56.dp`**. Při fokusu řady plynule rozbalí šířku (`180 ms`) z `150.dp × 224.dp` (`2:3` plakát) na **`398.dp × 224.dp` (`16:9` backdrop + spodní Clear Art logo max `200×70.dp`)**.
  - Při `selectedIndex > 0` zleva vykukuje předchozí plakát (`42.dp × 224.dp`, `topEnd/bottomEnd = 8.dp`, `alpha = 0.38f`) + `14.dp` mezera = přesně `56.dp`.
  - Vpravo navazuje neinteraktivní řada dalších `2:3` plakátů (`150.dp × 224.dp`, `alpha = 0.38f`, nulový text na plakátech).
  - Přímo pod aktivní 16:9 kartou se vykreslí `TvFocusedMediaMetadataBlock` (`max 460.dp`): jednořádkové tagy (`Žánr • Rok • X řad • XX %`, `13.sp SemiBold`) + 3řádková synopse (`13.sp`, `lineHeight = 19.sp`).
  - Vše mimo aktivní fokusovanou řadu (včetně karty při fokusu v horní liště) je ztlumeno (`0.38f` karty / `0.42f` text).
- **Desktop (`DesktopHorizontalMediaCard`):**
  - **Nulové ztmavení (`alpha = 1.0f`)**, žádné ukotvování ani 2:3 plakáty.
  - Nadpis řady (`20.sp Bold`, `48.dp H`) s pravostrannými kruhovými tlačítky `‹` / `›` (`30.dp`, posun o ±3 karty).
  - Volně scrollovatelná `LazyRow` (`spacedBy(18.dp)`) s jednotnými `320.dp` širokými kartami: nahoře **`320×180.dp` (`16:9`)** obrázek (`10.dp` rohy, `1.dp White@14%` → `2.dp White` hover, scale `1.03f`), pravý horní odznak (`XX %` nebo `FILM`/`SERIÁL` na `Black@72%`), spodní Clear Art (`max 185×56.dp`); pod každou kartou titulek (`14.sp Bold`), tagy (`12.sp #B3B3B3`) a 2řádková synopse (`12.sp #757575`).

### 8.3 Detail titulu — 3krokový průchod (`KelpTvDetailAndStreamScreen.kt`)
Všechny 3 kroky (`OVERVIEW`, `SEASONS`, `EPISODES`) sdílí celoobrazovkový backdrop s dvojitým gradientem a horní lištu s tlačítkem `"Zpět"` + volitelným toastem.

1. **`OVERVIEW`:**
   - Clear Art logo (`max 340×92.dp`) nebo název (`34.sp Bold`), jednořádkové tagy (`Žánry • Rok • Délka/Řady • Hodnocení • stav zhlédnutí • Offline info`), 4řádková synopse (`max 560.dp`).
   - **Android TV:** přesně **3 tlačítka v jedné řadě** (`spacedBy(10.dp)`):
     1. Primární akce (*Výběr epizody* / *Přehrát offline* / *Pokračovat od MM:SS* / *Přehrát znovu* / *Přehrát film*)
     2. Kolekce (*Uložit do kolekce* / *V kolekci (N)*) → `TvTrappedSideSheetDialog`
     3. **`Další` (`MORE_VERT`)** → `TvTrappedSideSheetDialog` (offline stahování/pauza/smazání, jiný online zdroj, označit zhlédnuto, reset historie seriálu).
   - **Desktop:** `FlowRow` (`max 680.dp`) s přímými tlačítky (až 5 tlačítek: primární, *Jiné zdroje*, *Připravit/Smazat/Pozastavit offline*, *Kolekce*, *Zhlédnuto*) — bez mezikroku „Další“.
2. **`SEASONS`:**
   - Levý sloupec `460.dp`, monochromatický `LazyColumn` sérií s trailing stavem (`Offline N • Rozkoukáno/Zhlédnuto • X dílů • YYYY`).
   - **Android TV:** dlouhé podržení **OK** (`MENU`/`INFO`) na sérii otevírá boční sheet pro dávkové stažení (celá série / jen nezhlédnuté / dalších 3 nezhlédnuté), smazání offline série a označení celé série.
3. **`EPISODES`:**
   - Dvousloupcový layout (`spacedBy(36.dp)` TV / `40.dp` Desktop). Vlevo seznam epizod (`440.dp` TV / `450.dp` Desktop) se stavem `OFFLINE` / `X %` / `Rozkoukáno` / `Zhlédnuto` / délka.
   - **Android TV (pravý náhled):** čistý 0-tlačítkový náhled — `16:9` still (`max 420.dp`, bílý odznak `OFFLINE • velikost`, `4.dp` bílý progress bar), název (`19.sp Bold`), meta (`12.sp`), 6řádkový popis (`13.sp`). Akce epizody přes dlouhé podržení OK.
   - **Desktop:** vlevo přidává horní akční čipy série (*Připravit sérii offline* → `420.dp` dávkový drawer, *Označit sérii*) a inline `LazyRow` přepínač sérií; hover nad epizodou živě mění pravý náhled (`310×174.dp` still + `FlowRow` přímých akčních tlačítek pod popisem).

### 8.4 Dialog výběru streamu (`TvStreamPickerOverlay`)
- **Kontejner:** `Black@94%`, centrovaný sloupec `max 860.dp` (TV v OS `Dialog`) / `max 920.dp` (Desktop overlay).
- **Struktura shora dolů:**
  1. **Hlavička:** Název titulu (+ `  •  S01E02`), podtitulek s počtem prohledaných doplňků a zdrojů, vpravo tlačítko `"Zavřít"`.
  2. **Živý indikátor vyhledávání:** tenká `2.dp` bílá lišta během načítání doplňků.
  3. **Řada filtrů a řazení:** dynamické pilulky `StreamQuickFilter` s počty (`Vše`, `CZ dabing`, `CZ / SK`, `4K`, `1080p`, `HDR / DV` — zobrazují se jen filtry s `count > 0`) + vpravo přepínač řazení (`Řadit: Doporučené / Rozlišení / Jazyk CZ/SK / Velikost ↓ / Velikost ↑`). Desktop navíc při `>= 2` doplňcích přidává cyklovací pilulku `Zdroj: Vše / <doplněk>`. **Žádný přepínač do stahování v režimu `PLAY`!**
  4. **Seznam karet (`TvRichStreamCard`, `9.dp` rohy):**
     - **Levý blok (`68–72.dp`):** výrazné rozlišení (`4K`, `2K`, `1080p`, `720p`, `SD`, `?`, případně `OFFLINE` + ikona) a pod ním zdroj (`REMUX`, `BLURAY`, `WEB-DL`, `WEBRIP`, `HDTV`, `ULOŽENO`).
     - **`1.dp × 34.dp` vertikální dělič.**
     - **Střed (`weight(1f)`):** řada max 6 (TV) / 7 (Desktop) strukturovaných odznaků s monochromatickou inverzí + jednořádkový název souboru `• název doplňku`.
     - **Pravý blok (`min 82–90.dp`, zarovnáno vpravo):** velikost (`13.sp Bold`, např. `14.2 GB`) a pod ní odhadovaný bitrate (`18.4 Mbps`) nebo akční popisek (`Přehrát` / `Stáhnout` / `Použít vzor`).
  5. **Spodní inspektor celého názvu (`#101010`, `8.dp` rohy):** 2 řádky plného názvu souboru právě fokusovaného/hoverovaného streamu (aby se nic neztratilo za `…`) + technické detaily (doplněk, kontejner, počet externích titulků, varování vysokého bitratu).

### 8.5 Vyhledávání (`TvSearchScreen` v `KelpTvSearchLiveTvLibraryScreen.kt`)
- **Android TV:**
  - Levý sloupec `236.dp`: vždy viditelná kompaktní bezrámečková klávesnice — horní akce (`Mezera`, `⌫`, `Smazat`, `34.dp`), `6×6` mřížka znaků (`a–z`, `0–9`, `34.dp`, `4.dp` mezery), pod ní scrollovatelná `"Nedávná vyhledávání"` (max 6 + `"Vymazat historii"`). Přijímá i vstup z Bluetooth/HW klávesnice.
  - Pravá plocha: podtržený náhled dotazu (`18.sp`) + 1 cyklovací pilulka filtru (`Filtr: Vše / Filmy / Seriály`), klidná jednořádková lišta (`24.dp`) s názvem a metadaty právě fokusovaného plakátu (nulové poskakování layoutu), pod ní **`GridCells.Fixed(4)` pravých `2:3` plakátů** (`aspectRatio(2f / 3f)`, alpha `1.0f` fokus / `0.50f` ztmaveno při aktivitě mřížky / `0.80f` v klidu; štítek `FILM`/`SERIÁL` pouze na fokusovaném plakátu).
- **Desktop:**
  - Levý scrollovatelný panel `248.dp`: kategorie s živými počty (`Všechny tituly`, `Filmy`, `Seriály`), `"Nedávná vyhledávání"` + `"Vymazat"`, volitelné rozbalení `"Klávesnice na obrazovce"` (ve výchozím stavu skryto).
  - Pravá plocha: skutečné editovatelné podtržené pole `BasicTextField` (`max 760.dp`, `20.sp SemiBold`, podtržení `1.5.dp White@85%` ve fokusu, tlačítko `"Vymazat"`) a responzivní mřížka **`GridCells.Adaptive(minSize = 260.dp)` karet `16:9`** (`aspectRatio(16f/9f)`, `10.dp` rohy, odznaky typu a hodnocení v horních rozích, název a rok/žánr pod kartou — nikdy duplicitní text přes plakát).

### 8.6 Živá TV & EPG (`KelpTvLiveTvScreen.kt` / `MobileLiveTvScreen.kt`)
- **Horní řada:** Ovládací pilulky **`Průvodce ↔ Časová mřížka`**, vyhledávání (OSK na TV / inline `BasicTextField` na Desktopu a Mobilu, filtruje kanály i běžící/nadcházející EPG pořady), `"Zdroje (N)"` a `"Obnovit"` jsou na **začátku horní lišty** (shodně na Android TV i Mobilu), následované chytrými pilulkami skupin (`Oblíbené`, `Naposledy`, `Všechny kanály` + neskryté skupiny ze zdrojů) včetně tenké `2.dp` bílé linky průběhu při načítání.
- **Prázdný stav:** Čistá výzva se 3 akčními pilulkami (`+ Přidat M3U playlist`, `+ Připojit Xtream Codes`, `+ Přidat EPG (XMLTV)`).
- **Zobrazení 1 — Dvousloupcový průvodce kanálů (výchozí):**
  - Vlevo seznam kanálů (`396.dp` TV / `390.dp` Desktop / `340.dp` Tablet) s reálnými logy (`KelpAsyncImage` + monogram fallback), číslem kanálu, hvězdičkou oblíbených, odznakem `ARCHIV`, právě vysílaným pořadem a živým `2.dp` ukazatelem průběhu (aktualizovaným přes `controller.nowEpochSeconds`). Android TV při přechodu doleva z EPG vždy vrací focus na **přesně vybraný kanál**; dlouhé podržení OK / `MENU` / `INFO` otevírá `TvTrappedSideSheetDialog` s možnostmi kanálu (oblíbený, ruční přiřazení EPG kanálu, časový posun EPG, skrytí).
  - Vpravo hlavička kanálu (`Spustit živě`, `Oblíbený`, `Další`), souhrn právě běžícího pořadu, **výběr dne (`Včera / Dnes / Zítra / …`)** a EPG časová osa s automatickým posunem na právě běžící pořad. Kliknutí na pořad otevírá detailní modál (plný popis, kategorie, díl, hodnocení) s kontextovou akcí (*Spustit živě* / *Přehrát z archivu* / *Přepnout na kanál*).
- **Zobrazení 2 — 2D EPG časová mřížka (`isTimelineMode`):**
  - Horní náhledový pruh právě vybraného/hoverovaného pořadu, přepínač dnů + tlačítko `Teď` + posun `-2 h / +2 h`, levý sloupec kanálů synchronizovaný s časovou osou (3h okno s časově ukotveným D-padem na TV; 24h plynulý `desktopHorizontalScroll` / `horizontalScroll` na Desktopu a Mobilu) a jasná svislá bílá linie aktuálního času („Teď“).
- **Správa zdrojů:** Zobrazuje diagnostiku každého zdroje (`X kanálů • Y s EPG`, `Vypnuto`, nebo konkrétní chybu), podporuje úpravu existujícího zdroje, povolení/zakázání, volbu výstupního formátu Xtream (`TS` / `HLS .m3u8`), vlastní `User-Agent`, časový posun EPG, obnovení skrytých kanálů a bezpečné smazání s **potvrzovacím dialogem**. Podporuje streamované XMLTV i komprimované `.xml.gz` s perzistentní SQLite cache pro okamžitý start.

### 8.7 Rozšířená knihovna (`KelpTvExtendedLibraryScreen.kt`)
- 4 sekce v levém panelu: **Rozkoukané** (`PLAY`), **Kolekce** (`COLLECTION`, výchozí *Oblíbené* + libovolné vlastní), **Stažené** (`DOWNLOAD`), **Historie** (`TIMELINE_LIST`) + spodní nefokusovatelná karta statistik profilu a offline úložiště (`#101010`, `10.dp` rohy).
- 6 filtrů (*Vše, Filmy, Seriály, Offline, Nezhlédnuté, Zhlédnuto*) a 4 řazení (*Nedávné, A–Z, Rok, Hodnocení*).
- **Android TV:** levý rail `226.dp` (ztmavuje se na `0.55f` při práci vpravo), vpravo fokusovaná hlavička + 2 cyklovací pilulky (`Filtr`, `Řadit`) + **`GridCells.Fixed(4)` vertikálních plakátů `148×216.dp`** (unfocused `0.48f`, bílý `OFFLINE` vlevo nahoře, `S1:E2`/`ZHLÉDNUTO` vpravo nahoře, `4.dp` progress dole). Dlouhé podržení OK otevírá 3krokový `TvTrappedSideSheetDialog` (Akce → Kolekce → Nová kolekce s presety i virtuální klávesnicí). Záložka *Stažené* je zploštělý 1sloupcový `LazyColumn` s akcemi v side-sheetu.
- **Desktop:** levý rail `234.dp` bez ztmavení, kompaktní živý textový filtr (`190.dp` `BasicTextField`), přejmenování kolekcí v modálu, **`GridCells.Fixed(3)` širokoúhlých karet (`height = 168.dp`)** s přímým tlačítkem `⋮` (`MORE_VERT`) pro boční šuplík, a v záložce *Stažené* seskupený rozbalovací manažer s `92×54.dp` náhledy, `4.dp` progress bary a přímými inline tlačítky (Pozastavit/Pokračovat/Zkusit znovu/Přehrát offline/Smazat).

### 8.8 Přehrávač videa a OSD (`KelpTvPlayerScreen.kt` + dedikovaný `KelpTvLivePlayerScreen.kt` / `MobileLivePlayerScreen.kt`)
- **VOD přehrávač — Spodní OSD (auto-skrytí po `5 s` při přehrávání):**
  - **Řada 1:** vlevo podtitulek (`S1, E1  •  Název epizody` nebo `Rok  •  4K  •  HEVC`, `14.sp`) + velký titul (`30.sp Bold`); vpravo 2 kruhová tlačítka (`44.dp`, `SUBTITLES`, `AUDIO_WAVE`).
  - **Řada 2 (Časová osa Canvas `16.dp`):** lišta `5.dp` (`7.dp` ve fokusu), tmavé `2.5.dp` mezery kapitol, vertikální playhead `2×11.dp` (`3×15.dp` ve fokusu). Pod lištou se po ose posouvá aktuální čas (`13.sp Bold`) + `18.dp` kroužek Play/Pause + aktivní kapitola; vpravo zbývající čas (`-MM:SS`). Desktop podporuje kliknutí na osu (seek).
  - **Řada 3 (Transportní šuplík):** `-10 s`, `Pauza/Přehrát`, `+10 s`, `Stop`, `Díly` (u seriálů), `Možnosti přehrávače`. Na Android TV řada vykukuje zespodu (`offsetY = 22.dp`, `alpha = 0.42f`) a při přechodu dolů plynule vyjede nahoru (`220 ms`).
- **Dedikovaný přehrávač Živé TV (`KelpTvLivePlayerScreen` / `MobileLivePlayerScreen`):**
  - Striktně oddělený od VOD (nikdy neznečišťuje `watched_items`, žádný falešný Up Next ani Skip Intro).
  - **3 režimy OSD řízené reálnou schopností streamu (`PlayerState.canSeek`, `isLiveStream`, `isDynamicLiveWindow`):**
    1. **Nepřetáčitelný živý stream (`LIVE` + `!canSeek`):** **Žádný interaktivní seekbar, žádná tlačítka `±10 s` ani rychlost přehrávání.** Místo toho čistě informativní monochromatická hlavička s logem kanálu, bílým štítkem `ŽIVĚ`, právě vysílaným pořadem, neinteraktivní `3.dp` linkou průběhu EPG pořadu (`HH:mm – HH:mm`) a řádkem `Následuje: HH:mm • …`.
    2. **Živý DVR / Timeshift stream (`LIVE` + `canSeek`):** Časová osa v rozsahu dostupného DVR okna, štítek `ŽIVĚ` / `Zpožděno (-MM:SS)` a přímé tlačítko `Na živě`.
    3. **Archiv / Catchup (`CATCHUP`):** Plná přetáčitelná časová osa pořadu, štítek `ARCHIV`, tlačítko `Přepnout na živě` a přechod na další pořad v archivu.
  - **Přepínání kanálů (Zapping) a in-player průvodce:** `CH+/CH-` (`PageUp/PageDown`, na TV i `UP/DOWN` při skrytém OSD), numerické přepínání (`0–9` s plovoucím číselníkem), rychlý kompaktní zapping banner (`3.5 s`), boční in-player overlay `Kanály a EPG` bez přerušení přehrávání, a čistě monochromatická technická hlavička (reálné rozlišení + FPS + video/audio kodek) a chybová obrazovka s `Zkusit znovu` / `Další kanál` / `Zpět do průvodce`.
- **Plovoucí překryvy VOD (`BottomEnd`, `end = 56.dp`, nad OSD ve výšce `224.dp`, jinak `48–52.dp`):**
  - **Skip Intro / Recap:** plovoucí pilulka `"Přeskočit intro"` / `"Přeskočit shrnutí"`.
  - **Další díl (Up Next):** karta `380–520.dp` (`#141414@96%`, `14.dp` rohy, `1.dp White@28%`) s **12s odpočtem** a tlačítky `"Přehrát (Xs)"`, `"Jiný stream"`, `"Zrušit"`.
- **4 modály (`AUDIO`, `SUBTITLES`, `EPISODES`/`CHANNELS`, `OPTIONS`):** centrované `max 580.dp` přes `Black@90%`, `ListItem` řádky s označením `"Aktivní"`.
- **Externí titulky:** dole uprostřed (`72.dp H`, vertikálně `210.dp` při OSD / `subtitleBottomOffsetDp` bez OSD), `6.dp` rohy, `Black@subtitleBgOpacity`, velikost `18–42.sp`.

### 8.9 Nastavení (`KelpTvSettingsScreen.kt` / `MobileSettingsScreen.kt`)
- Horní navigační lišta je na TV a Desktopu **skrytá**, aby šipka Nahoru nikdy neodešla na jinou záložku.
- **Čtyři přehledné tematické skupiny** s jednoúčelovými kategoriemi (13 kategorií na Android TV & Desktopu, 12 na Android Mobile bez spořiče obrazovky), aby žádná obrazovka nebyla přehlcena:
  1. **Obsah a zdroje:** *Doplňky* (pořadí `↑/↓`, instalace z URL i `.json` souboru, přímé `BasicTextField` na Desktopu a Mobilu), *Lokální složky*, *Streamy a P2P* (filtry, řazení, vestavěné P2P / TorrServer).
  2. **Přehrávání:** *Přehrávání* (AFR, posun, poměr stran, Skip Intro, Up Next, gesta/PiP na Mobilu), *Zvuk a jazyky* (výchozí audio/titulky, kanály, hlasitost, passthrough), *Titulky* (živý náhled, styl, zpoždění, kódování `UTF-8 / Windows-1250 / ISO-8859-2`), *Dekodér a síť* (automatická detekce HW, HW/SW dekodér, 150 MB+ síťový buffer, rychlé klíčové přetáčení `hr-seek=no` a na Desktopu sbalitelný blok *Pokročilé nastavení GPU a MPV* s volbou `vo=gpu`/`gpu-next`/`sw`, `Vulkan`/`OpenGL`/`D3D11`, GPU profilů a HDR tone-mappingu).
  3. **Zařízení a data:** *Synchronizace* (samostatný modál *Přidat zařízení*, správa spárovaných zařízení, sbalitelný blok *Pokročilé nastavení*), *Offline stahování* (přehled úložiště, Wi-Fi limit, automatické mazání), *Zálohy a úložiště* (diagnostika, export/import knihovny i plné zálohy, RAM/DB údržba).
  4. **Aplikace a systém:** *Profily a vzhled* (profily, jazyk, měřítko UI / písma, průvodce), *Spořič obrazovky* (pouze Android TV & Desktop), *Systém a údržba* (aktualizace v `sideload`, diagnostika a export reportu, reset).
- **Vizuální styl řádků (TV & Desktop):** Levý rail (`296.dp`) seskupuje kategorie pod jemné kapitálkové nadpisy s živými 1řádkovými podtitulky. Vpravo je hlavička s názvem + 1řádkovým popisem kategorie a seznam samostatných monochromatických karet (`#0E0E0E`, `1.dp White@9%`, `10.dp` rohy, `8.dp` mezery → ostrá `#FFFFFF` / `#000000` fokus/hover inverze). Výběrové položky (`TvMonochromeChoiceItem`) zobrazují čistou pilulku `‹ Hodnota ›` místo zahlcujícího výpisu všech možností.
- Android TV ztmavuje neaktivní sloupec (`0.42f` / `0.38f`); Desktop ani Mobile neztmavují (kromě textového vstupu na Desktopu `0.35f`).

### 8.10 Spořič obrazovky a přehrávač při pauze (pouze Android TV & Desktop)
- **Spořič v menu (`TvMenuScreensaverDialog` / `DesktopMenuScreensaverOverlay`):**
  - Spouští se **výhradně v menu** při nečinnosti mimo přehrávání (výchozí **3 min**, volitelné `Vypnuto / 1–15 min`), nikdy se nespouští při pozastaveném přehrávání; respektuje dětský profil (`isKids`) a offline fallback ze stažených titulů (případně čistě černé OLED plátno s logem `KELP` a hodinami).
  - Celoobrazovkové `16:9` backdrop snímky (`w1280`) se střídají po **8 s** (volitelné `5–20 s`) přes `Crossfade (1000 ms)` s jemným Ken Burns pohybem (`1.00× → 1.06×`), přednačtením dalšího snímku a periodickým OLED pixel-shiftem (`±10 dp`).
  - Vpravo nahoře oficiální `KelpBrandLogo(30.dp)` + volitelné hodiny (`HH:mm`); vlevo dole volitelné Clear Art logo (`max 320×84.dp`) nebo název (`32.sp Bold`) a jednořádková metadata. První probouzecí klávesa / klik / pohyb myši (`>= 8 px`) spořič bezpečně zavře a pohltí událost.
- **Spořič v přehrávači při pauze (`TvVodPauseShowcaseOverlay` / `DesktopVodPauseShowcaseOverlay` + `Live` varianta):**
  - Při pozastaveném přehrávání a nečinnosti (výchozí **15 s**, volitelné `Vypnuto / 10–60 s`) skryje spodní OSD i titulky a přes dvojitý kinematografický gradient zobrazí Clear Art logo (`max 360×104.dp`), název epizody, technická metadata, synopsi, subtilní `3.dp` průběh se zbývajícím časem a odhadovaným časem konce, plus vpravo nahoře tlumené `KelpBrandLogo(22.dp)` a hodiny (bez automatické eskalace do spořiče menu).
  - Šipky / `Zpět` / `Esc` / pohyb myši (`>= 8 px`) vrátí klasické OSD v pauze; `Play/Pause` / `Mezerník` (nebo klik na Desktopu) rovnou obnoví přehrávání.

---

## 9. Kontrolní seznam a anti-patterny (Čemu se vyhnout)

- **NIKDY** nepřidávej barevné akcenty (`Crimson`, `Gold4K`, `CyanHdr`, pastelové pilulky) na běžná tlačítka, focus rámečky nebo technické odznaky streamů — drž se čisté monochromatické inverze.
- **NIKDY** nevkládej emoji znaky do textů ani tlačítek — použij `KelpIconType`.
- **NIKDY** nedávej na Android TV více než 3 akční tlačítka do přehledu detailu ani přepínač stahování do režimu `PLAY` ve Stream Pickeru.
- **NIKDY** nepoužívej `onFocusChanged { isFocused = it.isFocused }` pro barvení obsahu na Desktopu — použij `.tvActiveState` / `LocalTvItemActive`, jinak se barvy textu a pozadí rozjedou při hoveru myší.
- **NIKDY** nepoužívej prosté `item.id` jako klíč v `LazyVerticalGrid` / `LazyRow` — vždy zahrň `item.type.name`.
- **NIKDY** nedávej `BoxWithConstraints` až dovnitř přepsaného `LocalDensity` — výpočet měřítka musí stát vně, jinak dojde k nekonečné rekompozici.
- **NIKDY** nekombinuj 2:3 plakáty s roztažením bez `aspectRatio(2f / 3f)` ani nekopíruj TV spotlight dimming na Desktop nebo Mobile karty.

---

## 10. Specifikace pro Android telefony a tablety (`mobileApp/`)

Mobilní aplikace sdílí 100 % vizuální identity KELP (čistá OLED černá `#000000`, monochromatická inverze `#FFFFFF`/`#000000`, akcent pouze na logu a avataru, nula emoji, čeština), ale je ergonomicky navržena čistě pro dotyk bez TV závislostí:

- **Nulové ztmavování (`alpha = 1.0f`):** Stejně jako Desktop nepoužívá spotlight ztmavování neaktivních karet.
- **Adaptivní navigace (`MobileChromeScaffold`):**
  - **Telefon (`< 600.dp`):** Horní OLED lišta (`KelpBrandLogo(22.dp)`, tlačítko synchronizace, profilový avatar otevírající profilový sheet) + spodní 4položková lišta (`#0A0A0A`, `1.dp White@10%` linka): *Domů*, *Hledat*, *TV*, *Knihovna*.
  - **Tablet / Foldable (`>= 600.dp`):** Levý `NavigationRail` (`78.dp`) + adaptivní mřížky (`GridCells.Adaptive`).
- **Domů:** Pilulkový přepínač *Vše / Filmy / Seriály*, celoširoká Hero spotlight karta s Clear Art logem, Pull-to-Refresh (obnoví katalog i spustí synchronizaci), širokoúhlé `16:9` karty *Pokračovat ve sledování* a řady `2:3` plakátů (`118×177.dp`).
- **Detail & Stream Picker:** Jedna vertikálně scrollovatelná obrazovka (backdrop, Clear Art, celoširoké bílé CTA, kompaktní akční řada včetně tlačítka *Na TV* při spárování v LAN, inline pilulky sérií a seznam epizod s `16:9` náhledy). Výběr streamů běží v `ModalBottomSheet` při přísném zachování oddělení `PLAY` vs. `DOWNLOAD_*`.
- **Přehrávač (`MobilePlayerScreen` + `MobileLivePlayerScreen`):** Dotyková gesta (dvojklik `±10 s` a horizontální scrub **pouze** u přetáčitelných VOD/Archiv/DVR streamů — u nepřetáčitelné Živé TV blokováno; tah vlevo = jas, tah vpravo = hlasitost, dlouhé podržení = `2×` rychlost u VOD/Archivu, pinch-to-zoom `Přizpůsobit / Vyplnit`), zámek obrazovky, adaptivní Picture-in-Picture (při nepřetáčitelné Živé TV nabízí `Předchozí kanál / Pauza / Další kanál`, jinak `±10 s`), Media3 `MediaSession`, in-player `ModalBottomSheet` přepínač kanálů a EPG, a panely pro Audio/Titulky/Možnosti.
- **Nastavení (`MobileSettingsScreen`):** Hlavní obrazovka seskupuje **12 jednoúčelových kategorií** do 4 OLED karet (*Obsah a zdroje*, *Přehrávání*, *Zařízení a data*, *Aplikace a systém*) s živým stavem u každého řádku a 1řádkovým popisem v hlavičce detailní stránky.
- **Synchronizace (sdílená napříč Mobile, TV i Desktopem):** V *Nastavení → Synchronizace* je vektorový QR kód (`KelpQrCodeCanvas`), 6znakový jednorázový párovací kód, CameraX + ZXing QR skener (v `:mobileApp`), seznam spárovaných zařízení a sbalitelná pokročilá volba LAN/Relay/serveru.

---

## 11. Úvodní průvodce (Onboarding napříč všemi platformami)

Čistá instalace KELP na **Android TV** (`KelpTvOnboardingScreen.kt`), **Android Mobile & Tablet** (`MobileOnboardingScreen.kt`) i **Desktopu** (`KelpDesktopOnboardingScreen.kt`) zobrazí 4krokového monochromatického průvodce řízeného stavem `KelpAppController.showOnboarding` (existující instalace s uloženými daty jej automaticky přeskočí; kdykoliv lze spustit z *Nastavení → Vzhled a aplikace → Spustit úvodního průvodce*):

1. **Vítejte (`WELCOME`):** Brandové logo `KelpBrandLogo` (jediný barevný prvek), 3 neutrální karty schopností a 2 větve: *Začít nové nastavení* nebo *Už mám KELP na jiném zařízení* (přímý skok na krok 4 — párování), plus trvale dostupné *Přeskočit*.
2. **Jazyk a profil (`PROFILE_LANGUAGE`):** Volba jazyka katalogu (`cs-CZ`, `sk-SK`, `en-US`), živý náhled profilového avataru (`Crimson` / `MatchGreen`), přejmenování hlavního profilu (presety + OSK na TV / `BasicTextField` na Desktopu a Mobilu) a přepínač *Dětský profil*.
3. **Zdroje obsahu (`SOURCES`):** Přísně neutrální instalace doplňků z URL (`manifest.json` / `addon.json`) a volitelného M3U playlistu Živé TV; na Android TV včetně nápovědy k pohodlnému spárování s telefonem v dalším kroku.
4. **Synchronizace zařízení (`SYNC_PAIR`):** Nativní QR skener CameraX + ZXing na mobilu, vektorový `KelpQrCodeCanvas` + 6znakový párovací kód na všech platformách a přímé spuštění aplikace tlačítkem *Spustit KELP*.
