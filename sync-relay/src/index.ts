/**
 * KELP Zero-Knowledge Sync Relay (Cloudflare Worker + KV, v3 Quota-Optimized).
 *
 * Strictly zero-knowledge: stores ONLY client-encrypted AES-256-GCM blobs per device and
 * 5-minute ephemeral pairing drops. No accounts, no emails, no passwords, no plaintext user data.
 *
 * KV Quota Optimization (v3):
 * - Single-key vault index (`vault_idx:<vaultId>`) holds `authHash`, `indexEtag`, and all device
 *   summaries -> `GET /devices` takes 1 KV read and 0 `KV.list()` calls (saving Cloudflare Free
 *   tier's strict 1,000 list/day and 1,000 put/day caps).
 * - `GET /devices` supports `If-None-Match` against `indexEtag` -> returns 304 Not Modified.
 * - `PUT /devices/:deviceId` skips all KV writes if the encrypted blob ETag matches the stored
 *   entry; otherwise writes only `blobKey` + `indexKey` (2 writes instead of 3).
 * - Transparently migrates legacy v2 (`vault_auth:*` + `vault_meta:*`) vaults on first access.
 */

export interface Env {
  KELP_SYNC_KV: KVNamespace;
}

const VAULT_TTL_SECONDS = 180 * 24 * 60 * 60; // 180 days inactivity expiry
const PAIR_TTL_SECONDS = 5 * 60; // 5 minutes ephemeral pairing window
const MAX_BLOB_BYTES = 512 * 1024; // 512 KiB per encrypted device snapshot
const SAFE_ID_REGEX = /^[A-Za-z0-9_-]{4,80}$/;
const SAFE_AUTH_REGEX = /^[a-fA-F0-9]{32,128}$/;

const PAIR_RATE_WINDOW_MS = 60_000;
const PAIR_RATE_LIMIT = 30;
const pairIpBuckets = new Map<string, { windowStart: number; count: number }>();

// Per-isolate serialization queue per vaultId so concurrent PUT/DELETE requests in the same
// Worker isolate never lose updates on `vault_idx:<vaultId>`.
const vaultLocks = new Map<string, Promise<unknown>>();

function withVaultLock<T>(vaultId: string, fn: () => Promise<T>): Promise<T> {
  const prev = vaultLocks.get(vaultId) ?? Promise.resolve();
  const next = prev.then(fn, fn);
  const cleanup = next.then(
    () => {
      if (vaultLocks.get(vaultId) === cleanup) vaultLocks.delete(vaultId);
    },
    () => {
      if (vaultLocks.get(vaultId) === cleanup) vaultLocks.delete(vaultId);
    }
  );
  vaultLocks.set(vaultId, cleanup);
  return next;
}

interface VaultIndexEntry {
  deviceId: string;
  etag: string;
  updatedAtEpochMs: number;
}

interface VaultIndexV3 {
  v?: number;
  authHash: string;
  indexEtag?: string;
  devices: Record<string, VaultIndexEntry>;
}

const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, PUT, POST, DELETE, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, X-Kelp-Auth, If-None-Match",
  "Access-Control-Expose-Headers": "ETag",
};

function jsonResponse(body: unknown, status = 200, extraHeaders: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...CORS_HEADERS,
      ...extraHeaders,
    },
  });
}

