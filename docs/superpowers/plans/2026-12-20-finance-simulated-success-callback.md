# 模拟担保成功回调接口实现计划

> **面向 AI 代理的工作者：** 必需子技能：使用 subagent-driven-development（推荐）或 executing-plans 逐任务实现此计划。步骤使用复选框（`- [ ]`）语法来跟踪进度。

**目标：** 新增 `POST /api/finance/orders/{orderNo}/simulate-success`，并在供应商申请担保成功后由页面自动调用，生成与脚本同规则的签名 `ORDER_SUCCEEDED` 请求发给现有回调接口，完成 `PENDING → ACTIVE`。

**架构：** `FinanceSimulationService` 从数据库订单读取渠道/金额并组装报文、做 HMAC 签名；`FinanceCallbackSender` 用 `RestClient` 把带签名头的请求发到 `app.finance.callback-base-url` 下的 `/api/finance/callbacks/{channel}`；`FinanceController` 暴露新路由并透传回调响应。前端 `submitBondForm` 在申请成功后调用该路由，待处理订单行提供重试按钮。

**技术栈：** Java 17、Spring Boot 3.5.15、Spring `RestClient`、JUnit 5、MockMvc、真实 MySQL 测试库。

**规格：** [2026-12-20-finance-simulated-success-callback-design.md](../specs/2026-12-20-finance-simulated-success-callback-design.md)

## 全局约束

- 新增或修改的代码注释、Javadoc 一律使用中文；API 名、字段名、日志与业务文案保留原文。
- 不修改 `FinanceCallbackService` 的验签、幂等、时间窗、状态机与审计逻辑；不修改 `scripts/finance-callback.mjs`。
- 所有环境都可调用模拟成功接口，不加演示开关；接口只允许该订单所属组织的 `SUPPLIER` 调用，且订单用途必须是 `ACTIVATE`。
- 金额、渠道只取自数据库订单，绝不信任客户端传入；密钥只留在服务端。
- 新 record（请求/响应）须补齐中文 Javadoc 与 `@param`。
- 现有工作区有大量未提交改动，只暂存本次相关文件，绝不 `git reset`、`git checkout` 或提交其他改动。

## 审查重点（Review Focus）

- 回调地址不可达 / IO 异常：应返回 `502 SIMULATED_CALLBACK_FAILED`，订单仍为 `PENDING`，没有新的回调事件或生效审计。→ 任务 1 的 `FinanceCallbackSenderTest.rejectsWithBadGatewayWhenCallbackIsUnreachable`。
- 回调接口返回 4xx：发送器应透传状态码与响应体，不抛异常、不把失败当成功。→ 任务 1 的 `FinanceCallbackSenderTest.mismatchedSecretIsRejectedThroughSender`：用另一密钥签一个合法报文交给 sender 发到 MockMvc 回调入口，断言返回 `status()==401` 且 `body` 含 `CALLBACK_SIGNATURE_INVALID`。
- 其他组织或非供应商调用：必须 403 / 401，且状态、回调事件、审计都不变。→ 任务 1 的 `FinanceSimulatedSuccessIntegrationTest.onlyOwningSupplierCanSimulateSuccess` 与 `unauthenticatedSimulationIsRejected`。
- 非 `ACTIVATE` 订单（退款、解除、没收）：必须 409，不得被模拟成功。→ 任务 1 的 `FinanceSimulatedSuccessIntegrationTest.nonActivationOrderIsRejected`。
- 重复点击 / 重试：已终态订单应 `200 IGNORED`，不重复迁移、不新增生效审计。→ 任务 1 的 `FinanceSimulatedSuccessIntegrationTest.terminalOrderReplayIsIgnoredWithoutExtraAudit`。
- 前端自动调用失败：不得显示“担保已生效”，应保留 `PENDING` 并给出错误提示和重试按钮。→ 任务 2 的源码断言与人工检查 `submitBondForm` 的 catch 分支、`模拟渠道成功` 按钮。

---

### 任务 1：后端模拟成功接口

**文件：**
- 创建：`src/main/java/com/jiaoyi/finance/FinanceCallbackSender.java`
- 创建：`src/main/java/com/jiaoyi/finance/FinanceSimulationService.java`
- 修改：`src/main/java/com/jiaoyi/web/FinanceController.java`（构造器注入 `FinanceSimulationService`；在 `callback` 方法后新增路由）
- 修改：`src/main/resources/application.yml`（`app.finance.callback-base-url`）
- 测试：`src/test/java/com/jiaoyi/finance/FinanceSimulatedSuccessIntegrationTest.java`
- 测试：`src/test/java/com/jiaoyi/finance/FinanceCallbackSenderTest.java`

