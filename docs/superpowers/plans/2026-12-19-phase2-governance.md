# 第二阶段：资金担保、公告异议、专家评审与监管查询 实现计划

> **面向 AI 代理的工作者：** 必需子技能：使用 subagent-driven-development（推荐）或 executing-plans 逐任务实现此计划。步骤使用复选框（`- [ ]`）语法来跟踪进度。

**目标：** 在不破坏第一阶段交易核心的前提下，交付担保与对账闭环、公告异议阻断定标、专家独立评分/复核、监管查询与 CSV 导出，并补齐 SPA 与文档。

**架构：** 继续使用模块化单体（Spring Boot 3.5 / JDK 17 / MySQL / MyBatis-Plus）。V002 只新增表，不改 V001 列；资金、公告异议、专家、监管各自独立分包，通过标段行锁、担保行锁、唯一索引和现有审计链保证一致性。

**技术栈：** JDK 17、Spring Boot 3.5.15、Spring Security（HTTP Basic 演示）、MyBatis-Plus 3.5.17、MySQL 5.7+/8.0、Jackson、JUnit 5、AssertJ、MockMvc、真实 MySQL 测试、原生 HTML/CSS/JS。

**规格：** `docs/superpowers/specs/2026-12-19-phase2-governance-design.md`（本计划的论证依据，执行者必须先读）

## 全局约束

- 金额一律整数“分”`BIGINT`，时间一律 UTC `Instant`/`DATETIME(3)`，业务时钟只用 `TimeSource`。
- 新生产数据访问必须走 MyBatis-Plus Mapper；生产组件不得直接依赖 `JdbcTemplate`。
- 无 Flyway/Liquibase；新增 `src/main/resources/db/schema/V002__phase2.sql`，全部 `CREATE TABLE IF NOT EXISTS`，不改 V001；测试 profile 按 V001、V002 顺序初始化，生产不自动建表。
- 所有关键写操作与审计同事务；审计链哈希算法和实体 `TENDER_LOT` 的既有事件不得改变。全局对账审计可使用新的 `entity_type` 但必须复用同一哈希链。
- 新增或修改的代码注释统一中文；不要改无关代码或英文业务错误文案。
- 原有 32 个自动化测试必须持续通过；每任务结束提交一次 Git commit。

## 审查重点（Review Focus）

- 同一渠道同一事件 ID 的重放（含并发与超过 300 秒）只返回首次保存的响应，不重复改状态、不重复写审计；同事件不同原文必须 409。
- 担保要求只约束新投标写入，不能破坏既有 `Idempotency-Key` 相同信封的合法重放；保函到期早于投标截止必须拒绝。
- 公示期截止后若存在 `OPEN` 或 `UPHELD` 案件，定标与并发提交案件至少要有一方失败，绝不能产生“已定标但带有阻断案件”。
- 专家评分专家在任何阶段都看不到其他专家原始评分；缺少一名专家、跨轮提交、重复提交、非分配专家提交都必须被拒绝；退回后旧分保留、新轮从零开始。
- 结算失败或延迟激活回调后仍有补偿路径；同一担保不能同时存在两笔 `PENDING` 结算单；归档后的回调可以更新担保/订单但不得改交易主数据。

---

### 任务 1：V002 基础、角色与状态机扩展

**文件：**
- 创建：`src/main/resources/db/schema/V002__phase2.sql`
- 创建：`src/test/java/com/jiaoyi/Phase2FoundationTest.java`
- 修改：`src/test/resources/application-test.yml`
- 修改：`src/main/java/com/jiaoyi/auth/Role.java`
- 修改：`src/main/java/com/jiaoyi/lot/LotStatus.java`
- 修改：`src/main/java/com/jiaoyi/bootstrap/DemoDataInitializer.java`
- 修改：`src/test/java/com/jiaoyi/support/IntegrationTestBase.java`
- 修改：`src/test/java/com/jiaoyi/lot/LotStatusTest.java`
- 修改：`src/test/java/com/jiaoyi/bootstrap/DemoDataInitializerIntegrationTest.java`

- [ ] **步骤 1：编写失败的测试**
  - `Phase2FoundationTest.tablesExistAfterTestSchemaInitialization()`：查询 `information_schema.tables`，断言 9 张表存在：`lot_extension、expert_review、expert_score、announcement、objection_case、finance_bond、finance_order、finance_callback、reconciliation_batch`。
  - `Phase2FoundationTest.roleAndStatusesAreAvailable()`：断言 `Role.valueOf("EXPERT")`；`LotStatus.OPENED.canTransitionTo(EXPERT_REVIEW)`、`EXPERT_REVIEW → EVALUATED/FAILED`、`PUBLICITY → FAILED`；`EXPERT_REVIEW.hasOpeningDisclosure()` 为 true、`hasEvaluationDisclosure()` 为 false。
  - `LotStatusTest` 更新合法迁移矩阵与披露标志。
  - `DemoDataInitializerIntegrationTest` 更新期望：9 个演示账号、6 个组织，包含 `expert1、expert2、expert3、expert_reviewer`，角色均为 `EXPERT`；二次执行仍 9/6。
- [ ] **步骤 2：运行测试验证失败**

  运行：`mvn -q -Dtest=Phase2FoundationTest,LotStatusTest,DemoDataInitializerIntegrationTest test`  
  预期：FAIL（缺少表、`EXPERT`、`EXPERT_REVIEW` 或人数仍为 5/5）。

