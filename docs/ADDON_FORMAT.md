# KELP Declarative JSON Addon Specification (v2)

KELP podporuje plně neutrální deklarativní JSON doplňky (`AddonProtocolType.DECLARATIVE_JSON`), které uživatelé mohou instalovat z URL, lokálního `.json` souboru nebo vloženého JSONu bez zásahu do binárky aplikace. Specifikace v2 je 100 % zpětně kompatibilní s původními v1 manifesty.

---

## 1. Základní struktura manifestu

```json
{
  "manifest": {
    "id": "org.example.media-api",
    "name": "Example Media Index",
    "version": "2.0.0",
    "schemaVersion": 2,
    "description": "Provider-neutral declarative JSON addon",
    "author": "Community",
    "type": "api",
    "capabilities": ["search"]
  },
  "auth": {
    "type": "credentials",
    "tokenVariable": "token",
    "expiredHttpStatuses": [401, 403],
    "expiredPattern": "<status>FATAL</status>",
    "fields": [
      { "key": "username", "label": "Uživatelské jméno", "required": true },
      { "key": "password", "label": "Heslo", "isSecret": true, "required": true }
    ],
    "login": [
      {
        "action": "http",
        "method": "POST",
        "url": "https://api.example.org/salt",
        "contentType": "application/x-www-form-urlencoded",
        "body": "username_or_email={{username}}",
        "responseType": "xml",
        "outputs": { "salt": "salt" }
      },
      { "action": "md5crypt", "input": "{{password}}", "salt": "{{salt}}", "output": "crypt_pw" },
      { "action": "sha1", "input": "{{crypt_pw}}", "output": "digest" },
      {
        "action": "http",
        "method": "POST",
        "url": "https://api.example.org/login",
        "contentType": "application/x-www-form-urlencoded",
        "body": "username_or_email={{username}}&password={{digest}}",
        "responseType": "xml",
        "outputs": { "status": "status", "token": "token" }
      },
      { "action": "assert", "variable": "status", "equals": "OK" }
    ],
    "logout": [
      { "action": "clear", "variables": ["token", "digest", "crypt_pw"] }
    ]
  },
  "search": {
    "queryMode": "text",
    "maxQueries": 8,
    "maxConcurrency": 4,
    "maxPages": 2,
    "pageSize": 25,
    "preferAscii": false,
    "steps": [
      {
        "action": "http",
        "method": "POST",
        "url": "https://api.example.org/search",
        "contentType": "application/x-www-form-urlencoded",
        "body": "what={{query}}&category=video&offset={{offset}}&limit={{limit}}&wst={{token}}",
        "responseType": "xml",
        "listElement": "file",
        "itemMapping": {
          "link": "ident",
          "title": "name",
          "size": "size",
          "password": "password",
          "positiveVotes": "positive_votes",
          "negativeVotes": "negative_votes"
        },
        "excludeWhen": {
          "password": "1"
        }
      }
    ]
  },
  "streamUrl": {
    "steps": [
      {
        "action": "http",
        "method": "POST",
        "url": "https://api.example.org/file_link",
        "contentType": "application/x-www-form-urlencoded",
        "body": "ident={{identifier}}&wst={{token}}",
        "responseType": "xml",
        "outputs": { "stream_url": "link" }
      }
    ],
    "result": "{{stream_url}}",
    "headers": {}
  }
}
```

---

## 2. Dostupná nastavení vyhledávání (`search`)

| Pole | Výchozí | Popis |
| --- | --- | --- |
| `queryMode` | `"text"` | `"text"` (normalizované textové dotazy), `"id"` (jeden dotaz podle `imdbId`/`tmdbId`; bez ID vrátí prázdný seznam a vynechá textové vyhledávání), `"hybrid"` (nejprve ID dotaz s důvěryhodným přiřazením, při prázdném výsledku fallback na textové dotazy). |
| `maxQueries` | `8` | Maximální počet textových dotazů na jednu fázi (`1..20`). |
| `maxConcurrency` | `4` | Počet paralelních dotazů v jedné dávce (`1..6`). |
| `maxPages` | `1` | Maximální počet stránek pro jeden dotaz (`1..5`); stránkování se ukončí dříve, pokud stránka vrátí méně než `pageSize` položek. |
| `pageSize` | `25` | Velikost stránky pro výpočet `{{offset}}` (`(page - 1) * pageSize`) a `{{limit}}`. |
| `preferAscii` | `false` | Pokud `true`, odstraňuje diakritiku ze všech dotazů ještě před odesláním na server. |
| `steps` | `[]` | Výchozí kroky vyhledávání. |
| `movieSteps` | `[]` | Volitelné kroky použité jen pro filmy (pokud prázdné, použijí se `steps`). |
| `seriesSteps` | `[]` | Volitelné kroky použité jen pro seriály (pokud prázdné, použijí se `steps`). |

