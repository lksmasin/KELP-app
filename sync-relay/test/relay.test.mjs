import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import vm from "node:vm";

// Strip simple TypeScript type annotations so Node can execute src/index.ts directly without npm install
const srcPath = path.resolve(import.meta.dirname, "../src/index.ts");
const tsSource = fs.readFileSync(srcPath, "utf8");

// Minimal in-memory KV mock matching Cloudflare KVNamespace
function createMemoryKv() {
  const store = new Map();
  return {
    async get(key) {
      return store.has(key) ? store.get(key) : null;
    },
    async put(key, value) {
      store.set(key, value);
    },
    async delete(key) {
      store.delete(key);
    },
  };
}

// Verify TypeScript source parses cleanly using Node's native strip-types if available,
// or import directly under Node 22.6+ / 24 experimental/native TS support.
const workerModule = await import(srcPath);
const worker = workerModule.default;
const env = { KELP_SYNC_KV: createMemoryKv() };

// 1. Health check
{
  const res = await worker.fetch(new Request("https://relay.kelp.page/v1/health"), env);
  assert.equal(res.status, 200);
  const data = await res.json();
  assert.equal(data.ok, true);
}

// 2. Short pairing code one-time destructive drop
{
  const payload = JSON.stringify({ ivBase64Url: "abc", ciphertextBase64Url: "xyz", createdAtEpochMs: 123 });
  const postRes = await worker.fetch(
    new Request("https://relay.kelp.page/v1/pair/slot_12345678", { method: "POST", body: payload }),
    env
  );
  assert.equal(postRes.status, 200);

  const get1 = await worker.fetch(new Request("https://relay.kelp.page/v1/pair/slot_12345678"), env);
  assert.equal(get1.status, 200);
  assert.equal(await get1.text(), payload);

  // Second read must return 404 (one-time destructive read)
  const get2 = await worker.fetch(new Request("https://relay.kelp.page/v1/pair/slot_12345678"), env);
  assert.equal(get2.status, 404);
}

// 3. Vault PUT, LIST, GET, auth enforcement, DELETE
{
  const auth = "a".repeat(64);
  const wrongAuth = "b".repeat(64);
  const vaultUrl = "https://relay.kelp.page/v1/vault/vault_abcdef123456/devices";
  const blob = JSON.stringify({ version: 1, vaultId: "vault_abcdef123456", deviceId: "dev_phone_1", ciphertextBase64Url: "CIPHERTEXT" });

  // Missing auth rejected
  const unauth = await worker.fetch(new Request(vaultUrl), env);
  assert.equal(unauth.status, 401);

  // Store device blob
  const putRes = await worker.fetch(
    new Request(`${vaultUrl}/dev_phone_1`, {
      method: "PUT",
      headers: { "X-Kelp-Auth": auth, "Content-Type": "application/json" },
      body: blob,
    }),
    env
  );
  assert.equal(putRes.status, 200);
  const putJson = await putRes.json();
  assert.ok(putJson.etag);

  // Wrong auth must be rejected with 403
  const forbidden = await worker.fetch(
    new Request(vaultUrl, { headers: { "X-Kelp-Auth": wrongAuth } }),
    env
  );
  assert.equal(forbidden.status, 403);

  // List devices
  const listRes = await worker.fetch(
    new Request(vaultUrl, { headers: { "X-Kelp-Auth": auth } }),
    env
  );
  assert.equal(listRes.status, 200);
  const listJson = await listRes.json();
  assert.equal(listJson.devices.length, 1);
  assert.equal(listJson.devices[0].deviceId, "dev_phone_1");

  // Fetch blob
  const getRes = await worker.fetch(
    new Request(`${vaultUrl}/dev_phone_1`, { headers: { "X-Kelp-Auth": auth } }),
    env
  );
  assert.equal(getRes.status, 200);
  assert.equal(await getRes.text(), blob);
  assert.equal(getRes.headers.get("ETag"), putJson.etag);

  // Delete blob
  const delRes = await worker.fetch(
    new Request(`${vaultUrl}/dev_phone_1`, { method: "DELETE", headers: { "X-Kelp-Auth": auth } }),
    env
  );
  assert.equal(delRes.status, 200);
  const afterDel = await worker.fetch(
    new Request(`${vaultUrl}/dev_phone_1`, { headers: { "X-Kelp-Auth": auth } }),
    env
  );
  assert.equal(afterDel.status, 404);
}

console.log("ALL KELP SYNC RELAY WORKER TESTS PASSED");