- [ ] **步骤 3：实现最小基线**
  - 按规格第 5 节创建 V002：`lot_extension`、`expert_review`（含 `active_guard` 生成列和 `UNIQUE(lot_id, active_guard)`）、`expert_score`（`UNIQUE(lot_id, round_no, expert_user_id, bid_id)`）、`announcement`（`UNIQUE(lot_id, announcement_type)`）、`objection_case`、`finance_bond`（`UNIQUE(lot_id, supplier_org_id)`、`bond_no` 唯一）、`finance_order`（含 `pending_guard = CASE WHEN status='PENDING' THEN 1 ELSE NULL END` 及 `UNIQUE(bond_id, pending_guard)`）、`finance_callback`（`UNIQUE(channel,event_id)`，含响应状态码/响应体）、`reconciliation_batch`。
  - `application-test.yml` 的 `schema-locations` 改为同时包含 V001、V002。
  - `Role` 增加 `EXPERT`；`LotStatus` 增加 `EXPERT_REVIEW`（开标已披露、评审未披露）和允许迁移；`DemoDataInitializer` 增加专家组织与四个专家账号（密码 `Expert@12345`）。
  - `IntegrationTestBase` 的清理表列表按外键顺序加入新表；新增 `expertOrgId`、`expert1Id..expert3Id`、`reviewerId` 和 4 个 `EXPERT` 用户。
- [ ] **步骤 4：运行测试验证通过**

  运行：`mvn -q -Dtest=Phase2FoundationTest,LotStatusTest,DemoDataInitializerIntegrationTest test`  
  预期：PASS，0 failures/errors。

- [ ] **步骤 5：Commit**

  `git add` 上述文件后提交：`feat: 建立第二阶段数据库与角色状态机基础`

---

### 任务 2：担保申请、验签回调、幂等与投标门

**文件：**
- 创建：`src/main/java/com/jiaoyi/persistence/entity/{LotExtensionEntity,FinanceBondEntity,FinanceOrderEntity,FinanceCallbackEntity}.java`
- 创建：`src/main/java/com/jiaoyi/persistence/mapper/{LotExtensionMapper,FinanceBondMapper,FinanceOrderMapper,FinanceCallbackMapper}.java`
- 创建：`src/main/java/com/jiaoyi/lot/LotExtension.java`、`LotExtensionRepository.java`
- 创建：`src/main/java/com/jiaoyi/finance/{BondType,BondStatus,FinanceChannel,FinanceOrderPurpose,FinanceOrderStatus}.java`
- 创建：`src/main/java/com/jiaoyi/finance/{Bond,FinanceOrder,FinanceCallbackPayload,FinanceCallbackResult,FinanceRepository,FinanceSignature,FinanceService,FinanceCallbackService}.java`
- 创建：`src/main/java/com/jiaoyi/web/FinanceController.java`
- 修改：`src/main/java/com/jiaoyi/web/ApiDtos.java`（`ProjectDraftRequest` 末尾加可选 `String evaluationRule, Long bidBondCents`，`LotInfo` 加 `long bidBondCents`）
- 修改：`src/main/java/com/jiaoyi/project/{ProjectDraftCommand,ProjectService}.java`
- 修改：`src/main/java/com/jiaoyi/web/{LotController,LotQueryService}.java`
- 修改：`src/main/java/com/jiaoyi/bid/BidService.java`
- 修改：`src/main/java/com/jiaoyi/config/SecurityConfig.java`（放行 `POST /api/finance/callbacks/**`，其余资金接口仍需登录）
- 测试：`src/test/java/com/jiaoyi/finance/FinanceSignatureTest.java`
- 测试：`src/test/java/com/jiaoyi/finance/FinanceBondIntegrationTest.java`

- [ ] **步骤 1：编写失败的测试**
  - `FinanceSignatureTest`：固定 `secret/timestamp/channel/eventId/body` 的期望 HMAC hex；篡改 body、签名或 eventId 验证失败；相同输入稳定。
  - `FinanceBondIntegrationTest.requiresActiveBondOnlyForNewBidWritesAndKeepsIdempotentReplay`：
    1. 用草稿 `bidBondCents = 50000` 创建并发布，金额与要求不等由服务忽略/覆盖为标段要求；
    2. 无担保 `POST /api/lots/{id}/bids` → 409 `BOND_REQUIRED`；
    3. 供应商 A `POST /api/lots/{id}/bonds` `{bondType:"CASH"}` → 201 `PENDING`，响应含本次 `ACTIVATE` 订单号；
    4. 未激活仍不能投标；用有效 HMAC 调用 `POST /api/finance/callbacks/PAY` 发送 `ORDER_SUCCEEDED` → 200，双方状态 `SUCCEEDED/ACTIVE`；
    5. 新投标成功；同 `Idempotency-Key` 同信封重放返回原回执；担保后来 `RELEASED` 后再次重放仍返回原回执，不要求担保；
    6. 同一事件同一原文字节再次回调 → 200 且 `duplicate=true`，`BID_BOND_ACTIVATED` 审计数仍为 1、订单/担保无二次迁移；同一事件 ID 换 body 但重算有效签名 → 409 `CALLBACK_EVENT_CONFLICT`。
  - `FinanceBondIntegrationTest.tamperedOrStaleNewCallbackIsRejectedWithoutMutation`：签名错误 → 401；新事件时间戳超 300 秒 → 400；担保/订单/回调/审计均不变。
  - `FinanceBondIntegrationTest.guaranteeMustCoverDeadlineAndFailedActivationCannotBid`：`validUntil <= bidDeadline` → 400 `GUARANTEE_EXPIRED`；有效保函进入 `PENDING → ACTIVE`；另建标段对激活回调 `ORDER_FAILED` 后担保 `FAILED`，投标 409。
  - `FinanceBondIntegrationTest.successfulActivationCannotBeReversedByLateFailureEvent`：激活后发不同事件 ID 的 `ORDER_FAILED` → 200 `IGNORED`，状态仍 ACTIVE/SUCCEEDED，事件响应被保存；随后同事件重放返回保存的相同响应。
