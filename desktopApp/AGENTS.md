# `desktopApp/` — Instrukce pro Desktop (Linux & Windows)

Před jakoukoliv změnou UI v tomto modulu si přečti kompletní designovou specifikaci v [../docs/DESIGN_SYSTEM.md](../docs/DESIGN_SYSTEM.md).

---

## 1. Kompatibilní vrstva `DesktopTvCompat.kt` (Myš + Klávesnice)

Desktop sdílí strukturu obrazovek s Android TV přes vlastní shimy v `desktopApp/src/main/kotlin/page/kelp/desktop/DesktopTvCompat.kt` (`Surface`, `Card`, `ListItem`, `TabRow`, `Tab`, `Switch`, `Button`, `BackHandler`, `KeyEvent`).

### Kritická pravidla pro Desktop interakce
1. **Respektuj `DesktopInputMode.isKeyboard`:**
   - Kořenový `.trackDesktopInputMode()` přepíná do režimu myši při jakémkoliv pohybu, kliku nebo scrollu, a do režimu klávesnice při šipkách / `Tab`.
   - **NIKDY** nepoužívej pro vizuální barvení textu/ikon holé `.onFocusChanged { isFocused = it.isFocused }` — vždy použij **`.tvActiveState { isActive = it }`** nebo čti **`LocalTvItemActive.current`**, aby barva obsahu seděla s hoverovaným bílým pozadím a po odjetí myši nezůstával zaseknutý focus.
2. **Nulové spotlight ztmavování:**
   - Na rozdíl od Android TV mají desktopové obrazovky (Domů, Hledání, Knihovna, Nastavení) **`alpha = 1.0f`** napříč řadami i sloupci (jediná výjimka je ztlumení levého sloupce Nastavení na `0.35f` při otevřeném vstupním formuláři).
3. **Nativní ergonomie myši a klávesnice:**
   - Každý klikatelný prvek má `PointerIcon.Hand`.
   - Skutečný textový vstup používá `BasicTextField` (`PasswordVisualTransformation` pro hesla) + podporu vkládání ze schránky (`LocalClipboardManager`, `Ctrl+V`).
   - Hover nad epizodou v detailu nebo kanálem v Živé TV živě aktualizuje pravý náhled (`onHoverChanged`).
   - V přehrávači (`KelpTvPlayerScreen.kt`): pohyb myši zobrazí OSD, kliknutí na video přepne OSD/pauzu (s 350 ms ochranou proti dotykovému `MOUSE_MOVED` před prvním tapem), kliknutí i tažení prstem/myší po Canvas časové ose provede plynulý seek (`awaitEachGesture`) a spodní transportní řada zůstává v režimu myši plně rozbalená.
   - `ESC` prochází LIFO zásobníkem `DesktopBackDispatcher` přes `BackHandler`.
4. **Dotykové scrollování na Linux/Windows tabletech (`DesktopTouchScroll.kt`):**
   - OpenJDK AWT na Linuxu (X11 / Wayland+XWayland) doručuje jednoprstý dotyk jako `MouseEvent` (`PointerType.Mouse`), pro který Compose `ScrollableNode` nativně blokuje drag (`CanDragCalculation = { it != PointerType.Mouse }`).
   - **VŽDY** používej `DesktopLazyColumn`, `DesktopLazyRow`, `DesktopLazyVerticalGrid`, `Modifier.desktopVerticalScroll(...)` a `Modifier.desktopHorizontalScroll(...)` (místo holých `LazyColumn`/`LazyRow`/`LazyVerticalGrid`/`verticalScroll`/`horizontalScroll`), aby všude fungovalo 1:1 tažení prstem s inerciálním dojezdem (fling), vnořená koordinace `DesktopLazyRow` uvnitř `DesktopLazyColumn`, a korektní zrušení `clickable` během scrollu.
   - `KelpTvRootApp.kt` poskytuje škálovanou `LocalViewConfiguration` (`computeDesktopTouchSlopPx` = `10.dp` v aktivní `LocalDensity`), aby touch slop seděl i na 4K Linux tabletech.

---

## 2. Závazné Desktop designové odlišnosti oproti TV

