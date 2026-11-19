# Přispívání do projektu KELP

Děkujeme za zájem o vývoj KELP.

## Vývojové prostředí

- **JDK 21+**
- **Android SDK** (`compileSdk 37`, `minSdk 29`)
- **Linux:** `libmpv` (`mpv-libs` / `libmpv2`) pro lokální testování přehrávače

## Zásady pro úpravy

1. **Neutrální open-source architektura:** V repozitáři nesmí být natvrdo napojené žádné konkrétní hostingové ani třetistranné obsahové služby. Veškeré zdroje fungují výhradně přes obecné protokoly (Stremio v3, deklarativní JSON doplňky, WebDAV, M3U/Xtream, lokální úložiště).
2. **Čistý monochromatický design & vektorové ikony:** V UI nepoužívejte textové emoji — používejte vektorové ikony z `KelpIcon`.
3. **10-foot Android TV ergonomie:** Každá obrazovka a dialog v `androidApp` musí mít přísně uzavřenou D-pad navigaci bez úniku focusu a bez přehlcených tlačítek.
4. **Bezpečnost tajných klíčů:** Nikdy necommitujte `.keystore`, `.jks`, `key.properties` ani přístupové tokeny.

## Ověření před commitem

```bash
./gradlew :shared:jvmTest :desktopApp:createDistributable :androidApp:assembleDebug
```