- [ ] **步骤 2：运行测试验证失败**

  运行：`mvn -q -Dtest=FinanceSignatureTest,FinanceBondIntegrationTest test`  
  预期：FAIL/编译失败（类与接口尚未实现）。

- [ ] **步骤 3：实现最小实现**
  - `ProjectService` 校验/冻结 `evaluationRule`（缺省 `LOWEST_PRICE_V1`，允许 `LOWEST_PRICE_V1|EXPERT_SCORE_V1`）与 `bidBondCents`（缺省 0，`0 <= x <= maxPriceCents`）；创建/更新草稿同时写 `lot_extension`，旧标段无扩展行视为 0。
  - `LotExtensionRepository` 用 `LotExtensionMapper`；`FinanceRepository` 统一提供 bond/order/callback 的插入、查询、`FOR UPDATE` 与条件更新；所有写操作在交付事务内。
  - `BondType`：`CASH→PAY`、`GUARANTEE→BANK`。`FinanceService.apply(lotId, actor, bondType, validUntil)`：仅本组织 `SUPPLIER`、`PUBLISHED` 且 `now<deadline`、要求金额>0、尚无担保；生成 `BD-`/`FO-` 前缀单号，写 `finance_bond(PENDING)`、`finance_order(ACTIVATE,PENDING)` 和 `BID_BOND_CREATED` 审计。`listBonds(lotId, actor)` 按权限过滤。
  - `FinanceSignature.verify` 用 `HmacSHA256`、十六进制小写、`MessageDigest.isEqual`；`FinanceCallbackService` 严格按规格顺序：验签 → 查事件（已知同哈希返回保存响应、不查时间窗）→ 新事件校验时间窗 → 锁订单/担保 → 校验金额 → 迁移或保存 `IGNORED/REJECTED` → 保存响应。新事件时间戳为 `TimeSource.now().epochSecond` 的 ±300 秒。
  - `BidService.submit` 仅在既有幂等回执查无命中之后、准备插入新版本之前，检查 `LotExtension.bidBondCents`；要求 >0 时 `FinanceRepository` 返回 `ACTIVE` 且 `validUntil == null || now.isBefore(validUntil)` 的担保，否则 409 `BOND_REQUIRED`/`BOND_EXPIRED`。不得改变既有回执分支。
  - `FinanceController`：`POST /api/lots/{lotId}/bonds`（供应商）、`GET /api/lots/{lotId}/bonds`（同标段可见角色）、`POST /api/finance/callbacks/{channel}`（公开验签）；回调直接返回保存的原始状态码/JSON 字符串。
- [ ] **步骤 4：运行测试验证通过**

  运行：`mvn -q -Dtest=FinanceSignatureTest,FinanceBondIntegrationTest,TenderingFlowIntegrationTest,BidDeadlineIntegrationTest,ConcurrencyIntegrationTest test`  
  预期：PASS。

- [ ] **步骤 5：Commit**

  提交：`feat: 实现投标担保申请、验签幂等回调与投标门`

---

### 任务 3：担保结算补偿、没收/退还与监管对账

**文件：**
- 创建：`src/main/java/com/jiaoyi/persistence/entity/ReconciliationBatchEntity.java`、`mapper/ReconciliationBatchMapper.java`
- 创建：`src/main/java/com/jiaoyi/finance/{FinanceSettlementService,FinanceReconciliationService,ReconciliationBatch,ReconciliationLine,ReconciliationItem}.java`
- 修改：`src/main/java/com/jiaoyi/finance/{FinanceRepository,FinanceService,FinanceCallbackService}.java`
- 修改：`src/main/java/com/jiaoyi/lifecycle/{LotActionService,LifecycleWorker}.java`
- 修改：`src/main/java/com/jiaoyi/archive/ArchiveService.java`
- 修改：`src/main/java/com/jiaoyi/audit/AuditService.java`（新增通用 `appendEntity(String entityType,long entityId,Actor,String action,Map)`，旧 `append(lotId,...)` 仍写 `TENDER_LOT`）
- 修改：`src/main/java/com/jiaoyi/web/FinanceController.java`
- 测试：`src/test/java/com/jiaoyi/finance/FinanceSettlementIntegrationTest.java`
- 测试：`src/test/java/com/jiaoyi/finance/FinanceReconciliationIntegrationTest.java`

