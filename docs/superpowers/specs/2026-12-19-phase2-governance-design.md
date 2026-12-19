# 第二阶段：资金担保、公告异议、专家评审与监管查询设计

日期：2026-12-19  
状态：已获用户确认，可进入实现  
基线：第一阶段 32 个真实 MySQL 测试通过，MyBatis-Plus 数据访问迁移已提交。

## 1. 意图与成功标准

在不破坏第一阶段“密封投标 → 最低价自动评审 → 公示 → 定标 → 归档”主线的前提下，补齐公共资源交易中最基本的风控与监督闭环：

1. 供应商必须先获得与标段要求等额的投标担保（现金保证金或银行保函）才能投标；担保与退款/没收必须有可验签、可幂等重放的通道回调；监管可以拿通道对账单核对内部记录。
2. 候选人公示和中标结果必须有正式公告；公示期内的异议、投诉不能只停留在“留言板”，而要真实改变定标门的判定。
3. 除最低价法外，支持冻结在标段上的专家评分规则：专家独立评分，独立复核人可以确认或退回，评分过程不能互相窥视。
4. 监管可以组合查询、查看总览并导出标段台账与审计日志；导出不能成为新的安全问题。

验收以真实 MySQL 集成测试、并发测试和实际构建结果为准，不用手工点击或截图替代自动化验证。

## 2. 范围

### 本阶段包含

- 每标段可选的投标担保金额，供应商选择现金保证金或银行保函；状态机、支付/开立/退款/解除/没收订单与回调。
- HMAC-SHA256 回调验签、时间窗、事件唯一约束、重复事件幂等、同一事件不同原文冲突、跨订单状态保护。
- 导入通道对账单并持久化对账批次与逐笔差异分类。
- 候选人公示公告、中标结果公告与公开查询。
- 公示期异议和投诉的提交、处理、成立/驳回，以及未决/成立案件对定标门的行锁内阻断。
- 可选评审规则 `EXPERT_SCORE_V1`：采购人选择 3 名独立评分专家和 1 名不参与评分的复核专家；独立评分、复核确认、退回重评、汇总排名。
- 监管专属分页查询、总览统计，标段台账/审计日志 CSV 导出。
- 上述能力的 MyBatis-Plus 持久化、V002 纯 SQL、SPA 关键入口、文档与自动化测试。

### 本阶段明确不包含

- 真实银行/支付机构网络、真实保函文本或电子签章、资金存管账户与会计总账。
- 自动退还利息、跨标段保证金池、保函真伪外部核验。
- 中标后合同签订、履约担保、供应商诚信库与黑名单。
- 异议投诉的线下调查、证人材料、附件上传和行政复议。
- 评分细则配置引擎；本阶段的专家评分只有“对每个有效投标一个 0–100 整数总分”，不引入多维度加权。
- 规则引擎、多地区复制、附件对象存储。

## 3. 约束与核心不变量

- 金额一律整数“分”`BIGINT`；时间一律 UTC `Instant`/`DATETIME(3)`，业务判断只使用 `TimeSource`。
- 新代码沿用 MyBatis-Plus；生产组件不直接使用 `JdbcTemplate`。新增 `V002__phase2.sql`，只做 `CREATE TABLE IF NOT EXISTS`，不改动 V001 表结构，以便已有数据库可重复执行。测试 profile 按顺序执行 V001、V002。
- 同一标段的担保唯一（`lot_id + supplier_org_id`）；一笔担保同一时刻最多一个待完成结算订单。
- 投标要求担保时，只对“没有既有成功幂等回执、准备新写入版本”的请求检查担保：先按原逻辑查 `(supplier_org_id, idempotency_key)`，相同指纹直接返回原回执，不受之后担保已退还/过期影响；通过后才要求担保 `ACTIVE` 且未过期。检查发生在标段共享锁、投标行锁之后。担保查询与开标/评标解耦。
- 定标事务先锁标段行，再在同一事务中检查公示期和阻断案件；案件提交/处理也先锁标段行。并发下要么定标先提交而案件提交被拒，要么案件使定标看到阻断。
- 专家评分提交、复核确认和退回均在标段行锁下串行化；评分按轮次只追加。当前轮次任何评分专家都不能看到其他专家评分。
- 回调先验签再读写业务数据。签名使用常量时间比较；原文哈希覆盖实际收到的原始字节；同一渠道同一事件 ID 的已知原文重放返回首次保存的 HTTP 状态与业务结果（`duplicate` 标志置为 `true`，其余字段与首次响应一致），不再检查时间窗、不重复状态迁移、不重复写审计；新事件才要求时间戳在 300 秒内。
- 所有写动作在同一事务中修改业务记录并追加审计；业务回滚时回调事件记录和审计一起回滚。
- 导出只对 `SUPERVISOR` 开放；CSV 对引号、逗号、换行和 Excel 公式前缀做防护，并输出 UTF-8 BOM。
- 所有新增/修改代码注释使用中文。

