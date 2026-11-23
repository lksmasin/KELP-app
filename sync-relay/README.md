# KELP Zero-Knowledge Sync Relay

Ultralehký (~170 řádků) open-source Cloudflare Worker, který slouží jako **slepá šifrovaná schránka (Zero-Knowledge Vault)** pro vzdálenou synchronizaci mezi **KELP Android Mobile**, **Android TV** a **Desktopem**.

## Princip soukromí

- **Žádné účty, žádné e-maily, žádná hesla, žádná databáze uživatelů.**
- Veškerá data (rozkoukáno, kolekce, profily, doplňky, zdroje Živé TV, sdílená nastavení) se komprimují (GZIP) a šifrují lokálně na zařízení pomocí **AES-256-GCM** dříve, než opustí zařízení.
- Relay server vidí výhradně anonymní `vaultId` a neprůhledné šifrované bloky (`max 512 KiB / zařízení`, automatická expirace po 180 dnech neaktivity) a 5minutové jednorázové párovací schránky pro 6znakové kódy.
- Na Cloudflare Free Tier (100 000 požadavků / den zdarma) je provoz zcela bezplatný a bezúdržbový.

## Rychlé nasazení (vlastní nebo produkční instance)

```bash
cd sync-relay
npm install
npx wrangler login
npx wrangler kv namespace create KELP_SYNC_KV
# Zkopíruj vygenerované ID do wrangler.toml -> kv_namespaces[0].id
npx wrangler deploy
```

Po nasazení namapuj vlastní doménu (např. `relay.kelp.page`) v Cloudflare Dashboardu (*Workers & Pages → Settings → Domains & Routes*), případně zadej URL své instance v aplikaci KELP v *Nastavení → Synchronizace → Adresa sync serveru*.

## Lokální test bez nasazení

```bash
node test/relay.test.mjs
```