- [ ] **步骤 1：编写失败的测试**
  - `FinanceSettlementIntegrationTest.awardReleasesLosersAndArchiveReleasesWinnerOnlyAfterForfeitWindow`：供应商 A、B 均激活现金担保并投标，A 低价；到点走完评审/公示并定标 → 仅 B 自动生成 `REFUND PENDING` 订单，A 仍 `ACTIVE`；B 退款成功回调后 `RELEASED`；A 在 `AWARDED` 时由采购人 `POST /api/lots/{id}/bonds/{bondId}/forfeit` 生成 `FORFEIT PENDING`；回调成功 → `FORFEITED`；归档不生成第二笔订单；重放/失败回调不重复。
  - `FinanceSettlementIntegrationTest.archiveWithoutForfeitReleasesWinnerAndCompensationRetriesFailedSettlement`：中标人未没收直接归档 → 生成 `RELEASE/REFUND`；先让一个结算回调返回 `ORDER_FAILED` 使订单 `FAILED`、担保 `ACTIVE`；调用 `FinanceSettlementService.settleTerminalLots()`（或 worker tick）后生成新 `PENDING` 单，且数据库仍只有一笔 `PENDING`；并发触发两次只生成一笔。
  - `FinanceSettlementIntegrationTest.archiveAfterActivationCallbackStillSettles`：归档后到达的激活成功回调使担保 `ACTIVE`，补偿 worker 再生成应退/解除单。
  - `FinanceReconciliationIntegrationTest.classifiesFiveOutcomesAndRejectsDuplicateStatementLines`：构造订单/担保；监管 POST 对账，5 行分别为匹配、金额不符、状态不符、仅内部、仅外部；断言 `MATCHED` 等计数与明细、`diffCount=3`；重复 `orderNo` 整批 400 且不建批次；非监管 403；`GET` 回读批次一致。
  - `FinanceReconciliationIntegrationTest.amountMismatchTakesPriorityOverStatusMismatch`。
- [ ] **步骤 2：运行测试验证失败**

  运行：`mvn -q -Dtest=FinanceSettlementIntegrationTest,FinanceReconciliationIntegrationTest test`  
  预期：FAIL/编译失败。

- [ ] **步骤 3：实现最小实现**
  - `FinanceSettlementService`：
    - `requestAwardSettlements(lotId, now, actor)` 为 `ACTIVE` 且非中标人的担保创建 `REFUND/RELEASE PENDING`；
    - `requestArchiveSettlements(lotId, now, actor)` 为剩余 `ACTIVE` 创建同类订单，但若该担保有 `FORFEIT PENDING` 则跳过；
    - `requestForfeit(lotId, bondId, actor)` 仅采购人本人组织、`AWARDED`、该担保属于中标人且 `ACTIVE`；创建 `FORFEIT PENDING`；
    - `requestTerminationSettlements(lotId, now, actor)` 为所有 `ACTIVE` 创建退还/解除（任务 4 的 terminate 调用）；
    - `settleTerminalLots()` 扫 `AWARDED`（仅未中标）、`ARCHIVED`/`FAILED`（全部）的 `ACTIVE` 担保，无 `PENDING` 结算单则创建；`FAILED` 的旧结算单可被新单替代；唯一索引冲突按已存在处理；
    - 所有创建订单都 lock 担保行、审计 `BOND_SETTLEMENT_REQUESTED`（details 含 bondId/orderNo/purpose/reason）。
  - `FinanceCallbackService` 结算成功：`REFUND/RELEASE → RELEASED`，`FORFEIT → FORFEITED`；失败只使订单 `FAILED`，担保保持 `ACTIVE`；审计 `BOND_RELEASED`/`BOND_FORFEITED`。
  - `LotActionService.award` 在 `markAwarded`/`LOT_AWARDED` 审计后同事务调用 `requestAwardSettlements`。`ArchiveService.archive` 在 `lockHeadForCurrentTransaction()` 之前调用 `requestArchiveSettlements`，并把资金订单/担保纳入快照；归档后仍允许回调。
  - `LifecycleWorker.runDueWork` 末尾调用 `settleTerminalLots()`，异常计入 `failed`，不改变 `TickSummary` 的既有 4 字段形态。
  - `FinanceReconciliationService.reconcile(actor, req)` 校验 `SUPERVISOR`/渠道/订单号唯一/状态枚举/金额非负；批量查询内部订单（渠道 + `createdAt <= asOf`），按规格金额优先分类，保存 `ReconciliationBatch` + 明细 JSON + `RECONCILIATION_COMPLETED`（general audit entity）；`find(id)` 只对监管。
  - `FinanceController` 增加 `POST /api/lots/{lotId}/bonds/{bondId}/forfeit`、`POST/GET /api/finance/reconciliations[/{id}]`。
- [ ] **步骤 4：运行测试验证通过**

  运行：`mvn -q -Dtest=FinanceBondIntegrationTest,FinanceSettlementIntegrationTest,FinanceReconciliationIntegrationTest,TenderingFlowIntegrationTest,EdgeCasesIntegrationTest test`  
  预期：PASS。

- [ ] **步骤 5：Commit**

  提交：`feat: 实现担保结算补偿与监管对账`

---

### 任务 4：公告、异议投诉与定标门

