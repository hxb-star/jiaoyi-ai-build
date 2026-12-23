#!/usr/bin/env node
// 真实 MinIO 附件端到端冒烟：Node WebCrypto 生成密文、预签名直传、开标后下载并解密。
// 用法：node scripts/attachments-smoke.mjs [http://127.0.0.1:8080]
// 需要演示账号、已启动且启用演示数据的应用，以及已启动的本地 MinIO（见 scripts/minio-demo.ps1）。

import { webcrypto as crypto, randomUUID } from "node:crypto";

const BASE = (process.argv[2] || process.env.JIAOYI_BASE_URL || "http://127.0.0.1:8080").replace(/\/$/, "");
const passwords = {
  buyer: "Buyer@12345",
  supplier_a: "Supplier@12345",
  supplier_b: "Supplier@12345",
  supervisor: "Supervisor@12345"
};

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const b64 = (value) => Buffer.from(value instanceof ArrayBuffer ? new Uint8Array(value) : value).toString("base64");
const hex = (value) => Buffer.from(value instanceof ArrayBuffer ? new Uint8Array(value) : value).toString("hex");
const auth = (user) => "Basic " + Buffer.from(`${user}:${passwords[user]}`).toString("base64");

async function sha256Hex(value) {
  return hex(await crypto.subtle.digest("SHA-256", value));
}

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

async function rawStatus(method, path, user) {
  const response = await fetch(BASE + path, { method, headers: { Authorization: auth(user) } });
  await response.arrayBuffer();
  return response.status;
}

async function postToStorage(uploadUrl, fields, body, fileName, contentType) {
  const form = new FormData();
  for (const [key, value] of Object.entries(fields || {})) {
    form.append(key, value);
  }
  form.append("file", new Blob([body], { type: contentType }), fileName);
  const response = await fetch(uploadUrl, { method: "POST", body: form });
  await response.arrayBuffer();
  if (!response.ok) {
    throw new Error(`预签名 POST 失败：HTTP ${response.status}`);
  }
}