## 4. 实现方案与取舍

采用“模块化单体 + 新表扩展”的方案，在现有 Spring Boot 应用内新增 finance、expert、objection、announcement、supervision 能力，继续使用现有鉴权、审计链和数据库行锁。

考虑过但未采用的方案：

- 拆独立资金/专家服务：需要分布式事务、服务间回调与额外部署，超出当前单地区 MVP 的复杂度。
- 把专家评分做成最低价评审后的可选背书：评分不影响候选人，不能真正满足“独立评分/复核”，因此不采用。
- 只做对账查询不落库：无法留存监管核对痕迹，也不利于并发与审计，因此采用持久化批次快照。

### 4.1 资金与保函

标段扩展表 `lot_extension` 保存 `bid_bond_cents`，缺省 0（第一阶段行为不变）。发布后冻结。

担保类型与状态：

| 类型 | 说明 |
|---|---|
| `CASH` | 现金保证金，通道 `PAY`；须先完成收款才能生效 |
| `GUARANTEE` | 银行保函，通道 `BANK`；`valid_until` 必须晚于投标截止时间且投标时未过期 |

状态机：

```
申请成功 ── PENDING ──激活回调成功──> ACTIVE ──退款/解除成功──> RELEASED
                │                       └──没收/索赔成功────> FORFEITED
                └──激活失败回调──────> FAILED
```

- `POST /api/lots/{id}/bonds`（供应商）：只能在本标段投标期内、要求担保金额 > 0 且尚无担保时申请；金额只取标段要求，客户端不能指定金额。申请在同一事务里写入 `finance_bond(PENDING)`、`finance_order(ACTIVATE, PENDING)`、审计。
- `POST /api/finance/callbacks/{channel}`（公开，由签名认证）：渠道为 `PAY` 或 `BANK`。头：`X-Finance-Event-Id`、`X-Finance-Timestamp`（Unix 秒）、`X-Finance-Signature`（小写 hex）；签名原文为 `timestamp + "\n" + channel + "\n" + eventId + "\n" + rawBody`。正文：`{eventType:"ORDER_SUCCEEDED"|"ORDER_FAILED", orderNo, amountCents, externalTradeNo, occurredAt, failureReason?}`。
- 回调处理顺序固定为：验签（失败 401）→ 按 `(channel,event_id)` 查事件：已存在且原文哈希一致则返回保存的原始状态码/业务结果（`duplicate=true`，不再检查时间戳）；哈希不同 409；不存在则检查 `TimeSource` 与时间戳相差不超过 300 秒（失败 400）→ 事务内锁定并处理订单，保存事件结果、HTTP 状态码、响应体 JSON 后返回。验签通过的新事件遇到订单不存在/金额不符/状态冲突时也必须落一条确定结果并保存固定响应，不能回滚到“没有事件记录”。回调 URL 渠道必须等于订单渠道，否则保存 `REJECTED` 并返回 400。
- 金额必须等于订单金额，否则事件结果 `REJECTED`、HTTP 400。订单已终态或事件类型与已生效迁移不一致时保存 `IGNORED`、HTTP 200，并在响应中返回当前状态，避免渠道无限重试；只有真正迁移才写业务审计。
- 激活成功：订单 `PENDING→SUCCEEDED`，担保 `PENDING→ACTIVE`；激活失败：订单 `PENDING→FAILED`，担保 `PENDING→FAILED`。
- 结算终局规则：
  - `award()` 成功后：所有未中标且 `ACTIVE` 的担保立即创建 `REFUND`（现金）或 `RELEASE`（保函）订单。
  - 采购人仅可在 `AWARDED` 后、归档前对中标担保发起 `FORFEIT`；归档时若没收单仍 `PENDING` 则跳过退还，若没收已失败或无没收单则由归档/补偿创建退还或解除订单。归档后不再接受新的没收。
  - `archive()` 前：为剩余 `ACTIVE` 担保创建退还/解除订单（已有待处理没收单的中标担保除外）。`terminate()` 成功后：立即为所有 `ACTIVE` 担保创建退还/解除订单，不等归档。
  - 结算成功分别进入 `RELEASED` 或 `FORFEITED`；结算失败只把订单置 `FAILED`，担保保持 `ACTIVE`。`LifecycleWorker` 每轮调用 `FinanceSettlementService.settleTerminalLots()` 补偿：对 `AWARDED` 的非中标人、`ARCHIVED`/`FAILED` 的仍 `ACTIVE` 且无 `PENDING` 结算单的担保，幂等创建应退/应解除订单；已存在的 `FAILED` 结算单允许再次生成新单。补偿不受归档状态阻断。