**文件：**
- 创建：`src/main/java/com/jiaoyi/persistence/entity/{AnnouncementEntity,ObjectionCaseEntity}.java` 与对应 Mapper
- 创建：`src/main/java/com/jiaoyi/announcement/{Announcement,AnnouncementRepository,AnnouncementService}.java`
- 创建：`src/main/java/com/jiaoyi/objection/{ObjectionCase,ObjectionRepository,ObjectionService}.java`
- 创建：`src/main/java/com/jiaoyi/web/{AnnouncementController,ObjectionController}.java`
- 修改：`src/main/java/com/jiaoyi/lifecycle/{PublicityService,LotActionService}.java`
- 修改：`src/main/java/com/jiaoyi/lot/LotRepository.java`
- 修改：`src/main/java/com/jiaoyi/web/{ApiDtos,LotQueryService,LotController}.java`
- 修改：`src/main/java/com/jiaoyi/config/SecurityConfig.java`（放行 `GET /api/public/announcements/**`）
- 测试：`src/test/java/com/jiaoyi/objection/ObjectionAwardGateIntegrationTest.java`
- 测试：`src/test/java/com/jiaoyi/announcement/AnnouncementIntegrationTest.java`

- [ ] **步骤 1：编写失败的测试**
  - `ObjectionAwardGateIntegrationTest.openCaseBlocksAwardAndRejectedDecisionUnblocks`：到 `PUBLICITY` 且时钟过 `publicityEndAt` 前可定标；供应商 A 提交 `OBJECTION` 后 `detail.lot.awardable=false`、`blockingCaseCount=1`；`POST award` → 409 `AWARD_BLOCKED_BY_OBJECTION`；采购人 `decision=REJECTED` 后 award 成功。
  - `...upheldCaseRequiresTerminateAndTerminationSettlesBonds`：供应商 A 提交投诉，采购人不能处理（403）、监管可决定；`UPHELD` 后仍不能定标；只有采购人 `POST /api/lots/{id}/terminate` `{reason}` 后状态 `FAILED`、审计有 `LOT_TERMINATED`，担保产生 `REFUND/RELEASE PENDING` 且随后可归档。
  - `...onlyBidderDuringPublicityCanFileAndOnlyProperRoleCanDecide`：未投标供应商 B 提交 → 403/409；公示期结束后提交 → 409；采购人处理投诉 → 403；非本项目采购人处理异议 → 403；重复决定已决案件 → 409。
  - `AnnouncementIntegrationTest`：公示开始后匿名 `GET /api/public/announcements` 能看到候选人公告且无需登录；定标后出现中标结果公告；DRAFT/PUBLISHED 不生成公告；正文不包含密文/wrappedKey/价格（公示前）等；同标段同类型不会重复生成。
- [ ] **步骤 2：运行测试验证失败**

  运行：`mvn -q -Dtest=ObjectionAwardGateIntegrationTest,AnnouncementIntegrationTest test`  
  预期：FAIL/编译失败。

- [ ] **步骤 3：实现最小实现**
  - `AnnouncementService`：`announceCandidate(lot, end, now)`、`announceAward(lot, now)` 插入标题/正文快照并审计 `ANNOUNCEMENT_PUBLISHED`；`PublicityService.startPublicity` 在成功迁移后调用候选人公告；`LotActionService.award` 调用中标结果公告；查询只返回公开 DTO。
  - `ObjectionService`：
    - `file(lotId, actor, type, title, content)`：先锁标段（`FOR UPDATE`），仅 `SUPPLIER`、`PUBLICITY`、`now<publicityEndAt`、本供应商有投标，插 `OPEN` 案件 + 审计 `OBJECTION_FILED`/`COMPLAINT_FILED`。
    - `decide(caseId, actor, decision, note)`：先查案件得 lotId → 锁标段 → 锁案件；仅 `OPEN` 可决；`OBJECTION` 仅本项目采购人，`COMPLAINT` 仅 `SUPERVISOR`；条件更新 `status/decidedBy/decidedAt/decisionNote`；审计 `OBJECTION_DECIDED`/`COMPLAINT_DECIDED`（含 decision）。
    - `list(lotId, actor)`：监管和本项目采购人看全部，供应商仅看本组织，其他 403。
    - `blockingCount(lotId)` 统计 `status IN ('OPEN','UPHELD')`。
  - 定标门：`LotActionService.award` 在公示期检查后查询 `blockingCount`，>0 → 409 `AWARD_BLOCKED_BY_OBJECTION`；`LotQueryService.awardable` 同时要求 `blockingCount==0`；`LotInfo` 增加 `blockingCaseCount`。
  - `LotRepository.markTerminatedFromPublicity(id, now, reason)` 条件 `PUBLICITY→FAILED`，审计 `LOT_TERMINATED`，并同事务调用 `FinanceSettlementService.requestTerminationSettlements`；`POST /api/lots/{id}/terminate` 要求存在 `UPHELD` 案件、仅本项目采购人。
  - 所有新接口加入 `ObjectionController`/`AnnouncementController`，公开公告路径加入 SecurityConfig permitAll。
- [ ] **步骤 4：运行测试验证通过**

  运行：`mvn -q -Dtest=ObjectionAwardGateIntegrationTest,AnnouncementIntegrationTest,FinanceSettlementIntegrationTest,TenderingFlowIntegrationTest test`  
  预期：PASS。

- [ ] **步骤 5：Commit**

  提交：`feat: 实现公告异议与定标阻断闭环`

---

### 任务 5：专家独立评分与复核