async function downloadBytes(url) {
  const response = await fetch(url);
  if (!response.ok) throw new Error(`预签名 GET 失败：HTTP ${response.status}`);
  return new Uint8Array(await response.arrayBuffer());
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

async function waitForOpening(lotId, timeoutMs) {
  const opened = ["OPENED", "EVALUATED", "PUBLICITY", "AWARDED", "ARCHIVED", "FAILED"];
  const until = Date.now() + timeoutMs;
  let last;
  while (Date.now() < until) {
    last = await request("GET", `/api/lots/${lotId}`, "buyer");
    if (opened.includes(last.lot.status)) return last;
    await sleep(400);
  }
  throw new Error(`等待开标超时：最后状态 ${last?.lot.status}`);
}

async function main() {
  console.log(`Attachments smoke against ${BASE}`);
  await request("GET", "/api/auth/me", "buyer");
  const publicKeyInfo = await request("GET", "/api/seal/public-key", "buyer");

  const deadline = new Date(Date.now() + 20_000).toISOString();
  const created = await request("POST", "/api/lots", "buyer", {
    name: `附件真实冒烟 ${new Date().toLocaleTimeString("zh-CN", { hour12: false })}`,
    description: "由 scripts/attachments-smoke.mjs 创建：真实 MinIO 预签名直传、浏览器端加密与开标后解密。",
    maxPriceCents: 1_000_000,
    bidDeadline: deadline,
    publicitySeconds: 3
  });
  const lotId = created.lot.id;

  // 1. 招标文件：采购人上传、完成、发布，供应商列表与下载。
  const tenderBytes = new TextEncoder().encode(`招标文件演示正文 ${new Date().toISOString()}`);
  const tenderSha = await sha256Hex(tenderBytes);
  const tenderIntent = await request("POST", `/api/lots/${lotId}/attachments`, "buyer", {
    kind: "TENDER",
    fileName: "附件冒烟-招标文件.pdf",
    contentType: "application/pdf",
    sizeBytes: tenderBytes.byteLength,
    sha256: tenderSha
  });
  if (tenderIntent.status !== "PENDING") throw new Error("招标文件上传意图状态异常");
  await postToStorage(tenderIntent.uploadUrl, tenderIntent.uploadFields, tenderBytes,
    "附件冒烟-招标文件.pdf", "application/pdf");
  const tenderDone = await request("POST", `/api/attachments/${tenderIntent.id}/complete`, "buyer");
  if (tenderDone.status !== "READY") throw new Error("招标文件完成确认状态异常");

  // 1b. 策略必须拒绝超出声明长度的上传，防止绕过后端大小校验占用对象存储。
  const oversizeIntent = await request("POST", `/api/lots/${lotId}/attachments`, "buyer", {
    kind: "TENDER",
    fileName: "超限测试.pdf",
    contentType: "application/pdf",
    sizeBytes: tenderBytes.byteLength,
    sha256: tenderSha
  });
  let oversizeRejected = false;
  try {
    await postToStorage(oversizeIntent.uploadUrl, oversizeIntent.uploadFields,
      new Uint8Array(tenderBytes.byteLength + 1), "超限测试.pdf", "application/pdf");
  } catch {
    oversizeRejected = true;
  }
  if (!oversizeRejected) throw new Error("预签名 POST 策略未拒绝超长上传");
  await request("DELETE", `/api/attachments/${oversizeIntent.id}`, "buyer");
  console.log("✓ 预签名 POST 策略拒绝超出声明长度的上传");

  await request("POST", `/api/lots/${lotId}/publish`, "buyer");

  const tenderList = await request("GET", `/api/lots/${lotId}/attachments`, "supplier_a");
  if (tenderList.tenderAttachments.length !== 1) throw new Error("供应商看不到招标文件");
  const tenderDownload = await request("GET", `/api/attachments/${tenderIntent.id}/download`, "supplier_a");
  if (tenderDownload.encrypted) throw new Error("招标文件不应被标记为加密");
  const fetchedTender = await downloadBytes(tenderDownload.url);
  if (await sha256Hex(fetchedTender) !== tenderSha) throw new Error("招标文件下载摘要不一致");
  console.log("✓ 招标文件：预签名直传、发布后供应商下载并校验 SHA-256");

  // 2. 投标文件：浏览器/Node WebCrypto 加密 -> 预签名直传 -> 随密封信封提交。
  const plain = new TextEncoder().encode(`投标响应文件正文 ${new Date().toISOString()}`);
  const plainSha = await sha256Hex(plain);
  const fileKey = await crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, true, ["encrypt"]);
  const fileKeyRaw = new Uint8Array(await crypto.subtle.exportKey("raw", fileKey));
  const fileIv = crypto.getRandomValues(new Uint8Array(12));
  const ciphertext = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv: fileIv }, fileKey, plain));
  if (ciphertext.byteLength !== plain.byteLength + 16) throw new Error("GCM 密文长度不符合预期");

  const bidIntent = await request("POST", `/api/lots/${lotId}/attachments`, "supplier_a", {
    kind: "BID",
    fileName: "附件冒烟-投标文件.pdf",
    contentType: "application/pdf",
    sizeBytes: plain.byteLength,
    sha256: plainSha
  });
  await postToStorage(bidIntent.uploadUrl, bidIntent.uploadFields, ciphertext,
    "附件冒烟-投标文件.pdf", "application/octet-stream");
  const bidDone = await request("POST", `/api/attachments/${bidIntent.id}/complete`, "supplier_a");
  if (bidDone.status !== "READY") throw new Error("投标文件完成确认状态异常");

  const envelope = await seal({
    priceCents: 800_000,
    deliveryDays: 10,
    remark: "附件真实冒烟",
    attachment: { id: bidIntent.id, key: b64(fileKeyRaw), iv: b64(fileIv) }
  }, publicKeyInfo);
  const submitBody = { ...envelope, attachmentId: bidIntent.id };
  const idempotencyKey = `attachments-smoke-${randomUUID()}`;
  const receipt = await request("POST", `/api/lots/${lotId}/bids`, "supplier_a", submitBody,
    { "Idempotency-Key": idempotencyKey });
  if (receipt.versionNo !== 1) throw new Error("首次投标版本号异常");
  const replay = await request("POST", `/api/lots/${lotId}/bids`, "supplier_a", submitBody,
    { "Idempotency-Key": idempotencyKey });
  if (replay.versionNo !== receipt.versionNo || replay.ciphertextSha256 !== receipt.ciphertextSha256) {
    throw new Error("投标幂等重放不一致");
  }
  console.log("✓ 投标文件：WebCrypto 加密、预签名直传、随信封提交并幂等重放");

  // 3. 开标前：采购人看不到投标附件；下载描述被拒；列表无密钥字段。
  const beforeList = await request("GET", `/api/lots/${lotId}/attachments`, "buyer");
  if (beforeList.bidAttachments.length !== 0) throw new Error("开标前采购人不应看到投标附件");
  if (JSON.stringify(beforeList).includes("fileKey")) throw new Error("开标前列表泄露了 fileKey");
  if (await rawStatus("GET", `/api/attachments/${bidIntent.id}/download`, "buyer") !== 409) {
    throw new Error("开标前下载投标附件应返回 409");
  }
  const ownList = await request("GET", `/api/lots/${lotId}/attachments`, "supplier_a");
  if (!ownList.myBidAttachment || ownList.bidAttachments.length !== 0) {
    throw new Error("供应商本人应能看到待开标附件元数据，但看不到已开标列表");
  }
  const otherList = await request("GET", `/api/lots/${lotId}/attachments`, "supplier_b");
  if (otherList.bidAttachments.length !== 0) throw new Error("其他供应商不应看到投标附件元数据");
  console.log("✓ 开标前：投标附件密钥与下载凭证未暴露");

  // 4. 等应用自身的定时任务自动开标并进入披露状态。
  const opened = await waitForOpening(lotId, 45_000);
  if (opened.lot.status === "FAILED") throw new Error(`标段意外流标：${opened.lot.failureReason}`);
  console.log(`✓ 自动开标完成，当前状态 ${opened.lot.status}`);

  // 5. 开标后：授权采购人取得密文与密钥，解密并校验摘要；未授权供应商被拒；篡改被拒。
  const bidList = await request("GET", `/api/lots/${lotId}/attachments`, "buyer");
  if (bidList.bidAttachments.length !== 1) throw new Error("开标后采购人应看到投标附件");
  if (JSON.stringify(bidList).includes("fileKey") || JSON.stringify(bidList).includes("objectKey")) {
    throw new Error("附件列表泄露了密钥或对象键");
  }
  const info = await request("GET", `/api/attachments/${bidIntent.id}/download`, "buyer");
  if (!info.encrypted || !info.fileKey || !info.iv) throw new Error("下载描述缺少密文解密参数");
  const fetchedCipher = await downloadBytes(info.url);
  if (fetchedCipher.byteLength !== plain.byteLength + 16) throw new Error("MinIO 中投标文件大小不是明文 + 16");

  const decryptKey = await crypto.subtle.importKey(
    "raw", Buffer.from(info.fileKey, "base64"), { name: "AES-GCM" }, false, ["decrypt"]
  );
  const decrypted = await crypto.subtle.decrypt(
    { name: "AES-GCM", iv: Buffer.from(info.iv, "base64") }, decryptKey, fetchedCipher
  );
  if (await sha256Hex(decrypted) !== info.sha256) throw new Error("解密后 SHA-256 校验失败");

  const tampered = fetchedCipher.slice();
  tampered[tampered.length - 1] ^= 0x01;
  let tamperRejected = false;
  try {
    await crypto.subtle.decrypt({ name: "AES-GCM", iv: Buffer.from(info.iv, "base64") }, decryptKey, tampered);
  } catch {
    tamperRejected = true;
  }
  if (!tamperRejected) throw new Error("篡改过的密文竟然通过 AES-GCM 校验");
  if (await rawStatus("GET", `/api/attachments/${bidIntent.id}/download`, "supplier_b") !== 403) {
    throw new Error("其他供应商下载投标附件应返回 403");
  }
  const supervisorInfo = await request("GET", `/api/attachments/${bidIntent.id}/download`, "supervisor");
  if (!supervisorInfo.encrypted || !supervisorInfo.fileKey) throw new Error("监管应能取得解密下载描述");
  console.log("✓ 开标后：采购人解密并校验 SHA-256；其他供应商 403；篡改密文解密失败");
  console.log(`ATTACHMENTS SMOKE OK — lot #${lotId}`);
}

main().catch((error) => {
  console.error("ATTACHMENTS SMOKE FAILED:", error.message);
  process.exit(1);
});