**接口与类型约定：**
- `FinanceCallbackSender(RestClient.Builder builder, @Value("${app.finance.callback-base-url:http://127.0.0.1:8080}") String callbackBaseUrl)`，`builder.baseUrl(callbackBaseUrl).build()`；方法 `FinanceCallbackResult send(String channel, String eventId, String timestamp, String signature, String rawBody)`。
  - POST `/api/finance/callbacks/{channel}`，`Content-Type: application/json`，头 `X-Finance-Event-Id` / `X-Finance-Timestamp` / `X-Finance-Signature`，体为原始 `rawBody`。
  - 2xx 与 4xx 都返回 `new FinanceCallbackResult(status, body, false)`；`RestClientResponseException` 取 `getStatusCode().value()` 与 `getResponseBodyAsString()`；其他 `RestClientException` 抛 `new ApiException(HttpStatus.BAD_GATEWAY, "SIMULATED_CALLBACK_FAILED", "模拟回调发送失败，请稍后重试")`。
- `FinanceSimulationService` 依赖 `FinanceRepository`、`TimeSource`、`ObjectMapper`、`FinanceCallbackSender`、`@Value("${app.finance.callback-secret:local-demo-finance-secret}") String secret`；方法 `public FinanceCallbackResult simulateActivationSuccess(String orderNo, CurrentUser actor)`，**不加 `@Transactional`**（里面要发 HTTP 请求，让回调在独立事务里落库）。
  - `finance.findOrderByOrderNo(orderNo)` 为空 → `ApiException.notFound("ORDER_NOT_FOUND", "担保订单不存在")`；`findBondById(order.bondId())` 为空 → `IllegalStateException`。
  - `actor.role() != Role.SUPPLIER` → `forbidden("ROLE_FORBIDDEN", ...)`；`bond.supplierOrgId() != actor.orgId()` → `forbidden("ORDER_FORBIDDEN", "只能模拟本组织担保订单的成功回调")`；`order.purpose() != FinanceOrderPurpose.ACTIVATE` → `conflict("ORDER_NOT_ACTIVATABLE", "只有待激活的担保订单可以模拟成功回调")`。
  - `now = timeSource.now().truncatedTo(ChronoUnit.MILLIS)`；`eventId = "sim-" + UUID.randomUUID()`；`externalTradeNo = "SIM-" + 去掉连字符的 UUID 前 24 位大写`；`timestamp = Long.toString(now.getEpochSecond())`。
  - 用 `LinkedHashMap` 生成报文：`eventType=ORDER_SUCCEEDED`、`orderNo`、`amountCents=order.amountCents()`、`externalTradeNo`、`occurredAt=now.toString()`；`objectMapper.writeValueAsString` 后调 `FinanceSignature.sign(secret, timestamp, order.channel().name(), eventId, rawBody)`，再 `sender.send(order.channel().name(), eventId, timestamp, signature, rawBody)`。
- `FinanceController`：`@PostMapping("/finance/orders/{orderNo}/simulate-success")`、`@PreAuthorize("hasRole('SUPPLIER')")`，取 `currentUser.require()` 调服务，返回 `ResponseEntity.status(result.status()).contentType(MediaType.APPLICATION_JSON).body(result.body())`。
- `application.yml` 的 `app.finance` 下加：
  `callback-base-url: "${JIAOYI_FINANCE_CALLBACK_BASE_URL:http://127.0.0.1:${server.port:8080}}"`。