**文件：**
- 创建：`src/main/java/com/jiaoyi/persistence/entity/{ExpertReviewEntity,ExpertScoreEntity}.java` 与对应 Mapper
- 创建：`src/main/java/com/jiaoyi/expert/{ExpertReview,ExpertScore,ExpertReviewRepository,ExpertScoreRanker,ExpertReviewService,ExpertReviewView}.java`
- 创建：`src/main/java/com/jiaoyi/web/ExpertController.java`
- 修改：`src/main/java/com/jiaoyi/lot/{LotExtension,LotExtensionRepository,LotRepository}.java`
- 修改：`src/main/java/com/jiaoyi/project/{ProjectService}.java`、`src/main/java/com/jiaoyi/auth/UserRepository.java`
- 修改：`src/main/java/com/jiaoyi/lifecycle/LifecycleWorker.java`
- 测试：`src/test/java/com/jiaoyi/expert/ExpertScoreRankerTest.java`
- 测试：`src/test/java/com/jiaoyi/expert/ExpertReviewIntegrationTest.java`

- [ ] **步骤 1：编写失败的测试**
  - `ExpertScoreRankerTest`：总分降序；同总分报价低者先；同价按 `submittedAt` 早者先；再按 `bidId` 小者先；无有效投标返回空。
  - `ExpertReviewIntegrationTest`（用 `IntegrationTestBase` 的 expert1..3/reviewer）：
    1. 草稿 `evaluationRule:"EXPERT_SCORE_V1"`，`GET /api/expert-users` 返回 4 个启用专家；未配置面板发布 → 409 `EXPERT_PANEL_REQUIRED`；`PUT /api/lots/{id}/expert-panel` 配 3 评分 + 1 复核后发布成功；非 DRAFT 修改面板 → 409。
    2. 两/三个供应商投标，到点 worker tick：`OPENED → EXPERT_REVIEW`，重复 tick 只生成一轮 `PENDING`；`EXPERT_REVIEW` 时详情不披露评审结果；`GET /api/lots/{id}/expert-review` 为 expert1 返回有效投标列表且 `allScores=null`。
    3. expert1 提交全部有效投标的 `{roundNo:1,scores}` → 200；expert2 查询看不到 expert1 分值；expert1 再次提交 → 409 `EXPERT_ALREADY_SCORED`；评分越界/缺项/多项/对无效投标评分 → 400/409；未分配专家/采购人 → 403。
    4. 只 1 或 2 个专家提交时 reviewer 查询 `allScores=null`，confirm → 409 `EXPERT_REVIEW_NOT_READY`；3 人提交后状态 `READY`，reviewer 可看到 3 人全部分值，可 `POST .../1/return` `{reason}`：返回 `roundNo=2, PENDING`，旧轮 `expert_score` 仍存在；新轮专家必须重新评分且不能拿旧分确认；普通评分专家查询仍 `allScores=null`。
    5. 第 2 轮 3 人提交后 reviewer `POST .../confirm` `{roundNo:2}` → 200，`lot.status=EVALUATED`，`evaluationResults` 按总分/价格/提交时间/bidId 产生排名，`candidateBidId` 为第一名；再次 confirm → 409 且审计/评审结果不增加；审计 `EXPERT_SCORES_SUBMITTED` 的 details 不含原始 score 数值。
  - `ExpertReviewIntegrationTest.nonExpertRuleStillUsesExistingLowestPricePath`：缺省/最低价标段仍由原 `EvaluationService` 走到 `EVALUATED`。
- [ ] **步骤 2：运行测试验证失败**

  运行：`mvn -q -Dtest=ExpertScoreRankerTest,ExpertReviewIntegrationTest test`  
  预期：FAIL/编译失败。

- [ ] **步骤 3：实现最小实现**
  - `ProjectService.publish`：若 `evaluationRule == EXPERT_SCORE_V1`，校验扩展中 reviewer 和恰好 3 个不同专家均为启用 `EXPERT` 用户，否则 409 `EXPERT_PANEL_REQUIRED`。`PUT /api/lots/{id}/expert-panel` 及 `GET /api/expert-users` 按规格实现；`UserRepository.findEnabledByRole(Role)`。
  - `ExpertReviewService.startReview(lotId)`：锁标段，`OPENED` + 专家规则；计算有效开标记录（解密成功、价格非空且 `0<price<=max`）；无有效 → `markFailedFromExpert` 或原 `markFailed` 从 OPENED 流标并审计 `LOT_FAILED`；有有效 → `markExpertReview`（条件 `OPENED→EXPERT_REVIEW`），插第一轮 `expert_review(PENDING)` + `EXPERT_REVIEW_STARTED`。唯一索引冲突不再二次插入。
  - `LifecycleWorker`：`OPENED` 按规则路由；专家规则调用 `startReview`，`TickSummary` 新增可选计数字段（保留原 4 参构造器，旧测试预期不变）；`EXPERT_REVIEW` 不自动推进，等待 expert 操作。
  - `ExpertReviewService` 命令/查询按规格接口实现：
    - `getReview(lotId, actor, roundNo)`：权限与 `allScores/myScores` 可见性严格按规格；当前活动轮次从 `expert_review` 唯一活动记录查。
    - `submitScores(lotId, actor, roundNo, scores)`：锁标段 `FOR UPDATE`；要求 `EXPERT_REVIEW`、当前活动 `PENDING`、actor 是面板评分人、`roundNo` 等于活动轮；校验 3 个评分专家均存在/启用（启动时已校验）；要求 scores 恰好覆盖全部有效 bidId 且 `0..100` 整数；重复提交（同轮同专家已有记录）→ 409；插 `expert_score`，若 3 人齐全则条件更新 review `PENDING→READY` + `EXPERT_REVIEW_READY`；`EXPERT_SCORES_SUBMITTED` 只记录 round/expert/bidCount。
    - `returnForRescore(lotId, actor, roundNo, reason)`：锁标段，当前活动 `READY` 且 actor=复核人；条件更新该轮 `READY→RETURNED`；插 `roundNo+1 PENDING`（唯一索引保证活动轮次唯一）；审计 `EXPERT_REVIEW_RETURNED`（含原因）。
    - `confirm(lotId, actor, roundNo)`：锁标段，活动 `READY` 且 actor=复核人；读取有效投标、每项总分/3 人评分齐全；`ExpertScoreRanker` 排序；写 `evaluation_result`（有效者 VALID + reason 含总分和均价/无效者原因）、`BidRepository.markEvaluated`；活动 review `READY→CONFIRMED`；`LotRepository.markEvaluatedFromExpert` `EXPERT_REVIEW→EVALUATED`；审计 `EXPERT_REVIEW_CONFIRMED`（排名/总分汇总）+ `LOT_EVALUATED`；无有效投标写 `LOT_FAILED`。所有重试由条件更新和状态检查幂等拒绝。
  - `ExpertController` 暴露规格五个接口；`@PreAuthorize` 加服务内角色校验。