- 结算动作先锁担保行，检查 `ACTIVE`；数据库用生成列唯一索引保证同一担保至多一笔 `PENDING` 订单，应用层检查用于返回清晰错误码。
- 对账：`POST /api/finance/reconciliations`（监管）提交 `{channel, asOf, lines:[{orderNo, amountCents, status, externalTradeNo, occurredAt}]}`。外部 `status` 取 `PENDING|SUCCEEDED|FAILED`；按 `orderNo` 唯一匹配，重复 `orderNo`、非法状态或负数金额直接 400 拒绝整批。`asOf` 只截取内部订单 `created_at <= asOf` 的范围，外部行按提交快照处理。两侧都有：金额不等优先 `AMOUNT_MISMATCH`，否则状态不等为 `STATUS_MISMATCH`，否则 `MATCHED`；仅内部 `INTERNAL_ONLY`，仅外部 `EXTERNAL_ONLY`。批次保存汇总与逐笔结果 JSON。`GET /api/finance/reconciliations/{id}` 返回同一批次。

### 4.2 公告与异议投诉

- 开始候选人公示时，同事务生成 `CANDIDATE_PUBLICITY` 公告；定标成功时生成 `AWARD_RESULT` 公告。每条公告保存标题、正文快照、发布时间和公示截止时间。
- `GET /api/public/announcements`、`GET /api/public/announcements/{id}` 无需登录，只返回公告视图，不泄露投标密文、其他供应商信息等非公开数据。
- `objection_case` 统一保存 `OBJECTION`（异议）与 `COMPLAINT`（投诉）：
  - 只有参与本标段投标的 `SUPPLIER` 可以在 `PUBLICITY` 且 `now < publicity_end_at` 提交；必须锁标段行后校验。
  - 异议只能由本项目采购人组织处理，投诉只能由 `SUPERVISOR` 处理。处理结果为 `REJECTED`（不成立）或 `UPHELD`（成立），决定后不可改。
- 定标门：`awardable` 与 `award()` 同时要求无 `OPEN` 或 `UPHELD` 案件。`REJECTED` 才解除阻断；`UPHELD` 继续阻断。
- 对有 `UPHELD` 案件的 `PUBLICITY` 标段，采购人可调用 `POST /api/lots/{id}/terminate` 终止采购进入 `FAILED`，同事务立即为所有 `ACTIVE` 担保创建退还/解除订单，再按原流程归档；不能直接定标。其他状态下禁止终止。
- 新标段状态迁移：`PUBLICITY → FAILED` 仅用于“成立案件后的终止采购”；审计事件 `LOT_TERMINATED`。

### 4.3 专家评审