- **Domů (`KelpTvHomeScreen.kt`):** jednotné širokoúhlé `16:9` karty (`320×180.dp`, `10.dp` rohy, scale `1.03f`, titulek + tagy + 2řádková synopse pod každou kartou) + kruhová scroll tlačítka `‹` / `›` (`30.dp`) v hlavičce řady (posun o ±3 karty).
- **Detail (`KelpTvDetailAndStreamScreen.kt`):** v Overview `FlowRow` s až 5 přímými akčními tlačítky (bez mezikroku „Další“); v Episodes inline `LazyRow` přepínač sérií, přímé akční čipy série (*Připravit sérii offline* → `TvSeasonBatchOfflineModal`, *Označit sérii*) a přímá `FlowRow` tlačítka pod náhledem epizody (`310×174.dp`).
- **Stream Picker (`TvStreamPickerOverlay`):** šířka `max 920.dp`, až `7` odznaků na kartě, při `>= 2` doplňcích přidává cyklovací pilulku filtru zdroje (`Zdroj: Vše / <doplněk>`), spodní inspektor reaguje i na hover myší. V režimu `PLAY` nesmí být tlačítka pro stažení na řádcích streamů!
- **Vyhledávání (`TvSearchScreen`):** levý scrollovatelný panel `248.dp` (kategorie s počty, historie + `Vymazat`, volitelná skrytá OSK), vpravo editovatelný podtržený `BasicTextField` (`max 760.dp`) a adaptivní mřížka **`GridCells.Adaptive(260.dp)` `16:9` karet** s klíčem `(type, id, index)`.
- **Knihovna (`KelpTvExtendedLibraryScreen.kt`):** levý rail `234.dp`, živý textový filtr (`190.dp`), přejmenování kolekcí, 3sloupcová mřížka širokoúhlých karet (`168.dp` výška) s tlačítkem `⋮` (`MORE_VERT`), a seskupený rozbalovací offline manažer s inline tlačítky a progress bary.
- **Nastavení (`KelpTvSettingsScreen.kt`):** tlačítko `"Zpět"` v hlavičce, položka `"Složka pro offline obsah"`, a presety měřítka UI `auto, 85..250 %` s nápovědou zkratek `Ctrl + / - / 0`.

---

## 3. HiDPI škálování a globální klávesové zkratky

- **`DesktopDisplayScale.kt`:** Detekuje skutečný HiDPI faktor na Linuxu (X11/Wayland/XWayland, kde AWT na 4K tabletech často hlásí `1.0`) přes proměnné prostředí (`GDK_SCALE`, `QT_SCALE_FACTOR`, `ELM_SCALE`), `xrdb -query` (`Xft.dpi`), `Toolkit.screenResolution` a fallback podle fyzického rozlišení (`>= 2400×1350`). Pokud AWT už škáluje (`awtScale > 1.05f`), nikdy se faktor nesčítá podruhé!
- **`KelpTvRootApp.kt`:** Měří viewport ve vnějším `BoxWithConstraints` před přepsáním `LocalDensity` přes `UiScaleCalculator.computeDesktopScale(...)`.
- **Globální zkratky:**
  - `F11` (v `main.kt`): přepnutí Fullscreen / Floating okna.
  - `Ctrl +` / `Ctrl -` / `Ctrl 0` (případně `Meta`): krokování měřítka UI po `10 %` (`75–250 %`) / reset na Auto s pravým horním toastem (`1800 ms`).
  - `F3`: Hledání, `F4`: Živá TV, `Esc`: Zpět.

---

## 4. Balení a ověření

- `desktopApp/build.gradle.kts` definuje `packageName = "KELP"` (pro Linux `.deb`/`.rpm` balík `linux.packageName = "kelp"`), `packageVersion` z `gradle.properties` (`7.0.0`, pro `jpackage` musí být čistě číselné `X.Y.Z`) a `mainClass = "page.kelp.MainKt"`. Výstupem `:desktopApp:createDistributable` je adresář `desktopApp/build/compose/binaries/main/app/KELP/`.
- Po úpravách ověř:
```bash
./gradlew :shared:jvmTest :desktopApp:createDistributable
```