- [ ] **步骤 4：运行测试验证通过**

  运行：`mvn -q -Dtest=ExpertScoreRankerTest,ExpertReviewIntegrationTest,TenderingFlowIntegrationTest,ConcurrencyIntegrationTest test`  
  预期：PASS。

- [ ] **步骤 5：Commit**

  提交：`feat: 实现专家独立评分、复核退回与排名定标`

---

### 任务 6：监管查询、总览、CSV 导出与归档快照

**文件：**
- 创建：`src/main/java/com/jiaoyi/supervision/{CsvWriter,SupervisionQueryService,SupervisionLotView,SupervisionSummary}.java`
- 创建：`src/main/java/com/jiaoyi/web/SupervisionController.java`
- 修改：`src/main/java/com/jiaoyi/archive/ArchiveService.java`
- 测试：`src/test/java/com/jiaoyi/supervision/CsvWriterTest.java`
- 测试：`src/test/java/com/jiaoyi/supervision/SupervisionIntegrationTest.java`
- 修改：`src/test/java/com/jiaoyi/persistence/MyBatisPlusPersistenceTest.java`（把新 Mapper 加入 `BaseMapper` 清单/数量断言）

- [ ] **步骤 1：编写失败的测试**
  - `CsvWriterTest`：逗号、双引号、CR/LF 正确加引号/双写；`=1+1`、`+1`、`-1`、`@x`、制表符/回车开头前置 `'`；null 为空；输出以 `\uFEFF` 开头，行分隔 `\r\n`。
  - `SupervisionIntegrationTest`：
    1. 非监管调 `/api/supervision/summary`、`/api/supervision/lots`、导出、对账历史 → 403；匿名 → 401。
    2. 造 3 个不同状态标段（含一个带 `bidBondCents`、公告/异议/专家进度数据），`GET /summary` 返回计数字段；`GET /lots?status=PUBLICITY&keyword=...&from=...&to=...&page=0&size=2` 只含匹配项且分页元数据正确；`size>100` 限制为 100 或 400。
    3. `GET /lots/export.csv` 返回 200、`Content-Type` 含 `text/csv`、`Content-Disposition` 含附件；正文以 UTF-8 BOM 开头，包含项目/标段/采购人/状态/保证金/阻断数/中标信息表头；项目名含 `=SUM(1,1),"x"` 时导出以 `'` 中和公式并双写引号。
    4. `GET /audit/export.csv` 包含表头与至少一条真实审计（可匹配 `PROJECT_CREATED`），并保留双引号/换行安全。
  - 扩展 `TenderingFlowIntegrationTest` 或新测试：归档快照 `schemaVersion == "2"`，包含 `bonds/orders/announcements/objections/expertReviews/expertScores` 字段（允许空数组），摘要仍与 `archive.snapshotSha256` 一致。
- [ ] **步骤 2：运行测试验证失败**

  运行：`mvn -q -Dtest=CsvWriterTest,SupervisionIntegrationTest test`  
  预期：FAIL/编译失败。

- [ ] **步骤 3：实现最小实现**
  - `CsvWriter`：静态 `bom()`、`row(Object... cells)`、`escape(String)`；导出统一 `\uFEFF` + `\r\n`，所有字符串安全防护。
  - `SupervisionQueryService`：以 `LotRepository.findAll()`/项目/组织/新仓储为基础过滤（status/keyword/from/to），按创建时间/ID 稳定排序并分页；`summary` 汇总标段状态计数、最高限价合计、ACTIVE 担保数量/金额、OPEN/UPHELD 案件数、READY 专家复核数；`exportLotsCsv(filters)` 返回安全 CSV；`exportAuditCsv()` 通过 `AuditRepository.findAllOrdered()` 导出。`SupervisionController` 仅 `@PreAuthorize("hasRole('SUPERVISOR')")`，CSV 返回 `byte[]`/`String` 与正确响应头。
  - `ArchiveService` 快照版本改 `2`，增加 `announcements`、`financeBonds`、`financeOrders`、`objectionCases`、`expertReviews`、`expertScores`，仍先锁审计链头生成快照与摘要；更新已有归档测试对新快照字段的断言。
  - 更新 `MyBatisPlusPersistenceTest` 的 Mapper 清单覆盖所有新 Mapper；对生产新类做无 `JdbcTemplate` 断言。
