/**
 * KELP Zero-Knowledge Sync Relay (Cloudflare Worker + KV).
 *
 * Strictly zero-knowledge: stores ONLY client-encrypted AES-256-GCM blobs per device and
 * 5-minute ephemeral pairing drops. No accounts, no emails, no passwords, no plaintext user data.
 *
 * Endpoints:
 *   GET    /v1/health
 *   GET    /v1/vault/:vaultId/devices             (Header: X-Kelp-Auth)
 *   GET    /v1/vault/:vaultId/devices/:deviceId   (Header: X-Kelp-Auth)
 *   PUT    /v1/vault/:vaultId/devices/:deviceId   (Header: X-Kelp-Auth)
 *   DELETE /v1/vault/:vaultId/devices/:deviceId   (Header: X-Kelp-Auth)
 *   POST   /v1/pair/:slotId                       (5-min TTL encrypted short pairing drop)
 *   GET    /v1/pair/:slotId                       (one-time destructive read)
 *   POST   /v1/relay/:sessionId                   (compat with QrBlindRelaySync, 5-min TTL)
 *   GET    /v1/relay/:sessionId                   (one-time destructive read)
 */

export interface Env {
  KELP_SYNC_KV: KVNamespace;
}

const VAULT_TTL_SECONDS = 180 * 24 * 60 * 60; // 180 days inactivity expiry
const PAIR_TTL_SECONDS = 5 * 60; // 5 minutes ephemeral pairing window
const MAX_BLOB_BYTES = 512 * 1024; // 512 KiB per encrypted device snapshot
const SAFE_ID_REGEX = /^[A-Za-z0-9_-]{4,80}$/;
const SAFE_AUTH_REGEX = /^[a-fA-F0-9]{32,128}$/;

interface VaultIndexEntry {
  deviceId: string;
  etag: string;
  updatedAtEpochMs: number;
}

interface VaultIndex {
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

async function readLimitedText(request: Request, maxBytes: number): Promise<string | null> {
  const buf = await request.arrayBuffer();
  if (buf.byteLength === 0 || buf.byteLength > maxBytes) return null;
  return new TextDecoder().decode(buf);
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
      return jsonResponse({ ok: true, service: "kelp-zero-knowledge-sync-relay", version: 1 });
    }

    // Ephemeral one-time drops: /v1/pair/:slotId and /v1/relay/:sessionId
    if (parts.length === 3 && parts[0] === "v1" && (parts[1] === "pair" || parts[1] === "relay")) {
      const namespace = parts[1];
      const slotId = parts[2];
      if (!SAFE_ID_REGEX.test(slotId)) {
        return jsonResponse({ error: "invalid_slot_id" }, 400);
      }
      const kvKey = `${namespace}:${slotId}`;

      if (request.method === "POST") {
        const body = await readLimitedText(request, 64 * 1024);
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
      const rawIndex = await env.KELP_SYNC_KV.get(indexKey);
      const index: VaultIndex | null = rawIndex ? (JSON.parse(rawIndex) as VaultIndex) : null;

      if (index && index.authHash !== authHash) {
        return jsonResponse({ error: "unauthorized" }, 403);
      }

      // GET /v1/vault/:vaultId/devices
      if (parts.length === 4 && request.method === "GET") {
        const devices = index ? Object.values(index.devices) : [];
        return jsonResponse({ devices }, 200);
      }

      // /v1/vault/:vaultId/devices/:deviceId
      if (parts.length === 5) {
        const deviceId = parts[4];
        if (!SAFE_ID_REGEX.test(deviceId)) {
          return jsonResponse({ error: "invalid_device_id" }, 400);
        }
        const blobKey = `vault_blob:${vaultId}:${deviceId}`;

        if (request.method === "GET") {
          const entry = index?.devices[deviceId];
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
          const body = await readLimitedText(request, MAX_BLOB_BYTES);
          if (!body) return jsonResponse({ error: "payload_too_large_or_empty" }, 413);
          const etag = (await sha256Hex(body)).slice(0, 24);
          const now = Date.now();
          const nextIndex: VaultIndex = index ?? { authHash, devices: {} };
          nextIndex.devices[deviceId] = { deviceId, etag, updatedAtEpochMs: now };

          await Promise.all([
            env.KELP_SYNC_KV.put(blobKey, body, { expirationTtl: VAULT_TTL_SECONDS }),
            env.KELP_SYNC_KV.put(indexKey, JSON.stringify(nextIndex), { expirationTtl: VAULT_TTL_SECONDS }),
          ]);

          return jsonResponse({ ok: true, etag, updatedAtEpochMs: now }, 200, { ETag: etag });
        }

        if (request.method === "DELETE") {
          await env.KELP_SYNC_KV.delete(blobKey);
          if (index && index.devices[deviceId]) {
            delete index.devices[deviceId];
            await env.KELP_SYNC_KV.put(indexKey, JSON.stringify(index), { expirationTtl: VAULT_TTL_SECONDS });
          }
          return jsonResponse({ ok: true }, 200);
        }
      }

      return jsonResponse({ error: "method_not_allowed" }, 405);
    }

    return jsonResponse({ error: "not_found" }, 404);
  },
};
