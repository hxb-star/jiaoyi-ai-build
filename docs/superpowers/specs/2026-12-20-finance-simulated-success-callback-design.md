# 模拟担保成功回调接口设计（短版）

日期：2026-12-20　状态：待确认

## 背景

目前供应商调用 `POST /api/lots/{lotId}/bonds` 申请现金保证金或银行保函后，只会创建 `PENDING` 担保和 `ACTIVATE` 订单。必须手工运行 `scripts/finance-callback.mjs`，向 `POST /api/finance/callbacks/{channel}` 发送带 HMAC-SHA256 签名的 `ORDER_SUCCEEDED` 回调，验签通过后担保才会变成 `ACTIVE`。

## 目标与非目标

**目标**：在项目内新增一个模拟“渠道已收款 / 已开立保函”的 HTTP 接口。供应商申请担保成功后，页面自动调用它；服务端按脚本同一套规则生成签名回调，并真正发送给现有回调接口，最终完成 `PENDING → ACTIVE`。

**非目标**：不替代真实渠道回调，不改 `POST /api/finance/callbacks/{channel}` 的验签、时间窗、幂等、状态机与审计；不新增失败回调模拟；不支持 `REFUND`、`RELEASE`、`FORFEIT` 结算订单；保留 `scripts/finance-callback.mjs` 不变。

**已确认的选择**：不做演示/测试环境开关，所有环境都可调用。这意味着供应商可以不经真实付款激活自己的担保，是明确的演示能力取舍；README 需写明该风险。

## 已比较的方案

1. **新增模拟成功接口，申请成功后前端自动调用（采用）**：业务申请与渠道模拟解耦，仍能观察 `PENDING`，接口可单独重试。
2. 在 `POST /api/lots/{lotId}/bonds` 内直接完成激活：一步到位，但把外部渠道模拟混入业务事务，`PENDING` 形态基本消失，不采用。
3. 只加接口、不自动调用：仍需手工操作，不符合“申请时即发送成功回调”，不采用。

## 接口设计

`POST /api/finance/orders/{orderNo}/simulate-success`

- 无请求体，需 `SUPPLIER` 登录。
- 校验：订单不存在 `404 ORDER_NOT_FOUND`；订单所属担保的 `supplierOrgId` 不是当前供应商组织 `403 ORDER_FORBIDDEN`；订单用途不是 `ACTIVATE` 时 `409 ORDER_NOT_ACTIVATABLE`。
- 金额、渠道、订单号只从数据库订单读取，不接受客户端传入。
- 每次调用生成新的回调事件：`eventId = "sim-" + UUID`，`externalTradeNo = "SIM-" + 32 位十六进制 UUID`，`occurredAt = TimeSource.now()`。按脚本同样的字段生成 `ORDER_SUCCEEDED` JSON，并以 `timestamp + "\n" + channel + "\n" + eventId + "\n" + rawBody` 用 `app.finance.callback-secret` 做 HMAC-SHA256；`timestamp` 取 `TimeSource` 的秒级 Unix 时间。
- 通过 `RestClient` 真正向 `{app.finance.callback-base-url}/api/finance/callbacks/{channel}` 发送报文及 `X-Finance-Event-Id`、`X-Finance-Timestamp`、`X-Finance-Signature` 请求头。`callback-base-url` 缺省为 `http://127.0.0.1:${server.port:8080}`，可用环境变量 `JIAOYI_FINANCE_CALLBACK_BASE_URL` 覆盖。
- 原样透传回调接口的 HTTP 状态码与 JSON 响应体（成功时为 `200`、`applied=true`、`orderStatus=SUCCEEDED`、`bondStatus=ACTIVE`）。网络异常或无法连接回调地址返回 `502 SIMULATED_CALLBACK_FAILED`，订单保持 `PENDING`。
- 订单已是终态时仍走同一条签名回调：回调接口按既有规则返回 `200 IGNORED`（`applied=false`，带当前订单与担保状态），不重复迁移、不重复写审计，前端重试安全。
- 落点：`finance` 包新增 `FinanceSimulationService`（组装报文并签名）与 `FinanceCallbackSender`（`RestClient` 发送）；`FinanceController` 新增路由；不修改 `FinanceCallbackService`。

## 前端

- `submitBondForm`：`POST /api/lots/{lotId}/bonds` 成功后，从响应的 `orders` 找到 `purpose=ACTIVATE` 的订单，调用模拟成功接口，再刷新详情。刷新后担保为 `ACTIVE` 时提示“担保已生效，可以提交密封投标”；调用失败时提示原因，担保保持 `PENDING`。
- 当前供应商自己、状态为 `PENDING` 的 `ACTIVATE` 订单行显示“模拟渠道成功”按钮；点击调用同一接口并刷新，用于自动调用失败后重试。
- 页面文案明确这是模拟渠道成功，不是真实支付。

## 测试与验收

新增集成测试（真实 MySQL + MockMvc；HTTP 客户端通过 `MockMvcClientHttpRequestFactory` 接到同一 MockMvc 回调入口，覆盖真实签名发送链路）：

1. CASH 申请 → 模拟成功返回 `200`、`applied=true`；订单 `SUCCEEDED`、担保 `ACTIVE`、`externalTradeNo` 以 `SIM-` 开头，仅一条 `BID_BOND_ACTIVATED` 审计、一条回调事件；随后可提交密封投标。
2. BANK 保函申请 → 模拟成功走 `BANK` 通道并激活。
3. 其他供应商调用返回 403，状态、回调事件、审计均不变；非供应商 403。
4. `REFUND` 等非 `ACTIVATE` 订单返回 409，状态不变。
5. 已激活订单重复调用返回 `200 IGNORED`，不新增审计；匿名调用 401。

同步更新 README（接口表、3.8 说明、演示步骤与 curl 示例、安全风险提示）。验证命令：`mvn test` 全量通过、`node --check src/main/resources/static/app.js`；如可行，再启动应用做一次真实 HTTP 冒烟。

## 留给实现者的细节

- 事件 ID、外部流水号的具体前缀格式。
- 前端提示文案与失败后的刷新顺序。
- HTTP 客户端的测试接法（无真实端口时如何送到 MockMvc 回调入口）。