- 新规则代码 `EXPERT_SCORE_V1`；创建/修改草稿时通过 `evaluationRule` 选择，缺省仍为 `LOWEST_PRICE_V1`。发布后冻结。
- `lot_extension` 同时保存 `expert_reviewer_user_id` 与逗号分隔的 3 个 `expert_scorer_ids`。`PUT /api/lots/{id}/expert-panel`（采购人、仅 DRAFT）设置；必须是 3 个互不相同且与复核人不同的启用状态 `EXPERT` 用户。发布专家规则标段前必须已通过校验。
- 新角色 `EXPERT`；演示与测试增加 `expert1..expert3` 与 `expert_reviewer`。
- 标段状态：`OPENED → EXPERT_REVIEW → EVALUATED`，或评审无有效投标时 `OPENED/EXPERT_REVIEW → FAILED`。最低价法仍为 `OPENED → EVALUATED/FAILED`。`LifecycleWorker` 对 `OPENED` 按 `evaluationRule` 分流：最低价调用原 `EvaluationService.evaluateLot`，专家法调用 `ExpertReviewService.startReview`；`EXPERT_REVIEW` 不是“评审结果可公开”状态，只有确认进入 `EVALUATED` 后评审结果/候选人可公开。
- 进入 `EXPERT_REVIEW`：`startReview` 获取标段排他锁并条件更新 `OPENED→EXPERT_REVIEW`，固化第一轮 `expert_review(PENDING)`；若开标记录里没有有效投标则条件更新为 `FAILED` 并写原 `LOT_FAILED` 审计。`LotRepository` 新增 `markExpertReview(id, now)`（期望 `OPENED`）、`markEvaluatedFromExpert(...)`（期望 `EXPERT_REVIEW`）、`markFailedFromExpert(...)`（期望 `EXPERT_REVIEW`）、`markTerminatedFromPublicity(...)`（期望 `PUBLICITY`），全部带期望状态条件与版本号递增。
- 有效投标判定沿用 `OpeningRecord.DECRYPTED`、价格非空且 `0 < price <= maxPriceCents`。
- 评分：每个评分专家对本轮所有有效投标提交一次 0–100 整数分，必须一次性覆盖全部有效投标且不得重复/缺失。提交后本轮不可修改；其他专家评分在本人提交前、提交后但复核前均不可见。
- 当 3 名评分专家都提交后本轮状态变为 `READY`。复核人可：
  - `return`：填写原因，本轮置 `RETURNED`，新增下一轮 `PENDING`，旧轮回执保留；所有评分专家在下一轮重新独立评分。
  - `confirm`：仅 `READY` 可确认；计算每个有效投标的 3 人总分。按总分降序、报价升序、投标提交时间升序、bidId 升序选第一名为候选人；写 `evaluation_result`（有效/无效、排名、原因），更新投标状态并 `EXPERT_REVIEW → EVALUATED`。无有效投标则 `FAILED`。
- 审计事件：`EXPERT_REVIEW_STARTED`、`EXPERT_SCORES_SUBMITTED`、`EXPERT_REVIEW_READY`、`EXPERT_REVIEW_RETURNED`、`EXPERT_REVIEW_CONFIRMED`、`LOT_EVALUATED`/`LOT_FAILED`。
- 评分查询：`GET /api/lots/{id}/expert-review` 只对分配专家、监管开放；可见性规则以本节接口契约为准。
- 接口契约：
  - `GET /api/expert-users`（采购人/监管）返回启用状态的 `EXPERT` 用户 `{id, username, displayName}`。
  - `PUT /api/lots/{lotId}/expert-panel`（采购人、`DRAFT`）请求 `{scorerUserIds:[三个不同 ID], reviewerUserId}`，返回当前面板。发布专家规则标段时缺面板或失效用户返回 409 `EXPERT_PANEL_REQUIRED`。
  - `GET /api/lots/{lotId}/expert-review?roundNo=` 返回 `{lotId, roundNo, reviewStatus, myAssignmentRole, reviewerUserId, scorerCount, submittedCount, myScored, validBids:[{bidId,supplierName,priceCents}], myScores:[{bidId,score}], allScores:[{expertUserId,expertUsername,bidId,score}]|null, returnReason, reviewedAt}`。
  - `POST /api/lots/{lotId}/expert-scores`（评分专家）请求 `{roundNo, scores:[{bidId,score}]}`；`roundNo` 必须是当前活动轮次，否则 409 `EXPERT_ROUND_CHANGED`；成功返回同查询结构。
  - `POST /api/lots/{lotId}/expert-review/{roundNo}/return`（复核人、要求 `READY`）请求 `{reason}`；成功返回新轮次查询结构。
  - `POST /api/lots/{lotId}/expert-review/confirm`（复核人、要求 `READY`）请求 `{roundNo}`；成功返回查询结构且其中 `lotStatus=EVALUATED`。
  - 可见性：评分专家始终只能读 `myScores`，`allScores` 恒为 `null`；复核人对请求轮次的 `allScores` 仅在该轮非 `PENDING` 时返回；监管可查看任意轮次全部评分；采购人可看进度但看不到专家原始分数。审计提交事件只记录 `roundNo/expertUserId/bidCount`，不写原始分值；确认时才写排名与总分汇总。