- [ ] **步骤 4：运行测试验证通过**

  运行：`mvn -q -Dtest=CsvWriterTest,SupervisionIntegrationTest,MyBatisPlusPersistenceTest,TenderingFlowIntegrationTest test`  
  预期：PASS。

- [ ] **步骤 5：Commit**

  提交：`feat: 实现监管查询统计、CSV 导出与归档快照扩展`

---

### 任务 7：SPA 关键入口、演示脚本与文档

**文件：**
- 修改：`src/main/resources/static/index.html`
- 修改：`src/main/resources/static/app.js`
- 修改：`src/main/resources/static/styles.css`
- 修改：`README.md`
- 创建：`scripts/finance-callback.mjs`
- 修改：`src/test/java/com/jiaoyi/WebSurfaceIntegrationTest.java`

- [ ] **步骤 1：编写失败的测试**
  - 在 `WebSurfaceIntegrationTest` 增加断言：`index.html` 包含专家演示账号按钮（`expert1`、`expert_reviewer`）、监管筛选区、新草稿字段 `draft-evaluation-rule`/`draft-bond`；`app.js` 引用 `/api/public/announcements`、`/api/supervision/lots`、`/api/lots/` 专家/担保路径；`scripts/finance-callback.mjs` 存在。
- [ ] **步骤 2：运行测试验证失败**

  运行：`mvn -q -Dtest=WebSurfaceIntegrationTest test`  
  预期：FAIL（缺少新的静态元素/脚本引用）。

- [ ] **步骤 3：实现最小界面**
  - 更新 `STATUS_LABELS/ROLE_LABELS/ACTION_LABELS/FLOW`：`EXPERT_REVIEW`、`EXPERT`、担保/公告/异议/专家/监管动作中文标签。
  - 登录页加入 `expert1..expert3`、`expert_reviewer` 按钮；草稿表单增加 `evaluationRule` 下拉、投标担保金额（元，可为空/0）、专家面板选择（3 名评分 checkbox + 复核人 select，加载 `/api/expert-users`）；草稿保存/编辑加载这些字段，并在专家规则时调用 `PUT expert-panel`。
  - 详情页：
    - 采购人：显示阻断案件数、`awardable` 与阻断提示；有 `UPHELD` 时可填原因终止采购；异议列表可处理 `REJECTED/UPHELD`；可发没收/查看担保列表。
    - 供应商：按 `lot.bidBondCents` 显示担保要求和本组织担保/订单；提交 `CASH/GUARANTEE`（保函填到期）；未 ACTIVE 时禁用/提示投标提交；公示期提交异议/投诉表单；公告列表可读。
    - 专家/复核人：进入 `EXPERT_REVIEW` 标段后加载 `/expert-review`，评分专家提交 0–100 评分，复核人 `READY` 时可确认或填原因退回；不在评审任务时显示普通只读详情。
    - 监管：列表页显示总览卡片、状态/关键词/起止时间筛选、分页、导出标段 CSV/导出审计 CSV、对账批次导入（JSON 文本域/文件读取）与最新结果；仍可在详情看审计链与时间线。导出用 `fetch` 带 Basic 头取 blob 下载。
    - 轮询不得覆盖用户正在填写的评分/异议输入；沿用 `detailRequestSeq` 防旧响应覆盖。
  - 加必要 CSS；保持无外部 CDN，HTML 继续使用 `esc()` 转义动态文本。
  - `scripts/finance-callback.mjs`：读取 `JIAOYI_FINANCE_CALLBACK_SECRET`（默认本地演示值）与命令行 `channel eventId orderNo eventType` 等，生成与后端一致的 HMAC 签名并 `fetch` 回调，打印响应。
  - README：更新标题/当前交付、数据库执行 V002、演示账号（专家 4 个）、API 表、二期主线与演示步骤、测试总数、已知边界（演示级通道/评分规则）。不要提交真实密钥；说明默认值仅供本地演示。
- [ ] **步骤 4：运行测试验证通过**

  运行：`mvn -q -Dtest=WebSurfaceIntegrationTest test`  
  预期：PASS；同时用 `node --check scripts/finance-callback.mjs` 验证脚本语法。

- [ ] **步骤 5：Commit**

  提交：`feat: 补齐第二阶段 SPA 入口与使用文档`

---

## 最终验证与审查

- [ ] 运行完整套件：`mvn test`，确认全部测试 0 failures/errors/skipped，记录实际计数写入 README。
- [ ] 运行打包：`mvn -q -DskipTests package`，确认退出码 0 并产出 jar。
- [ ] 启动应用做一次真实回调/页面静态资源冒烟（如果环境允许），确认 V002 在演示库可执行或说明需 DBA 执行。
- [ ] 检查工作树只包含本计划文件与改动；请求全新审查者对分支 diff 做代码审查，重点逐条核对上面的「审查重点」。
- [ ] Critical/Important 发现以失败测试→修复→全套件绿处理；Minor 记录并在最终回复列出。最后提交并完成。
