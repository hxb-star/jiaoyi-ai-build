#!/usr/bin/env node
import { createHmac, randomUUID } from "node:crypto";

// 本地演示/联调用签名回调脚本：密钥只从环境变量读取，绝不写入浏览器端。
// 用法：node scripts/finance-callback.mjs <baseUrl> <channel> <orderNo> <amountCents> [eventType] [externalTradeNo]

const [baseUrl = "http://127.0.0.1:8080", channel = "PAY", orderNo, amountRaw,
    eventType = "ORDER_SUCCEEDED", externalTradeNo = ""] = process.argv.slice(2);

if (!orderNo || !amountRaw) {
    console.error("用法: node scripts/finance-callback.mjs <baseUrl> <channel> <orderNo> <amountCents> [ORDER_SUCCEEDED|ORDER_FAILED] [externalTradeNo]");
    process.exit(2);
}

const amountCents = Number(amountRaw);
if (!Number.isInteger(amountCents) || amountCents < 0) {
    console.error("amountCents 必须是非负整数分");
    process.exit(2);
}
if (!["PAY", "BANK"].includes(channel)) {
    console.error("channel 必须为 PAY 或 BANK");
    process.exit(2);
}
if (!["ORDER_SUCCEEDED", "ORDER_FAILED"].includes(eventType)) {
    console.error("eventType 必须为 ORDER_SUCCEEDED 或 ORDER_FAILED");
    process.exit(2);
}

const secret = process.env.JIAOYI_FINANCE_CALLBACK_SECRET || "local-demo-finance-secret";
const eventId = process.env.JIAOYI_FINANCE_EVENT_ID || `evt-${randomUUID()}`;
const timestamp = Math.floor(Date.now() / 1000).toString();
const payload = {
    eventType,
    orderNo,
    amountCents,
    externalTradeNo: externalTradeNo || null,
    occurredAt: new Date().toISOString()
};
if (eventType === "ORDER_FAILED") {
    payload.failureReason = process.env.JIAOYI_FINANCE_FAILURE_REASON || "渠道返回失败";
}

const rawBody = JSON.stringify(payload);
const signature = createHmac("sha256", secret)
    .update(`${timestamp}\n${channel}\n${eventId}\n${rawBody}`, "utf8")
    .digest("hex");

const url = new URL(`/api/finance/callbacks/${channel}`, baseUrl).toString();
const response = await fetch(url, {
    method: "POST",
    headers: {
        "Content-Type": "application/json",
        "X-Finance-Event-Id": eventId,
        "X-Finance-Timestamp": timestamp,
        "X-Finance-Signature": signature
    },
    body: rawBody
});
const text = await response.text();
console.log(JSON.stringify({ url, eventId, timestamp, status: response.status, body: text }, null, 2));
process.exitCode = response.ok ? 0 : 1;