### 4.4 监管查询与导出

- `GET /api/supervision/summary`：标段总数、按状态计数、最高限价合计、有效担保数与金额、待处理阻断案件数、等待专家复核数等。
- `GET /api/supervision/lots`：支持 `status`、`keyword`（项目编号/项目名/标段名/采购人）、`from`、`to`（按标段创建时间，UTC 闭区间）、`page`、`size`（默认 0/20，size 上限 100）。返回 `{items,total,page,size}`，每项含项目、标段、采购人、担保统计、阻断案件数、当前专家复核状态、中标信息。
- `GET /api/supervision/lots/export.csv`：同筛选条件，不分页，输出 UTF-8 BOM CSV，字段包含上述台账列；所有文本按 CSV 规则转义，并对以 `= + - @`、制表符或回车开头的单元格前置单引号防公式注入。
- `GET /api/supervision/audit/export.csv`：导出全局审计日志 CSV，包含 seq、occurred_at、actor、action、entity_type、entity_id、details_json、prev_hash、entry_hash。
- 所有监管接口仅 `SUPERVISOR` 可访问；供应商、采购人、专家均 403。

### 4.5 归档快照

归档快照版本升级为 `2`，在原快照字段之外增加公告、担保及订单、异议案件、专家评审与评分。快照是“归档时点”快照并保存摘要；交易主数据（项目、标段、投标、评审）仍不可修改，但担保/订单的通道回调在归档后仍可继续更新并追加全局审计，这与归档时点快照不矛盾；页面与 README 不再声称归档后所有表都不可变。快照仍包含 `auditHeadHashBeforeArchive`，且归档前先完成本阶段应创建的担保结算订单，再锁定审计链头，保证摘要与事件前驱关系不变。

## 5. 数据表（V002）

全部采用 `CREATE TABLE IF NOT EXISTS`，InnoDB，utf8mb4，MySQL 5.7/8.0 兼容。唯一性由数据库索引兜底：

- `lot_extension`：按标段保存担保金额、复核人、3 个评分专家 ID。
- `expert_review`：轮次、状态、退回原因、复核人、复核时间；`UNIQUE(lot_id, round_no)`；生成列 `active_guard = CASE WHEN status IN ('PENDING','READY') THEN 1 ELSE NULL END`，`UNIQUE(lot_id, active_guard)` 保证每标段至多一个活动轮次。
- `expert_score`：轮次 + 专家 + 投标的唯一评分，含提交时间。
- `announcement`：类型、标题、正文快照、发布时间、公示截止。
- `objection_case`：类型、提交组织/用户、标题、内容、状态、决定/备注/处理人/时间。
- `finance_bond`：担保号、标段、供应商、类型、金额、状态、渠道、保函到期、激活/关闭时间。
- `finance_order`：订单号唯一、担保、用途、渠道、金额、状态、外部流水号、完成时间、失败原因；生成列 `pending_guard = CASE WHEN status = 'PENDING' THEN 1 ELSE NULL END`，`UNIQUE(bond_id, pending_guard)` 保证每担保至多一个待处理结算单。
- `finance_callback`：`UNIQUE(channel,event_id)`、原文哈希、事件类型、订单号、结果 `APPLIED|IGNORED|REJECTED`、首次响应状态码与响应体、处理时间。
- `reconciliation_batch`：渠道、对账时点、创建人、计数汇总、明细 JSON。