async function sha256Hex(input: string): Promise<string> {
  const bytes = new TextEncoder().encode(input);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

async function computeIndexEtag(devices: Record<string, VaultIndexEntry>): Promise<string> {
  const canonical = Object.keys(devices)
    .sort()
    .map((id) => `${id}:${devices[id].etag}:${devices[id].updatedAtEpochMs}`)
    .join("|");
  return (await sha256Hex(`idx:${canonical}`)).slice(0, 24);
}

async function readLimitedJsonText(request: Request, maxBytes: number): Promise<string | null> {
  const buf = await request.arrayBuffer();
  if (buf.byteLength === 0 || buf.byteLength > maxBytes) return null;
  const text = new TextDecoder().decode(buf);
  try {
    const parsed = JSON.parse(text);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return null;
  } catch {
    return null;
  }
  return text;
}

function checkPairRateLimit(request: Request): boolean {
  const ip =
    request.headers.get("CF-Connecting-IP") ??
    request.headers.get("X-Forwarded-For")?.split(",")[0]?.trim() ??
    "local";
  const now = Date.now();
  const bucket = pairIpBuckets.get(ip);
  if (!bucket || now - bucket.windowStart >= PAIR_RATE_WINDOW_MS) {
    if (pairIpBuckets.size > 4096) pairIpBuckets.clear();
    pairIpBuckets.set(ip, { windowStart: now, count: 1 });
    return true;
  }
  if (bucket.count >= PAIR_RATE_LIMIT) {
    return false;
  }
  bucket.count++;
  return true;
}

/**
 * Loads `vault_idx:<vaultId>` in 1 single KV read (0 `KV.list()` calls).
 * Only falls back to legacy v2 (`vault_auth:*` + `vault_meta:*`) if `vault_idx` doesn't exist yet,
 * and migrates it immediately into `vault_idx` so future requests never call `KV.list()`.
 */
async function loadOrMigrateVaultIndex(
  env: Env,
  vaultId: string
): Promise<{ index: VaultIndexV3 | null; migrated: boolean }> {
  const indexKey = `vault_idx:${vaultId}`;
  const rawIdx = await env.KELP_SYNC_KV.get(indexKey);
  if (rawIdx) {
    const parsed = JSON.parse(rawIdx) as VaultIndexV3;
    if (!parsed.devices || typeof parsed.devices !== "object") {
      parsed.devices = {};
    }
    if (!parsed.indexEtag) {
      parsed.indexEtag = await computeIndexEtag(parsed.devices);
    }
    return { index: parsed, migrated: false };
  }

  // Legacy v2 fallback (only runs once per unmigrated vault)
  const authKey = `vault_auth:${vaultId}`;
  const legacyAuthHash = await env.KELP_SYNC_KV.get(authKey);
  if (!legacyAuthHash) {
    return { index: null, migrated: false };
  }

  const devices: Record<string, VaultIndexEntry> = {};
  const metaPrefix = `vault_meta:${vaultId}:`;
  if (typeof env.KELP_SYNC_KV.list === "function") {
    const listed = await env.KELP_SYNC_KV.list({ prefix: metaPrefix });
    const metas = await Promise.all(
      listed.keys.map(async (k) => {
        const raw = await env.KELP_SYNC_KV.get(k.name);
        return raw ? (JSON.parse(raw) as VaultIndexEntry) : null;
      })
    );
    for (const entry of metas) {
      if (entry?.deviceId) {
        devices[entry.deviceId] = entry;
      }
    }
  }
  const indexEtag = await computeIndexEtag(devices);
  const migratedIndex: VaultIndexV3 = {
    v: 3,
    authHash: legacyAuthHash,
    indexEtag,
    devices,
  };
  await env.KELP_SYNC_KV.put(indexKey, JSON.stringify(migratedIndex), {
    expirationTtl: VAULT_TTL_SECONDS,
  });
  return { index: migratedIndex, migrated: true };
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    const url = new URL(request.url);
    const parts = url.pathname.split("/").filter(Boolean);

    // GET /v1/health
    if (parts.length === 2 && parts[0] === "v1" && parts[1] === "health") {
      return jsonResponse({ ok: true, service: "kelp-zero-knowledge-sync-relay", version: 3 });
    }

    // Ephemeral one-time drops: /v1/pair/:slotId and /v1/relay/:sessionId
    if (parts.length === 3 && parts[0] === "v1" && (parts[1] === "pair" || parts[1] === "relay")) {
      if (!checkPairRateLimit(request)) {
        return jsonResponse({ error: "rate_limited" }, 429, { "Retry-After": "60" });
      }
      const namespace = parts[1];
      const slotId = parts[2];
      if (!SAFE_ID_REGEX.test(slotId)) {
        return jsonResponse({ error: "invalid_slot_id" }, 400);
      }
      const kvKey = `${namespace}:${slotId}`;

      if (request.method === "POST") {
        const body = await readLimitedJsonText(request, 64 * 1024);
        if (!body) return jsonResponse({ error: "invalid_body" }, 400);
        await env.KELP_SYNC_KV.put(kvKey, body, { expirationTtl: PAIR_TTL_SECONDS });
        return jsonResponse({ ok: true, ttlSeconds: PAIR_TTL_SECONDS }, 200);
      }

      if (request.method === "GET") {
        const stored = await env.KELP_SYNC_KV.get(kvKey);
        if (!stored) return jsonResponse({ error: "not_found" }, 404);
        await env.KELP_SYNC_KV.delete(kvKey); // One-time destructive retrieval
        return new Response(stored, {
          status: 200,
          headers: {
            "Content-Type": "application/json; charset=utf-8",
            "Cache-Control": "no-store",
            ...CORS_HEADERS,
          },
        });
      }

      return jsonResponse({ error: "method_not_allowed" }, 405);
    }

    // Zero-Knowledge Vault: /v1/vault/:vaultId/devices[/:deviceId]
    if (parts.length >= 4 && parts[0] === "v1" && parts[1] === "vault" && parts[3] === "devices") {
      const vaultId = parts[2];
      if (!SAFE_ID_REGEX.test(vaultId)) {
        return jsonResponse({ error: "invalid_vault_id" }, 400);
      }
      const authToken = request.headers.get("X-Kelp-Auth")?.trim() ?? "";
      if (!SAFE_AUTH_REGEX.test(authToken)) {
        return jsonResponse({ error: "missing_or_invalid_auth" }, 401);
      }
      const authHash = await sha256Hex(`vault-auth:${vaultId}:${authToken}`);
      const indexKey = `vault_idx:${vaultId}`;

      // GET /v1/vault/:vaultId/devices (1 KV read, 0 KV.list, supports If-None-Match 304)
      if (parts.length === 4 && request.method === "GET") {
        const { index } = await loadOrMigrateVaultIndex(env, vaultId);
        if (index && index.authHash !== authHash) {
          return jsonResponse({ error: "unauthorized" }, 403);
        }
        const devices = index ? Object.values(index.devices) : [];
        const indexEtag = index?.indexEtag ?? (await computeIndexEtag({}));
        const ifNoneMatch = request.headers.get("If-None-Match")?.trim().replace(/^"|"$/g, "");
        if (ifNoneMatch && ifNoneMatch === indexEtag) {
          return new Response(null, {
            status: 304,
            headers: {
              ETag: indexEtag,
              "Cache-Control": "no-store",
              ...CORS_HEADERS,
            },
          });
        }
        return jsonResponse({ devices }, 200, { ETag: indexEtag });
      }

      // /v1/vault/:vaultId/devices/:deviceId
      if (parts.length === 5) {
        const deviceId = parts[4];
        if (!SAFE_ID_REGEX.test(deviceId)) {
          return jsonResponse({ error: "invalid_device_id" }, 400);
        }
        const blobKey = `vault_blob:${vaultId}:${deviceId}`;

        if (request.method === "GET") {
          const { index } = await loadOrMigrateVaultIndex(env, vaultId);
          if (index && index.authHash !== authHash) {
            return jsonResponse({ error: "unauthorized" }, 403);
          }
          const entry = index?.devices[deviceId] ?? null;
          const ifNoneMatch = request.headers.get("If-None-Match")?.trim().replace(/^"|"$/g, "");
          if (entry?.etag && ifNoneMatch && ifNoneMatch === entry.etag) {
            return new Response(null, {
              status: 304,
              headers: {
                ETag: entry.etag,
                "Cache-Control": "no-store",
                ...CORS_HEADERS,
              },
            });
          }
          const stored = await env.KELP_SYNC_KV.get(blobKey);
          if (!stored) return jsonResponse({ error: "not_found" }, 404);
          return new Response(stored, {
            status: 200,
            headers: {
              "Content-Type": "application/json; charset=utf-8",
              "Cache-Control": "no-store",
              ...(entry?.etag ? { ETag: entry.etag } : {}),
              ...CORS_HEADERS,
            },
          });
        }

        if (request.method === "PUT") {
          const body = await readLimitedJsonText(request, MAX_BLOB_BYTES);
          if (!body) return jsonResponse({ error: "payload_too_large_or_invalid" }, 413);
          const etag = (await sha256Hex(body)).slice(0, 24);

          return withVaultLock(vaultId, async () => {
            const { index: existing } = await loadOrMigrateVaultIndex(env, vaultId);
            if (existing && existing.authHash !== authHash) {
              return jsonResponse({ error: "unauthorized" }, 403);
            }
            const currentEntry = existing?.devices[deviceId];
            if (currentEntry && currentEntry.etag === etag) {
              // Identical payload already stored — zero KV writes!
              return jsonResponse(
                { ok: true, etag, updatedAtEpochMs: currentEntry.updatedAtEpochMs, unchanged: true },
                200,
                { ETag: etag }
              );
            }

            const now = Date.now();
            const nextDevices: Record<string, VaultIndexEntry> = {
              ...(existing?.devices ?? {}),
              [deviceId]: { deviceId, etag, updatedAtEpochMs: now },
            };
            const nextIndex: VaultIndexV3 = {
              v: 3,
              authHash: existing?.authHash ?? authHash,
              indexEtag: await computeIndexEtag(nextDevices),
              devices: nextDevices,
            };

            await Promise.all([
              env.KELP_SYNC_KV.put(blobKey, body, { expirationTtl: VAULT_TTL_SECONDS }),
              env.KELP_SYNC_KV.put(indexKey, JSON.stringify(nextIndex), { expirationTtl: VAULT_TTL_SECONDS }),
            ]);

            return jsonResponse({ ok: true, etag, updatedAtEpochMs: now }, 200, { ETag: etag });
          });
        }

        if (request.method === "DELETE") {
          return withVaultLock(vaultId, async () => {
            const { index: existing } = await loadOrMigrateVaultIndex(env, vaultId);
            if (existing && existing.authHash !== authHash) {
              return jsonResponse({ error: "unauthorized" }, 403);
            }
            const ops: Promise<unknown>[] = [
              env.KELP_SYNC_KV.delete(blobKey),
              env.KELP_SYNC_KV.delete(`vault_meta:${vaultId}:${deviceId}`),
            ];
            if (existing && existing.devices[deviceId]) {
              const nextDevices = { ...existing.devices };
              delete nextDevices[deviceId];
              const nextIndex: VaultIndexV3 = {
                v: 3,
                authHash: existing.authHash,
                indexEtag: await computeIndexEtag(nextDevices),
                devices: nextDevices,
              };
              ops.push(
                env.KELP_SYNC_KV.put(indexKey, JSON.stringify(nextIndex), {
                  expirationTtl: VAULT_TTL_SECONDS,
                })
              );
            }
            await Promise.all(ops);
            return jsonResponse({ ok: true }, 200);
          });
        }
      }

      return jsonResponse({ error: "method_not_allowed" }, 405);
    }

    return jsonResponse({ error: "not_found" }, 404);
  },
};
