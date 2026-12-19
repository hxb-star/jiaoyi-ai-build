#!/usr/bin/env node
// 针对正在运行的服务执行真实端到端冒烟测试。它使用 Node 的 WebCrypto，
// 执行与浏览器 SPA 相同的 RSA-OAEP(SHA-256) + AES-256-GCM 运算，因此
// 也验证了 Java <-> WebCrypto 之间的互操作性。
//
// 用法：node scripts/smoke-live.mjs [http://127.0.0.1:8080]
// 需要演示账号（默认 app.demo.enabled=true）以及 Node 18 及以上版本。

import { webcrypto as crypto, randomUUID } from "node:crypto";

const BASE = (process.argv[2] || process.env.JIAOYI_BASE_URL || "http://127.0.0.1:8080").replace(/\/$/, "");
const passwords = {
  buyer: "Buyer@12345",
  supplier_a: "Supplier@12345",
  supplier_b: "Supplier@12345",
  supplier_c: "Supplier@12345",
  supervisor: "Supervisor@12345"
};

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const b64 = (value) => Buffer.from(value instanceof ArrayBuffer ? new Uint8Array(value) : value).toString("base64");
const auth = (user) => "Basic " + Buffer.from(`${user}:${passwords[user]}`).toString("base64");

async function request(method, path, user, body, extraHeaders = {}) {
  const headers = { Authorization: auth(user), ...extraHeaders };
  let payload;
  if (body !== undefined) {
    headers["Content-Type"] = "application/json";
    payload = JSON.stringify(body);
  }
  const response = await fetch(BASE + path, { method, headers, body: payload });
  const text = await response.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = { message: text }; }
  if (!response.ok) {
    throw new Error(`${method} ${path} -> HTTP ${response.status}: ${data?.code || ""} ${data?.message || text}`);
  }
  return data;
}

async function seal(payload, publicKeyInfo) {
  const rsaKey = await crypto.subtle.importKey(
    "spki", Buffer.from(publicKeyInfo.publicKey, "base64"),
    { name: "RSA-OAEP", hash: "SHA-256" }, false, ["encrypt"]
  );
  const dataKey = await crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, true, ["encrypt"]);
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ciphertext = await crypto.subtle.encrypt(
    { name: "AES-GCM", iv }, dataKey, new TextEncoder().encode(JSON.stringify(payload))
  );
  const rawKey = await crypto.subtle.exportKey("raw", dataKey);
  const wrappedKey = await crypto.subtle.encrypt({ name: "RSA-OAEP" }, rsaKey, rawKey);
  return {
    keyId: publicKeyInfo.keyId,
    wrappedKey: b64(wrappedKey),
    iv: b64(iv),
    ciphertext: b64(ciphertext)
  };
}

async function submitSealed(lotId, user, priceCents, publicKeyInfo) {
  const envelope = await seal({
    priceCents,
    deliveryDays: 10,
    remark: `Node WebCrypto 冒烟报价（${user}）`
  }, publicKeyInfo);
  const idempotencyKey = `smoke-${randomUUID()}`;
  const receipt = await request("POST", `/api/lots/${lotId}/bids`, user, envelope, { "Idempotency-Key": idempotencyKey });
  // 即使同一请求发送两次，重放也必须保持幂等。
  const replay = await request("POST", `/api/lots/${lotId}/bids`, user, envelope, { "Idempotency-Key": idempotencyKey });
  if (replay.versionNo !== receipt.versionNo || replay.ciphertextSha256 !== receipt.ciphertextSha256) {
    throw new Error("idempotent replay mismatch for " + user);
  }
  return receipt;
}

async function waitForStatus(lotId, targetStatuses, timeoutMs) {
  const until = Date.now() + timeoutMs;
  let last;
  while (Date.now() < until) {
    last = await request("GET", `/api/lots/${lotId}`, "buyer");
    if (targetStatuses.includes(last.lot.status)) return last;
    await sleep(350);
  }
  throw new Error(`Timed out waiting for ${targetStatuses.join("/")}; last status=${last?.lot.status}`);
}