加固迁移 `V003__phase2_hardening.sql`：将 `finance_callback.event_id` 改为 `utf8mb4_bin` 排序规则，避免大小写不敏感或尾空格规则把不同事件 ID 误合并；回调服务同时校验 `event_id` 为 1–100 位受限 ASCII，并先校验正文各字段列宽。

## 6. 权限与错误码约定

- 新增角色只增加 `EXPERT`；复核人也是 `EXPERT`，靠面板分配区分，不新增另一个角色。
- 担保：供应商仅能为本组织创建/查看自己的担保；采购人仅能操作本项目定标后的没收与终止；监管只读并可对账；公共回调端点无登录但必须通过签名。
- 典型错误码：`BOND_NOT_REQUIRED`、`BOND_ALREADY_EXISTS`、`BOND_REQUIRED`、`BOND_EXPIRED`、`GUARANTEE_EXPIRED`、`BOND_STATE_CONFLICT`、`CALLBACK_SIGNATURE_INVALID`、`CALLBACK_TIMESTAMP_INVALID`、`CALLBACK_EVENT_CONFLICT`、`CALLBACK_AMOUNT_MISMATCH`、`AWARD_BLOCKED_BY_OBJECTION`、`CASE_NOT_OPEN`、`CASE_DECISION_FORBIDDEN`、`EXPERT_PANEL_REQUIRED`、`EXPERT_NOT_ASSIGNED`、`EXPERT_SCORE_INVALID`、`EXPERT_SCORE_COVERAGE`、`EXPERT_ALREADY_SCORED`、`EXPERT_ROUND_CHANGED`、`EXPERT_REVIEW_NOT_READY`、`EXPERT_REVIEW_STATE_CONFLICT`。

## 7. SPA 关键入口

- 采购人：项目草稿增加评审规则、投标担保金额与专家面板选择；定标按钮读取服务端 `awardable` 与阻断计数；可处理异议、对成立案件终止采购。
- 供应商：展示标段担保要求、本组织担保状态与待处理订单号；提交担保申请；投标区在缺少有效担保时提示；公示期可提交异议/投诉并查看处理结果。
- 专家：列表/详情展示分配给我的评审任务；独立填分并提交；复核人可确认或退回重评。
- 监管：总览统计、组合筛选、台账表、导出 CSV、对账导入/结果页面；保留原审计链校验与时间线入口。
- 演示账号页增加专家与复核人账号；真实通道回调由脚本/测试客户端携带有效签名触发，不把回调密钥放进浏览器。

## 8. 测试与验证重点

- 原有 32 个测试全部通过；V002 在全新/既有测试库上幂等执行。
- 担保：无有效担保拒绝投标；金额不以客户端为准；保函过期/到期早于截止拒绝；激活成功后可投标；重复同事件回调只生效一次且不新增审计；篡改签名/原文/过期时间戳拒绝；事件冲突 409；不同事件重放不重复退款/没收；并发激活只迁移一次；对账五类结果和合计正确。
- 公告/异议：候选人公告仅公示开始后公开；无案件期满可定标；未决案件阻断；驳回解除；成立持续阻断且只能终止后归档；非参与供应商、非公示期、越权处理全部拒绝；案件提交与定标并发至少一方失败且不会出现“已定标但存在阻断案件”。
- 专家：非专家规则保持原路径；面板缺失不能发布；只有分配专家能评分；评分覆盖全部有效投标、范围与一次提交约束；提交前互不可见；缺一人不能复核；复核退回新增轮次并保留旧分；确认按总分/价格/提交时间/ID 排名；并发提交幂等、并发确认只产生一次状态迁移与审计。
- 监管：非监管角色全部 403；筛选和分页正确；CSV 含 BOM、正确转义引号/逗号/换行，公式前缀被中和；审计 CSV 不丢行。
- 构建：`mvn test`、`mvn -q -DskipTests package`、针对运行应用的冒烟（如环境允许）。