- [ ] **步骤 1：先写失败的集成测试**

  新测试类 extends `IntegrationTestBase`；内嵌 `@TestConfiguration(proxyBeanMethods = false)`，用 `@Bean @Primary RestClient.Builder` 返回 `RestClient.builder().requestFactory(new MockMvcClientHttpRequestFactory(mvc))`，确保 `RestClient` 的请求进入同一 MockMvc 回调入口。每个用例先 `lotWithBond(50000)`（复用 `FinanceBondIntegrationTest` 的建标段/发布做法），`applyBond` 后调用新路由并断言：

  1. `cashBondSimulationSignsAndActivatesThroughExistingCallback`：`supplier_a` 申请 `CASH` 后调用 `/api/finance/orders/{orderNo}/simulate-success`，期望 200，`applied=true`、`accepted=true`、`duplicate=false`、`outcome=APPLIED`、`orderStatus=SUCCEEDED`、`bondStatus=ACTIVE`；数据库 `finance_order.status=SUCCEEDED` 且 `external_trade_no LIKE 'SIM-%'`，`finance_callback` 恰好 1 条（`channel=PAY`、`event_type=ORDER_SUCCEEDED`、`outcome=APPLIED`），`BID_BOND_ACTIVATED` 审计 = 1；随后 `submitEnvelope("supplier_a", lotId, "sim-success-bid-1", envelopeFor(800000))` 返回 200。
  2. `bankGuaranteeSimulationUsesBankChannel`：`GUARANTEE` + `validUntil=T0.plusSeconds(7200)` 申请后调用，200/`bondStatus=ACTIVE`，`finance_callback.channel=BANK`。
  3. `onlyOwningSupplierCanSimulateSuccess`：`supplier_b` 调用返回 403 且 `code=ORDER_FORBIDDEN`；`buyer` 返回 403；`supplier_a` 调未知订单号返回 404 且 `code=ORDER_NOT_FOUND`；以上调用后担保仍 `PENDING`、`finance_callback` 计数 0、生效审计 0。
  4. `nonActivationOrderIsRejected`：用 JDBC 插入该担保的一条 `REFUND` 且 `status=SUCCEEDED` 的订单（`order_no=FO-REFUND-SIM-TEST`，时间用 `UTC_TIMESTAMP(3)`），`supplier_a` 调用其模拟成功返回 409 且 `code=ORDER_NOT_ACTIVATABLE`，原激活单仍 `PENDING`。
  5. `terminalOrderReplayIsIgnoredWithoutExtraAudit`：先成功一次，再调用一次：200，`applied=false`、`outcome=IGNORED`、`orderStatus=SUCCEEDED`、`bondStatus=ACTIVE`；`finance_callback` 为 2 条、`BID_BOND_ACTIVATED` 仍为 1，`external_trade_no` 不变。
  6. `unauthenticatedSimulationIsRejected`：不带 Basic 凭据调用返回 401，担保仍 `PENDING`。

  同时写 `FinanceCallbackSenderTest`：
  - `rejectsWithBadGatewayWhenCallbackIsUnreachable`：用 `RestClient.builder().requestFactory((uri, method) -> { throw new IOException("拒绝连接"); })` 构造 sender，调用 `send("PAY", "evt-x", "1", "sig", "{}")`，断言抛 `ApiException`，`status()==HttpStatus.BAD_GATEWAY`、`code()=="SIMULATED_CALLBACK_FAILED"`。
  - `propagatesCallbackRejection`：构造 sender 指向 MockMvc 的回调入口，用另一密钥签一个合法报文发 `POST /api/finance/callbacks/PAY`，断言返回的 `FinanceCallbackResult.status()==401` 且 `body` 含 `CALLBACK_SIGNATURE_INVALID`（证明 4xx 被透传而不是抛异常）。该测试可直接用 `MockMvcClientHttpRequestFactory` 在普通 JUnit 里用 `@SpringBootTest + @AutoConfigureMockMvc` 的 `IntegrationTestBase` 子类方式实现；为简单起见也可把这条放在 `FinanceSimulatedSuccessIntegrationTest` 内用 `FinanceCallbackSender` 注入的 `RestClient.Builder` 手工构建一个指向 MockMvc 的 sender。

- [ ] **步骤 2：运行测试确认红灯**

  运行：`mvn -q -Dtest=FinanceSimulatedSuccessIntegrationTest,FinanceCallbackSenderTest test`
  预期：集成测试对新路由的断言失败（HTTP 404 而不是 200）；`FinanceCallbackSenderTest` 因类不存在编译失败或红灯。**不要**在当前步骤写生产代码。

- [ ] **步骤 3：实现最小生产代码**

  按上面的接口与类型约定新建 `FinanceCallbackSender`、`FinanceSimulationService`，在 `FinanceController` 注入并新增路由，在 `application.yml` 加 `callback-base-url`。类与 public 方法补中文 Javadoc；`FinanceSimulationService` 里的内部逻辑用中文注释解释参数取库、签名与错误码。

- [ ] **步骤 4：运行测试确认绿灯**

  运行：`mvn -q -Dtest=FinanceSimulatedSuccessIntegrationTest,FinanceCallbackSenderTest test`
  预期：PASS，0 failures。

- [ ] **步骤 5：Commit**

  ```powershell
  git add src/main/java/com/jiaoyi/finance/FinanceCallbackSender.java src/main/java/com/jiaoyi/finance/FinanceSimulationService.java src/main/java/com/jiaoyi/web/FinanceController.java src/main/resources/application.yml src/test/java/com/jiaoyi/finance/FinanceSimulatedSuccessIntegrationTest.java src/test/java/com/jiaoyi/finance/FinanceCallbackSenderTest.java
  git commit -m "feat: 新增模拟担保成功回调接口"
  ```

### 任务 2：前端申请后自动调用与重试按钮