async function main() {
  console.log(`Live smoke against ${BASE}`);
  const me = await request("GET", "/api/auth/me", "buyer");
  console.log(`✓ buyer login: ${me.displayName} @ ${me.orgName}`);
  const publicKeyInfo = await request("GET", "/api/seal/public-key", "buyer");
  if (publicKeyInfo.envelopeVersion !== "v1" || publicKeyInfo.algorithm !== "RSA-OAEP-256") {
    throw new Error("unexpected public key protocol: " + JSON.stringify(publicKeyInfo));
  }
  console.log(`✓ fetched seal public key ${publicKeyInfo.keyId} (${publicKeyInfo.algorithm})`);

  const deadline = new Date(Date.now() + 9_000).toISOString();
  const created = await request("POST", "/api/lots", "buyer", {
    name: `实机冒烟 · 小额办公耗材采购 ${new Date().toLocaleTimeString("zh-CN", { hour12: false })}`,
    description: "由 scripts/smoke-live.mjs 创建：真实定时自动开标、Node WebCrypto 密封报价、公示期满定标与归档。",
    maxPriceCents: 1_000_000,
    bidDeadline: deadline,
    publicitySeconds: 3
  });
  const lotId = created.lot.id;
  await request("POST", `/api/lots/${lotId}/publish`, "buyer");
  console.log(`✓ published lot #${lotId}; bid deadline ${deadline}; publicity 3s`);

  const receiptA = await submitSealed(lotId, "supplier_a", 900_000, publicKeyInfo);
  const receiptB = await submitSealed(lotId, "supplier_b", 800_000, publicKeyInfo);
  const receiptC = await submitSealed(lotId, "supplier_c", 1_200_000, publicKeyInfo);
  // 用新的密封版本 8500.00 覆盖供应商 A 先前的 9000.00：只有最新版本才有效。
  const receiptA2 = await submitSealed(lotId, "supplier_a", 850_000, publicKeyInfo);
  if (receiptA2.versionNo !== 2 || receiptB.versionNo !== 1 || receiptC.versionNo !== 1 || receiptA.versionNo !== 1) {
    throw new Error("unexpected sealed version numbers");
  }
  const before = await request("GET", `/api/lots/${lotId}`, "supplier_a");
  if (before.lot.status !== "PUBLISHED" || before.openingResults.length !== 0
      || JSON.stringify(before).includes("850000") || JSON.stringify(before).includes("800000")) {
    throw new Error("pre-opening response leaked prices or status unexpected");
  }
  console.log(`✓ 4 sealed submissions accepted (A v1/v2, B, C), before-open response hides prices; hash ${receiptB.ciphertextSha256.slice(0, 12)}…`);

  // 让应用自身的 @Scheduled 定时任务（而不是本脚本）执行开标、评审并启动公示。
  const afterOpen = await waitForStatus(lotId, ["EVALUATED", "PUBLICITY", "AWARDED", "ARCHIVED", "FAILED"], 20_000);
  if (afterOpen.lot.status === "FAILED") throw new Error("lot failed unexpectedly: " + afterOpen.lot.failureReason);
  const ranked = afterOpen.evaluationResults.map((r) => ({
    rank: r.rankNo, supplier: r.supplierName, priceCents: r.priceCents, outcome: r.outcome, reason: r.reason
  }));
  console.log("✓ automatic opening/evaluation observed:", JSON.stringify(ranked));
  if (afterOpen.winner?.supplierName !== "乙供应商有限公司" || afterOpen.winner?.priceCents !== 800_000) {
    throw new Error("unexpected winner: " + JSON.stringify(afterOpen.winner));
  }
  const publicity = await waitForStatus(lotId, ["PUBLICITY", "AWARDED", "ARCHIVED"], 8_000);
  console.log(`✓ candidate publicity started, ends ${publicity.lot.publicityEndAt}`);

  // 仅在尚有余量时尝试提前定标；然后等到服务端确定的公示截止时间。
  if (Date.now() < new Date(publicity.lot.publicityEndAt).getTime()) {
    const early = await fetch(`${BASE}/api/lots/${lotId}/award`, {
      method: "POST", headers: { Authorization: auth("buyer") }
    });
    if (early.status !== 409) throw new Error("award before publicity end should be 409, got " + early.status);
    console.log("✓ early award rejected with 409 (publicity gate enforced by server)");
  }
  const waitMs = new Date(publicity.lot.publicityEndAt).getTime() - Date.now() + 450;
  if (waitMs > 0) await sleep(waitMs);

  const awarded = await request("POST", `/api/lots/${lotId}/award`, "buyer");
  if (awarded.lot.status !== "AWARDED" || awarded.lot.awardPriceCents !== 800_000
      || awarded.winner?.supplierName !== "乙供应商有限公司") {
    throw new Error("unexpected award state");
  }
  console.log(`✓ awarded to ${awarded.winner.supplierName} at ¥${(awarded.lot.awardPriceCents / 100).toFixed(2)}`);
  const archived = await request("POST", `/api/lots/${lotId}/archive`, "buyer");
  if (archived.lot.status !== "ARCHIVED" || !/^[a-f0-9]{64}$/.test(archived.archive.snapshotSha256)) {
    throw new Error("archive snapshot missing");
  }
  console.log(`✓ archived; snapshot SHA-256 ${archived.archive.snapshotSha256}`);

  const verify = await request("GET", "/api/audit/verify", "supervisor");
  const audit = await request("GET", `/api/lots/${lotId}/audit`, "supervisor");
  if (!verify.valid || verify.totalEntries < audit.length || audit.length < 10) {
    throw new Error("audit chain verification failed");
  }
  console.log(`✓ supervisor verified global audit chain: valid=true, global entries=${verify.totalEntries}, this lot events=${audit.length}`);
  console.log(`SMOKE OK — archived lot #${lotId}`);
}

main().catch((error) => {
  console.error("SMOKE FAILED:", error.message);
  process.exit(1);
});
