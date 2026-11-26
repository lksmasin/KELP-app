/**
 * KELP Zero-Knowledge Sync Relay (Cloudflare Worker + KV).
 *
 * Strictly zero-knowledge: stores ONLY client-encrypted AES-256-GCM blobs per device and
 * 5-minute ephemeral pairing drops. No accounts, no emails, no passwords, no plaintext user data.
 *
 * Concurrency & hardening:
 * - Auth hash is stored separately (`vault_auth:<vaultId>`) and each device's metadata lives in its
 *   own KV key (`vault_meta:<vaultId>:<deviceId>`) enumerated via `KV.list({ prefix })`, eliminating
 *   read-modify-write races when multiple devices sync concurrently.
 * - Supports `If-None-Match` (304 Not Modified) on device blob fetches.
 * - Rate-limits ephemeral pairing endpoints per client IP and validates JSON payloads.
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

interface VaultIndexEntry {
  deviceId: string;
  etag: string;
  updatedAtEpochMs: number;
}

interface LegacyVaultIndex {
  authHash: string;
  devices: Record<string, VaultIndexEntry>;
}

const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, PUT, POST, DELETE, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, X-Kelp-Auth, If-None-Match",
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

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    const url = new URL(request.url);
    const parts = url.pathname.split("/").filter(Boolean);

    // GET /v1/health
    if (parts.length === 2 && parts[0] === "v1" && parts[1] === "health") {
      return jsonResponse({ ok: true, service: "kelp-zero-knowledge-sync-relay", version: 2 });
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
      const authKey = `vault_auth:${vaultId}`;
      const legacyIndexKey = `vault_idx:${vaultId}`;

      let storedAuthHash = await env.KELP_SYNC_KV.get(authKey);
      let legacyIndex: LegacyVaultIndex | null = null;
      if (!storedAuthHash) {
        const rawLegacy = await env.KELP_SYNC_KV.get(legacyIndexKey);
        if (rawLegacy) {
          legacyIndex = JSON.parse(rawLegacy) as LegacyVaultIndex;
          storedAuthHash = legacyIndex.authHash;
        }
      }

      if (storedAuthHash && storedAuthHash !== authHash) {
        return jsonResponse({ error: "unauthorized" }, 403);
      }

      const metaPrefix = `vault_meta:${vaultId}:`;

      // GET /v1/vault/:vaultId/devices
      if (parts.length === 4 && request.method === "GET") {
        const deviceMap = new Map<string, VaultIndexEntry>();
        if (legacyIndex) {
          for (const entry of Object.values(legacyIndex.devices)) {
            deviceMap.set(entry.deviceId, entry);
          }
        }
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
              deviceMap.set(entry.deviceId, entry);
            }
          }
        }
        return jsonResponse({ devices: Array.from(deviceMap.values()) }, 200);
      }

      // /v1/vault/:vaultId/devices/:deviceId
      if (parts.length === 5) {
        const deviceId = parts[4];
        if (!SAFE_ID_REGEX.test(deviceId)) {
          return jsonResponse({ error: "invalid_device_id" }, 400);
        }
        const blobKey = `vault_blob:${vaultId}:${deviceId}`;
        const metaKey = `${metaPrefix}${deviceId}`;

        if (request.method === "GET") {
          const rawMeta = await env.KELP_SYNC_KV.get(metaKey);
          const entry: VaultIndexEntry | null = rawMeta
            ? (JSON.parse(rawMeta) as VaultIndexEntry)
            : legacyIndex?.devices[deviceId] ?? null;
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
          const now = Date.now();
          const entry: VaultIndexEntry = { deviceId, etag, updatedAtEpochMs: now };

          await Promise.all([
            env.KELP_SYNC_KV.put(authKey, authHash, { expirationTtl: VAULT_TTL_SECONDS }),
            env.KELP_SYNC_KV.put(blobKey, body, { expirationTtl: VAULT_TTL_SECONDS }),
            env.KELP_SYNC_KV.put(metaKey, JSON.stringify(entry), { expirationTtl: VAULT_TTL_SECONDS }),
          ]);

          return jsonResponse({ ok: true, etag, updatedAtEpochMs: now }, 200, { ETag: etag });
        }

        if (request.method === "DELETE") {
          await Promise.all([
            env.KELP_SYNC_KV.delete(blobKey),
            env.KELP_SYNC_KV.delete(metaKey),
          ]);
          if (legacyIndex && legacyIndex.devices[deviceId]) {
            delete legacyIndex.devices[deviceId];
            await env.KELP_SYNC_KV.put(legacyIndexKey, JSON.stringify(legacyIndex), {
              expirationTtl: VAULT_TTL_SECONDS,
            });
          }
          return jsonResponse({ ok: true }, 200);
        }
      }

      return jsonResponse({ error: "method_not_allowed" }, 405);
    }

    return jsonResponse({ error: "not_found" }, 404);
  },
};