**文件：**
- 修改：`src/main/resources/static/app.js`
  - `submitBondForm`：`const created = await api(...)` 后从 `created.orders` 找 `purpose === "ACTIVATE"` 且 `status === "PENDING"` 的订单，调用 ``api(`/api/finance/orders/${encodeURIComponent(order.orderNo)}/simulate-success`, { method: "POST" })``，再 `await refreshDetail(false)`；成功且最新担保 `ACTIVE` 时 `toast("担保已生效，可以提交密封投标。", "success")`；调用抛错时 `toast("担保申请已创建，但模拟渠道成功回调失败：" + e.message, "error")` 并 `await refreshDetail(false)`。`finally` 里恢复提交按钮可用。
  - `renderFinancePanel` 的订单行：若 `me.role === "SUPPLIER"`、该 `bond.supplierOrgId === me.orgId`、`order.purpose === "ACTIVATE"`、`order.status === "PENDING"` 且 `lot.biddingOpen`，渲染 `<button ... data-action="simulate-bond-success" data-order-no="...">模拟渠道成功</button>`，并在订单表格上方显示“模拟渠道成功仅用于演示，不代表真实到账。”。
  - `handleAction` 增加 `"simulate-bond-success"` 分支：确认提示“确认模拟渠道成功回调？这会把待生效担保直接置为已生效。”，禁用按钮，调用同一路由，`refreshDetail(false)` 后按响应/详情提示成功或失败；catch 中恢复按钮并刷新。
- 测试：`src/test/java/com/jiaoyi/WebSurfaceIntegrationTest.java`（在 `phaseTwoSpaEntrypointsAndCallbackScriptArePresent` 的 app.js 断言中追加 `/simulate-success` 与 `模拟渠道成功`）。

- [ ] **步骤 1：先写失败的源码断言**：在 `WebSurfaceIntegrationTest` 追加两个 `containsString` 断言。
- [ ] **步骤 2：运行确认红灯**：`mvn -q -Dtest=WebSurfaceIntegrationTest test`，预期失败（app.js 尚未包含新片段）。
- [ ] **步骤 3：按上面的约定修改 `app.js`**：注意现有 `handleAction` 的委托点击能收到 `button`；检查 `handleAction` 中用到 `button.dataset` 时的空值保护，沿用现有风格。渲染的订单行位于 `renderFinancePanel` 的 `orders` map 中，需同时保留原有展示。
- [ ] **步骤 4：验证**：`node --check src/main/resources/static/app.js`；`mvn -q -Dtest=WebSurfaceIntegrationTest test` 通过。
- [ ] **步骤 5：Commit**：只 `git add src/main/resources/static/app.js src/test/java/com/jiaoyi/WebSurfaceIntegrationTest.java`，提交 `feat: 申请担保后自动模拟渠道成功回调`。

### 任务 3：README 与最终验证

**文件：**
- 修改：`README.md`（3.8 资金与保函、API 表、三分钟演示补充第 1 条、本地手动模拟段落）

- [ ] **步骤 1：更新文档**
  - 在 3.8 增加新接口说明：`POST /api/finance/orders/{orderNo}/simulate-success`，仅该订单所属供应商且 `ACTIVATE` 订单可用；服务端按脚本规则签名并真正 POST 到回调接口；回调响应原样透传；`app.finance.callback-base-url` / `JIAOYI_FINANCE_CALLBACK_BASE_URL` 可覆盖回发地址；订单已终态返回 200 `IGNORED`。
  - API 表新增一行；3.8 的手动脚本示例前补页面新流程：申请后前端自动调用、失败可点“模拟渠道成功”重试；再保留 `curl`/PowerShell 调用新接口的示例。
  - 明确写出安全提示：按需求所有环境开放，任何供应商都能让自己的待处理担保直接生效，仅适合演示/验收；接入真实资金前必须移除该路由或加访问控制/环境开关。
- [ ] **步骤 2：全量验证**
  - `mvn test`（全部测试通过，记录测试数）
  - `node --check src/main/resources/static/app.js`
  - 如可启动应用：`mvn -q -DskipTests package`，`java -jar target/jiaoyi-ai-build-0.1.0-SNAPSHOT.jar --server.port=18080` 后台运行，用 `curl`（Basic `supplier_a:Supplier@12345`）验证模拟成功接口真实 HTTP 回发，最后停掉进程。
- [ ] **步骤 3：Commit**：`git add README.md`，提交 `docs: 说明模拟担保成功回调接口与安全边界`。

**完成定义：** 新接口集成测试与全量 `mvn test` 全绿，前端源码断言与 `node --check` 通过，README 写明用法与风险，只有本次相关文件被提交。