### Kontextové proměnné během `search`
- `{{query}}`, `{{query_ascii}}`, `{{page}}`, `{{offset}}`, `{{limit}}`
- `{{mediaType}}` (`"movie"` / `"series"`), `{{isSeries}}` (`"true"` / `"false"`)
- `{{title}}`, `{{title_ascii}}`, `{{originalTitle}}`, `{{year}}`
- `{{imdbId}}`, `{{tmdbId}}`
- `{{season}}`, `{{seasonPadded}}`, `{{episode}}`, `{{episodePadded}}`, `{{episodeTag}}` (`S01E05`), `{{episodeTitle}}`

---

## 3. Podporované akce pipeline kroků

- `http`: odešle HTTP požadavek (`GET`/`POST`/…); akceptuje `2xx` (nebo `expectedStatus`), ukládá `_response`, `_http_status`, `_location`, `_cookies`, `extractHeaders`, a extrahuje `outputs` (XML/JSON) nebo seznam kandidátů (`listElement` / `listPattern`).
- `parallel`: spustí vnořené `steps` paralelně nad izolovanými kopiemi proměnných a bezpečně sloučí výsledky.
- `if` / `when`: podmíněné spuštění vnořených `steps` (`variable`, `equals`, `notEquals`, `contains`, `notEmpty`).
- `set`, `clear`, `assert`
- `sha1`, `sha256`, `md5`, `md5crypt`
- `base64_encode`, `base64_decode`, `url_encode`, `url_decode`
- `regex` (extrakce regex skupinou `group`; výchozí `dotAll: false` pro zachování v1 chování, volitelně `dotAll: true`), `replace` (regex/textová náhrada `pattern` -> `replacement`)
- Neznámé akce budoucích verzí schématu jsou ignorovány jako no-op (zpětná i dopředná kompatibilita).

---

## 4. Šablonové filtry (`{{promenna|filtr1|filtr2}}`)

Filtry lze řetězit zleva doprava (např. `{{query|trim|ascii|urlencode}}`):
- `urlencode`, `urldecode`, `raw`, `regexescape`
- `base64`, `base64decode`
- `lowercase`, `uppercase`, `trim`, `ascii`, `normalize`, `slug`
- `digits`, `pad2`, `htmldecode`, `jsonescape`, `length`, `reverse`
- `timestamp`, `timestamp_ms`

---

## 5. Extrakce položek (`listElement`, `listPattern`, `itemMapping`, `itemFilter`, `excludeWhen`)

- **XML:** `listElement` podporuje jednoduchý tag (`"file"`) i vnořenou cestu (`"response/files/file"`). Bezpečně zpracovává prázdné samo-uzavírací tagy (`<password/>`), CDATA a číselné HTML/XML entity.
- **JSON:** `listElement` podporuje `"$"` / `"."` pro kořenové pole, tečkové cesty, indexy `[0]` a filtry `[?(@.type=='video')]` / `[?(@.locked!='true')]`.
- **HTML / Regex:** `listPattern` aplikuje regulární výraz na tělo odpovědi s příznaky `IGNORE_CASE` a `DOT_MATCHES_ALL` (víceřádkové HTML bloky; naproti tomu pipeline akce `regex` má výchozí `dotAll: false` pro zpětnou kompatibilitu s v1 a podporuje volitelné `"dotAll": true`); `itemMapping` odkazuje na zachycené skupiny (`"1"`, `"$2"` nebo `"{{1}}"`).
- **Fallback cesty a šablony v `itemMapping`:** lze použít `"filename||name||title"` nebo šablony `"https://cdn.example.org/dl/{{id}}"`.
- **Standardní klíče v `itemMapping`:** `title`/`name`, `link`/`url`/`ident`/`id`, `size` (bajty nebo `"4.2 GB"` / `"1450 MB"`), `extra`/`metadata`/`quality`/`resolution`/`codec`/`language`/`description`, `password`/`protected`, `deleted`/`blocked`, `positiveVotes`/`positive_votes`, `negativeVotes`/`negative_votes`, `bingeGroup`, `referer`, `userAgent`.
- **Filtrování položek (`itemFilter` / `excludeWhen`):** podporuje rovnost (`"video"`), negaci (`"!1"`), číselná porovnání (`">0"`, `">=100"`, `"<5"`), a regulární výrazy (`"~mkv|mp4"`, `"!~sample"`).
- **Přímé URL bez `streamUrl.steps`:** pokud `streamUrl.steps` není definováno, engine automaticky vyřeší relativní i absolutní HTTP(S) odkazy (včetně volitelné šablony v `streamUrl.result`).
