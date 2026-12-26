import assert from "node:assert/strict";
import path from "node:path";

const srcPath = path.resolve(import.meta.dirname, "../src/index.ts");

// In-memory KV mock tracking read/write/list operation counts to verify quota optimizations
function createMemoryKv() {
  const store = new Map();
  const stats = { gets: 0, puts: 0, deletes: 0, lists: 0 };
  return {
    stats,
    store,
    async get(key) {
      stats.gets++;
      return store.has(key) ? store.get(key) : null;
    },
    async put(key, value) {
      stats.puts++;
      store.set(key, value);
    },
    async delete(key) {
      stats.deletes++;
      store.delete(key);
    },
    async list({ prefix = "" } = {}) {
      stats.lists++;
      const keys = [];
      for (const k of store.keys()) {
        if (k.startsWith(prefix)) keys.push({ name: k });
      }
      return { keys, list_complete: true };
    },
  };
}

const workerModule = await import(srcPath);
const worker = workerModule.default;
const kv = createMemoryKv();
const env = { KELP_SYNC_KV: kv };

// 1. Health check
{
  const res = await worker.fetch(new Request("https://relay.kelp.page/v1/health"), env);
  assert.equal(res.status, 200);
  const data = await res.json();
  assert.equal(data.ok, true);
  assert.equal(data.version, 3);
}

// 2. Short pairing code one-time destructive drop + JSON validation
{
  const badRes = await worker.fetch(
    new Request("https://relay.kelp.page/v1/pair/slot_12345678", { method: "POST", body: "not-json" }),
    env
  );
  assert.equal(badRes.status, 400);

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

// 3. Vault v3 single-key index: 0 KV.list() calls, concurrent PUTs, unchanged PUT = 0 writes, If-None-Match 304 on /devices & /:deviceId
{
  const auth = "a".repeat(64);
  const wrongAuth = "b".repeat(64);
  const vaultUrl = "https://relay.kelp.page/v1/vault/vault_abcdef123456/devices";
  const blob1 = JSON.stringify({ version: 1, vaultId: "vault_abcdef123456", deviceId: "dev_phone_1", ciphertextBase64Url: "CIPHERTEXT_1" });
  const blob2 = JSON.stringify({ version: 1, vaultId: "vault_abcdef123456", deviceId: "dev_tv_2", ciphertextBase64Url: "CIPHERTEXT_2" });

  // Missing auth rejected
  const unauth = await worker.fetch(new Request(vaultUrl), env);
  assert.equal(unauth.status, 401);

  const listsBefore = kv.stats.lists;

  // Concurrent PUT from two devices must preserve BOTH entries without clobbering
  const [putRes1, putRes2] = await Promise.all([
    worker.fetch(
      new Request(`${vaultUrl}/dev_phone_1`, {
        method: "PUT",
        headers: { "X-Kelp-Auth": auth, "Content-Type": "application/json" },
        body: blob1,
      }),
      env
    ),
    worker.fetch(
      new Request(`${vaultUrl}/dev_tv_2`, {
        method: "PUT",
        headers: { "X-Kelp-Auth": auth, "Content-Type": "application/json" },
        body: blob2,
      }),
      env
    ),
  ]);
  assert.equal(putRes1.status, 200);
  assert.equal(putRes2.status, 200);
  const putJson1 = await putRes1.json();
  assert.ok(putJson1.etag);

  // Re-uploading identical blob performs ZERO KV writes
  const putsBeforeNoop = kv.stats.puts;
  const noopPut = await worker.fetch(
    new Request(`${vaultUrl}/dev_phone_1`, {
      method: "PUT",
      headers: { "X-Kelp-Auth": auth, "Content-Type": "application/json" },
      body: blob1,
    }),
    env
  );
  assert.equal(noopPut.status, 200);
  assert.equal(kv.stats.puts, putsBeforeNoop, "Identical PUT must perform 0 KV writes");

  // Wrong auth must be rejected with 403
  const forbidden = await worker.fetch(
    new Request(vaultUrl, { headers: { "X-Kelp-Auth": wrongAuth } }),
    env
  );
  assert.equal(forbidden.status, 403);

  // List devices returns BOTH devices with ETag and 0 KV.list() calls
  const listRes = await worker.fetch(
    new Request(vaultUrl, { headers: { "X-Kelp-Auth": auth } }),
    env
  );
  assert.equal(listRes.status, 200);
  const indexEtag = listRes.headers.get("ETag");
  assert.ok(indexEtag);
  const listJson = await listRes.json();
  assert.equal(listJson.devices.length, 2);
  const ids = listJson.devices.map((d) => d.deviceId).sort();
  assert.deepEqual(ids, ["dev_phone_1", "dev_tv_2"]);
  assert.equal(kv.stats.lists, listsBefore, "v3 vault must never call KV.list()");

  // Conditional GET /devices with matching index ETag returns 304 Not Modified
  const list304 = await worker.fetch(
    new Request(vaultUrl, { headers: { "X-Kelp-Auth": auth, "If-None-Match": indexEtag } }),
    env
  );
  assert.equal(list304.status, 304);

  // Fetch blob
  const getRes = await worker.fetch(
    new Request(`${vaultUrl}/dev_phone_1`, { headers: { "X-Kelp-Auth": auth } }),
    env
  );
  assert.equal(getRes.status, 200);
  assert.equal(await getRes.text(), blob1);
  assert.equal(getRes.headers.get("ETag"), putJson1.etag);

  // Conditional GET with matching ETag returns 304 Not Modified
  const notModRes = await worker.fetch(
    new Request(`${vaultUrl}/dev_phone_1`, {
      headers: { "X-Kelp-Auth": auth, "If-None-Match": putJson1.etag },
    }),
    env
  );
  assert.equal(notModRes.status, 304);

  // Delete blob removes device from vault_idx as well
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
  const listAfterDel = await (
    await worker.fetch(new Request(vaultUrl, { headers: { "X-Kelp-Auth": auth } }), env)
  ).json();
  assert.deepEqual(
    listAfterDel.devices.map((d) => d.deviceId),
    ["dev_tv_2"]
  );
}

console.log("ALL KELP SYNC RELAY WORKER TESTS PASSED");
