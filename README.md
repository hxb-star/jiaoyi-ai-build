# jiaoyi-ai-build · 小额采购交易系统（第一阶段）

一个地区、一条采购业务线、最低有效报价自动评审的电子招投标交易核心。  
技术栈：**JDK 17 + Spring Boot 3.5.15 + MySQL + MyBatis-Plus 3.5.17 + Spring Security**，**不使用 Flyway/Liquibase**，不自动建表；业务时间以数据库 UTC 时钟为准。

> 当前交付：第一阶段可运行 MVP。2026-12-19 数据访问已迁移到 MyBatis-Plus 3.5.17，并在本机完成 `mvn package`，**32 个自动化测试全部通过（真实 MySQL 5.7.30）**；Node WebCrypto 实机冒烟与无头 Edge 页面冒烟已于 2026-12-18 完成。截图见文末。

## 1. 第一阶段做了什么

主线流程：

```
草稿 DRAFT
  → 发布 PUBLISHED（投标期）
  → 截止到点自动开标 OPENED
  → 自动评审 EVALUATED
  → 中标候选人公示 PUBLICITY
  → 公示期满采购人定标 AWARDED
  → 归档 ARCHIVED

旁路：OPENED → FAILED（无有效投标，流标）→ ARCHIVED
```

- **项目与标段**：采购人创建草稿、修改、发布；一个项目当前只有一个标段（`lot_no=01`），数据模型已把项目与标段分开。发布后名称、最高限价、投标截止时间、公示期、评审规则全部冻结。
- **密封投标**：供应商在**浏览器内**用随机 AES-256 密钥加密报价，再以开标公钥包装密钥（RSA-OAEP SHA-256 / MGF1-SHA-256）。提交接口只接收密文信封；服务端从不明文接收报价，数据库 `bid_revision` 没有价格列。开标前任何 API 都不返回价格或他人投标回执。
- **版本与撤回**：截止前可撤回、重新提交，形成不可变新版本，旧版本永久保留；开标只解密当前版本，撤回或旧版本不参与。
- **截止与自动开标**：截止判定使用数据库 `UTC_TIMESTAMP(3)`，`now < deadline` 才接受新提交；`now == deadline` 新提交被拒绝。到期后由应用内定时 worker 自动开标、评审并启动公示；失败保留原状态，下个周期重试。
- **最低价自动评审**：规则代码 `LOWEST_PRICE_V1`，随标段发布冻结。有效条件：解密成功 + 载荷合法 + `0 < priceCents ≤ maxPriceCents`。按报价升序、提交时间升序、投标 ID 升序排序，第一名即唯一中标候选人。评审是纯函数，不读时钟、不访问网络、无随机数。
- **公示与定标**：评审后自动进入候选人公示，`publicity_end_at = 公示开始时刻 + 标段公示秒数`。只有本项目所属采购人组织、且服务器时间到达公示截止后才可定标，只能授予评审产生的第一候选人；管理后台也不能改价改人。
- **归档**：已定标或已流标可归档。归档生成包含项目、标段、开标记录、评审结果及归档前审计链头的 JSON 快照，并保存该 JSON 的 SHA-256；归档后业务操作全部被拒绝，重复归档返回原快照。
- **审计**：所有关键动作写全局只追加哈希链（`audit_log` + `audit_chain`），序号连续、`entry_hash = SHA-256(seq, occurredAt, actor, action, entity, detailsJson, prev_hash)`；与业务写入同一事务提交或回滚。`GET /api/audit/verify` 可发现字段篡改、删除尾条、断链并给出断点序号。
- **权限**：`PURCHASER`（采购人经办）、`SUPPLIER`（供应商经办）、`SUPERVISOR`（监管只读）。项目修改/发布/定标/归档归属采购人组织；投标归属供应商组织；供应商之间只能看自己的回执；审计明细只对项目采购人和监管开放。
- **演示界面**：同源静态 SPA（原生 HTML/CSS/JS，无外部 CDN），带角色演示账号、草稿弹窗、WebCrypto 密封投标、自动刷新、开标/评审结果表、审计时间线、审计链校验。

### 第一阶段明确不包含

诚信和进度优先于功能数量，以下不在本次实现中：资金/保证金/保函、公告与异议投诉、专家评审、监管大屏、多地区复制、其他交易方式、附件对象存储/分片上传、CA 数字证书/电子签章/电子营业执照、企业 SSO、短信通知、合同管理。

另外三条安全限制必须在上生产前解决：

1. **密封密钥托管是演示级**：当前 RSA 私钥由应用主机上的 `.local/seal-key.pem`（或配置路径）持有，开标服务使用。它能防止数据库/存储被拖库后提前泄露、防止普通接口泄露，但**不能防御同时掌握应用主机和私钥的平台内部人提前解密**。合规级密封需把密钥释放策略移到独立托管方/KMS/HSM/阈值密钥托管，并让时间条件由应用之外的机制强制执行。
2. **认证是演示级 HTTP Basic + BCrypt**，凭据存于浏览器 `sessionStorage`；生产必须替换成统一身份/CA/SSO/短时令牌并强制 HTTPS、补 CSRF/防重放策略。
3. **审计链是“可发现篡改”而非“不可篡改存储”**：生产应让运行时数据库账号对 `audit_log` 仅 `SELECT/INSERT`，定期把链头锚定到可信时间戳/监管方或离线存储；能同时重写全部日志与链头的超级权限仍可造假，需要外部锚点来发现。

## 2. 快速开始

### 环境

- JDK 17（本机 17.0.12）
- Maven 3.9+
- MySQL 5.7+ 或 8.0（推荐 8.0；本次自动化测试在 MySQL 5.7.30 上完成，SQL 不使用仅 8.0 才有的语法）

### 本地演示（本机 MySQL，端口 3306）

项目默认连接本机 MySQL 服务：`127.0.0.1:3306`，使用数据库 `jiaoyi_ai`（应用）和 `jiaoyi_ai_test`（测试），默认应用账号为 `jiaoyi` / `jiaoyi_local_demo`（可用环境变量覆盖）。启动前请确认本机 3306 的 MySQL 服务已运行，且上述数据库和账号已存在：

```powershell
cd C:\java\workspace\AICoding\jiaoyi-ai-build

# 1) 确认本机 3306 的 MySQL 服务正在运行（Windows 服务名 mysql）
Get-Service mysql

# 2) 运行自动化测试（真实 MySQL 测试库 jiaoyi_ai_test；32 tests）
mvn test

# 3) 启动应用（默认 8080）。也可 mvn -DskipTests package 后 java -jar target\jiaoyi-ai-build-0.1.0-SNAPSHOT.jar
mvn spring-boot:run
```

打开 <http://127.0.0.1:8080>。

> 旧的项目隔离 MySQL 辅助脚本 `scripts/local-mysql.ps1` 仅作为可选工具保留：它默认启动独立的 3307 实例（数据位于 `.local/mysql`），**不再被应用或测试的默认配置使用**，也不是启动本机 3306 服务的方式。生产请由 DBA 用正式账号执行 SQL。

### 使用你自己的 MySQL

默认配置已指向 `127.0.0.1:3306`。在全新的 MySQL 上部署时，先按版本顺序执行 `src/main/resources/db/schema/V*.sql`（当前只有 `V001__init.sql`，幂等、可重复执行建表部分；**无 Flyway、无 Liquibase、无应用自动建表**）并给应用账号授予 `jiaoyi_ai` / `jiaoyi_ai_test` 的权限，然后按需通过环境变量覆盖：

```
JIAOYI_DB_URL=jdbc:mysql://127.0.0.1:3306/jiaoyi_ai?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true
JIAOYI_DB_USER=...
JIAOYI_DB_PASSWORD=...
JIAOYI_DEMO_ENABLED=true          # 生产必须 false；演示数据初始化会创建以下演示账号
JIAOYI_SEAL_PRIVATE_KEY_PATH=...  # 生产用外部托管的私钥文件/KMS，禁止把私钥提交仓库
```

本地验证时也可以直接以 `java -jar target\jiaoyi-ai-build-0.1.0-SNAPSHOT.jar --server.port=18080` 启动，然后 `node scripts\smoke-live.mjs http://127.0.0.1:18080` 做真实自动流程冒烟（Node 18+，会等待真实截止时间约 12 秒）。

### 演示账号

`app.demo.enabled=true` 且数据库为空时自动创建（登录页可点击填入）。生产必须 `JIAOYI_DEMO_ENABLED=false`。

| 角色 | 账号 | 密码 | 组织 |
|---|---|---|---|
| 采购人经办 | `buyer` | `Buyer@12345` | 示例采购单位 |
| 供应商甲 | `supplier_a` | `Supplier@12345` | 甲供应商有限公司 |
| 供应商乙 | `supplier_b` | `Supplier@12345` | 乙供应商有限公司 |
| 供应商丙 | `supplier_c` | `Supplier@12345` | 丙供应商有限公司 |
| 监管（只读） | `supervisor` | `Supervisor@12345` | 示例监管单位 |

### 三分钟走一遍

1. `buyer` 登录 → 新建采购项目 → 填名称、最高限价（元）、公示期（可先填 5–10 秒）、截止时间（本地时间，至少留出几十秒）→ 保存草稿 → 发布招标。

    (项目里的公示期，是自动评审产生第一中标候选人之后、采购人正式定标之前的“中标候选人公示等待期”, 它模拟招投标中的候选人公示监督环节。但当前 MVP 只实现了“公开候选人 + 时间门槛”，尚未实现异议投诉及其对定标的阻断)
2. 换浏览器隐私窗口或无痕窗口分别用 `supplier_a`、`supplier_b`、`supplier_c` 登录 → 打开项目 → 在“提交密封投标”填写报价（比如 8500、8000、12000；最高限价 10000）→ 点击“加密并提交密封投标”。`supplier_a` 可再提交一次 8300，页面显示版本 v2，旧版本保留但不参与开标。开标前页面和接口都看不到任何人报价。
3. 回到 `buyer` 窗口，到点后点击“刷新状态”（或等页面轮询）：应看到自动开标记录、评审结果（甲 8300 为第一中标候选人、丙 12000 超过最高限价无效）、候选人公示。
4. 公示期未满时按钮是“公示期未满”；期满后变为可点击的“公示期满 · 确认定标”。点击定标 → 点击归档 → 查看归档快照 SHA-256、审计时间线和“全局审计链有效”。
5. 用 `supervisor` 登录可查看审计时间线并校验全局审计链；不能创建、投标、定标或归档。

> 浏览器 WebCrypto 只在安全上下文可用：请走 `http://127.0.0.1`/`http://localhost` 或 HTTPS，不要用局域网明文 IP 的 HTTP。

## 3. 关键实现说明

### 3.1 数据访问（MyBatis-Plus）

- 生产代码统一通过 **MyBatis-Plus 3.5.17**（`mybatis-plus-spring-boot3-starter`）访问 MySQL：每张表一个带 `@TableName`/`@TableId` 的实体和一个继承 `BaseMapper` 的 Mapper，领域层的 record 与 Repository 接口保持不变。生产代码不再直接使用 `JdbcTemplate`；仅测试夹具和篡改模拟保留原始 JDBC。
- 单表增删改查、排序查询与条件更新使用 `LambdaQueryWrapper`/`LambdaUpdateWrapper`；状态迁移仍带“期望当前状态”条件，并用 `setSql("version = version + 1")` 原子递增版本号。
- `FOR UPDATE`、`LOCK IN SHARE MODE`、`ON DUPLICATE KEY UPDATE`、联表查询与自定义排序保留为 Mapper 上的 `@Select`/`@Insert` 显式 SQL，继续使用 MySQL 5.7/8.0 都支持的语法，事务与并发语义与原实现一致。
- 实体中的 `Instant` 由 `UtcInstantTypeHandler` 按 UTC 与 `DATETIME(3)` 互转（通过 `mybatis-plus.type-handlers-package` 注册），不依赖 JVM 或数据库会话的默认时区。

### 3.2 时间与截止边界

- `TimeSource` 是唯一业务时钟。生产 `DbTimeSource` 每次查询 MySQL `UTC_TIMESTAMP(3)`，因此多应用节点共用同一个数据库判定截止时间、开标时间和公示截止时间。测试用 `MutableClock` 精确控制到毫秒。
- 投标接受条件：`lot.status == PUBLISHED && now.isBefore(lot.bidDeadline)`；等于截止时刻即拒绝。
- 开标条件：标段 `FOR UPDATE` 锁定后检查 `now >= deadline`；未到拒绝、已开过幂等返回。记录 `overdueMillis`，服务重启、调度延迟不会跳过任务：已到期且仍 `PUBLISHED` 的标段在下一次轮询立即补开并记录实际 `openedAt`。
- 公示截止：`publicity_end_at = 公示开始的服务端时刻 + publicitySeconds`；未到定标拒绝。
- 页面“确认定标”按钮的可用状态取自服务端查询投影 `awardable`（同样按数据库时钟判断），不使用浏览器时钟；即使绕过页面直接调用 API，服务端仍会在行锁下再次拒绝未满公示期的定标。

#### 什么是 UTC 时间点

UTC（协调世界时）是全球统一的时间参考系。**UTC 时间点**是指在 UTC 时间轴上指向的具体某一刻，与所在国家、时区、夏令时无关。例如 `2026-12-19T12:00:00Z`（`Z` 表示 UTC）是一个确定的时刻：它等于北京时间 12 月 19 日 20:00、东京时间 21:00、纽约冬令时 07:00。程序里强调“时间点”而非“不带时区的日期时间”，是因为服务器和用户可能分布在不同时区；如果只保存 `2026-12-19 12:00:00` 这类无时区值，各方会按各自时区理解，投标截止、公示截止等判定就会失真。

#### 为什么使用 `Instant` 而不是 `LocalDateTime`

- **语义匹配**：`createdAt`、`updatedAt`、`bidDeadline`、`publicityEndAt` 等字段表达的都是绝对时间点；`Instant` 内部就是 UTC 时间轴上的一个点，含义与业务一致。`LocalDateTime` 不带时区，同一个值在不同服务器时区下会指向不同时刻，跨时区部署或夏令时切换时容易产生歧义。
- **存储与读取一致**：数据库统一以 `DATETIME(3)` 保存 UTC 墙钟值，JDBC 连接配置 `serverTimezone=UTC`，MyBatis-Plus 通过 `UtcInstantTypeHandler` 按 UTC 与 `DATETIME(3)` 互转；`Instant` 与之一一对应，不依赖 JVM 或数据库会话的默认时区。
- **比较与计算安全**：截止判定（如 `now.isBefore(lot.bidDeadline())`）、公示时长计算、审计事件时间等都在同一 UTC 时间轴上比较，结果确定，不会因部署环境时区变化而改变；序列化为 ISO-8601 时也自带 `Z` 标识。
- **适用边界**：`LocalDateTime` 适合表达“不带时区的业务本地时间”（如营业时间、节假日排班）。本项目所有时间都要跨地域一致、可审计、可追溯，因此统一使用 UTC 时间点 `Instant`；展示给用户时再按用户本地时区格式化。

### 3.3 并发与幂等

核心不变量：**同一投标要么在开标锁之前提交并出现在开标记录，要么开标之后被拒绝；重试不能产生第二次状态迁移、第二个版本或第二条审计事件。**

- 开标、评审、公示、定标、归档都先用 `SELECT ... FROM tender_lot WHERE id=? FOR UPDATE` 锁标段，再检查当前状态并在同一事务里改状态、写记录、写审计。
- 投标/撤回在标段上取共享锁（`LOCK IN SHARE MODE`，MySQL 5.7/8.0 均可用），因此多个供应商可以并发提交；开标取排他锁时会等待已进入的投标事务提交，取得排他锁后的新投标只能看到 `OPENED`/后续状态。开标同一事务内读 `bid_revision` 并解密，避免“截止前已接受但开标读不到”。
- 同一 `(lot_id, supplier_org_id)` 的多个版本/重试用投标行排他锁串行化。首次创建投标行时用 `INSERT ... ON DUPLICATE KEY UPDATE updated_at = updated_at` 直接取得排他行锁，**不是** `INSERT IGNORE` 后再 `SELECT FOR UPDATE`（后者在并发首次提交时出现 S→X 锁升级死锁，已被并发测试实际抓到并在修复后复测通过）。
- 金额、状态、投票记录、审计用 Hikari `TRANSACTION_READ_COMMITTED`；一致性阅读使用锁定读。InnoDB 行锁是正确性来源，不用 Redis 锁。
- 投标请求必须带 `Idempotency-Key`：8–64 位字母/数字/下划线/连字符，由客户端生成。唯一约束 `(supplier_org_id, idempotency_key)`。
  - 同一供应商 + 同一 key + 完全相同的信封：返回原回执，即使原请求在截止前已成功、重试发生在截止后；不新增版本、不新增审计。
  - 同一 key 用于不同信封或不同标段：`409 IDEMPOTENCY_KEY_REUSED`。
  - 新 key：生成下一版本并回执 `versionNo`、`submittedAt`、`ciphertextSha256`。
- 定时 worker 只是触发器：每 `app.jobs.poll-interval-ms`（默认 1000ms）扫描到期记录并调用事务服务；单条异常只记录日志，原状态保留等待下次重试；重复调用/多节点同时调用由上述行锁和状态检查消解。

### 3.4 密封信封格式（v1）

公开端点：`GET /api/seal/public-key`（无需登录）

```json
{
  "keyId": "公钥 SPKI DER 的 SHA-256 前 16 位十六进制",
  "algorithm": "RSA-OAEP-256",
  "publicKey": "Base64(X.509 SubjectPublicKeyInfo DER)",
  "format": "X.509 SubjectPublicKeyInfo",
  "envelopeVersion": "v1"
}
```

浏览器/客户端加密：

1. 生成随机 256-bit AES-GCM 数据密钥和 12 字节 IV；明文是 UTF-8 JSON：`{"priceCents":800000,"deliveryDays":12,"remark":"..."}`。`priceCents` 必填正整数；`deliveryDays` 可选整数 1–3650；`remark` 可选字符串 ≤500。未知字段、小数价格、非 JSON 对象均视为非法报价文件。
2. `ciphertext = AES-256-GCM(dataKey, iv, JSON明文)`（WebCrypto 密文末尾包含 16 字节认证标签）。
3. `wrappedKey = RSA-OAEP-SHA256(MGF1-SHA256, 公钥, dataKey原始字节)`。Java 端显式传入 OAEP 参数，避免默认 MGF1 使用 SHA-1；`SealCodecTest` 与 Node WebCrypto 冒烟都验证了往返。
4. 提交给 `POST /api/lots/{id}/bids` 的 JSON 信封（Base64 标准字母表）：`{keyId, wrappedKey, iv, ciphertext}`。`iv` 必须 12 字节，密文（含标签）≤ 64KB+16 字节，`wrappedKey` 解码后 128–512 字节；`keyId` 不是当前公钥也会 400，提示刷新公钥。

服务端在提交阶段只校验信封形状、大小、Base64 和 keyId，**不做解密**。开标时才用托管的 RSA 私钥解出 AES 密钥，再解出 JSON 并严格校验；密文损坏/AES-GCM 标签不匹配/明文非法会记为 `INVALID` 并附原因，不影响其他合法投标。`keyId` 与当前托管密钥不匹配属于运维/密钥轮换问题：开标整体回滚并待重试，不会误判为所有投标人无效。

`POST /api/lots/{id}/bids/withdraw` 在截止前撤回当前投标（`WITHDRAWN`）；撤回后仍可在截止前重新提交新版本。撤回/重提都写审计。

### 3.5 评审规则 `LOWEST_PRICE_V1`

- 只有当前状态 `OPENED` 且绑定的规则代码为该值时才能自动评审。规则代码在发布时随标段冻结，没有“改规则再评一次”的接口。
- 输入是开标固化的 `bid_opening`（开标密文结果和载荷有效性）+ 被开启版本的 `submittedAt`；评审不再读任何可变业务字段。
- 无效原因包括“密文校验失败…”、“报价不合法”、“报价超过最高限价”、“投标文件为空/不是合法 JSON…”等；有效投标按 `(priceCents, submittedAt, bidId)` 升序得到 1..N 排名。无有效投标则 `FAILED`，写入失败原因，不产生候选人。
- 结果逐条写 `evaluation_result`，投标状态更新为 `VALID/INVALID`，标段状态和候选字段、审计记录同事务提交；重试为幂等 no-op。评标不做浮点运算。最高限价本身可中标（`≤`）。
- 候选字段只在进入公示后对 API 可见；短暂内部状态 `EVALUATED` 期间只公开评审结果，不提前暴露候选/中标信息。

### 3.6 审计链

- 每条审计字段：`seq`（从 1 连续递增）、`occurred_at`（UTC，毫秒精度）、`actor_id/actor_username`（自动任务为 `SYSTEM`）、`action`、`entity_type='TENDER_LOT'`、`entity_id`（标段 ID）、`details_json`（稳定的字段顺序）、`prev_hash`、`entry_hash`。
- `entry_hash = SHA-256(seq + "\n" + occurredAt.toString() + ... + detailsJson + "\n" + prevHash)`；`audit_chain` 单行保存全局 `last_seq/last_hash`。
- 追加时 `SELECT ... FROM audit_chain WHERE id=1 FOR UPDATE` 串行化，然后插入日志、更新链头；全部在业务事务内。业务失败回滚时链头与日志一起回滚，不会留下孤立事件。
- `GET /api/audit/verify` 全量重算并检查连续性、`prev_hash`、`entry_hash` 与链头；返回 `valid`、`totalEntries`、`brokenAtSeq`、当前最后有效 `headHash`。篡改任何字段、删除尾部都会被发现（测试覆盖）。
- `verify()` 使用只读 `REPEATABLE_READ` 事务，让“读全部日志 + 读链头”处于同一个 InnoDB 一致性快照，并发追加不会造成“条目 N 条、链头 N+1 条”的误报断链；追加方仍使用链头行锁串行化。
- 第一阶段所有事件实体是标段（项目创建同时创建标段），因此一条 `TENDER_LOT` 时间线可覆盖项目 — 标段 — 投标 — 开标 — 评审 — 公示 — 定标 — 归档。生产应扩大为统一审计服务和外部锚定；本地演示账号权限较大，仅用于开发测试，本仓库**未**用数据库权限强制只读（已在测试中直接 UPDATE/DELETE 模拟越权篡改并检测）。

### 3.7 归档

`POST /api/lots/{id}/archive` 仅项目采购人、仅 `AWARDED` 或 `FAILED` 状态允许。归档快照字段：`schemaVersion`、`generatedAt`、`regionCode`、`project`、`lot`、`openingRecords`、`evaluationResults`、`auditHeadHashBeforeArchive`。存储 JSON 的原文字节 SHA-256 与归档前审计链头；然后写 `LOT_ARCHIVED` 审计并进入 `ARCHIVED`。归档后 `PUT`、发布、投标、撤回、定标、再次归档（幂等返回原快照）行为如测试所示。

归档事务在生成快照前先锁住全局审计链头并持有到提交，因此快照里的 `auditHeadHash` 是紧接着的 `LOT_ARCHIVED` 事件的直接前驱，不会被其他标段的并发审计插入其间。

## 4. API 速览

所有业务 API 需 HTTP Basic；错误响应 `{code,message}`，HTTP 状态 400/401/403/404/409/500。

| 方法与路径 | 角色 | 说明 |
|---|---|---|
| `GET /api/auth/me` | 任意已登录 | 当前用户、角色、组织 |
| `GET /api/seal/public-key` | 公开 | 开标公钥与 keyId |
| `GET /api/lots` | 已登录 | 采购人：自己组织；供应商：非草稿；监管：全部 |
| `POST /api/lots` | 采购人 | 创建草稿（名称、概况、最高限价分、截止 Instant、公示秒数） |
| `GET /api/lots/{id}` | 已登录 | 详情、按状态公开的开标/评审/候选/归档、我的回执 |
| `PUT /api/lots/{id}` | 采购人本人组织 | 仅 DRAFT 可改 |
| `POST /api/lots/{id}/publish` | 采购人本人组织 | 发布并冻结条款 |
| `POST /api/lots/{id}/award` | 采购人本人组织 | 仅 PUBLICITY 且公示期满；授予第一候选人 |
| `POST /api/lots/{id}/archive` | 采购人本人组织 | 归档生成快照；已归档幂等返回原快照 |
| `GET /api/lots/{id}/audit` | 采购人本人组织/监管 | 本标段审计时间线 |
| `POST /api/lots/{id}/bids`，请求头 `Idempotency-Key` | 供应商 | 提交/替换密封投标，返回回执 |
| `POST /api/lots/{id}/bids/withdraw` | 供应商 | 截止前撤回当前投标 |
| `GET /api/audit/verify` | 采购人/监管 | 校验全局审计链 |

示例（较完整的真实流程脚本）：`scripts/smoke-live.mjs`，已经用 Node 的 WebCrypto 与运行中的应用验证通过，包含：4 次密封提交（A 两版）、开标前响应无价格、真实到点自动开标/评审/公示、提前定标 409、期满定标、归档、监管校验审计链。

## 5. 自动化验证

命令（真实 MySQL 5.7.30，数据库 `jiaoyi_ai_test`，端口 3306；确保本机 MySQL 服务已运行）：

```powershell
mvn test
```

2026-12-19 本机 `mvn package` 结果：**Tests run: 32, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS**，并产出可执行 `target\jiaoyi-ai-build-0.1.0-SNAPSHOT.jar`。新增的 4 个测试覆盖 MyBatis-Plus Mapper 装配、生产组件不直接依赖 `JdbcTemplate`、数据库 UTC 时钟读取以及演示数据幂等初始化。

| 测试类 | 数量 | 验证点 |
|---|---:|---|
| `LowestPriceEvaluatorTest` | 4 | 最低价与排名；限价含等于、超限/非法无效；同价按提交时间再按 bidId；无有效报价流标 |
| `LotStatusTest` | 3 | 允许迁移矩阵；越过阶段禁止；披露标志随阶段 |
| `SealCodecTest` | 4 | 加解密往返；篡改密文被 GCM 拒绝；错密钥是系统错误；坏形状/超大小拒绝 |
| `BidPayloadCodecTest` | 3 | 合法载荷规范化；未知字段/小数/缺失/非对象拒绝；边界校验 |
| `TenderingFlowIntegrationTest` | 1 | MockMvc 真实 HTTP 全流程：权限、草稿/发布冻结、密封提交、重放、重提、截止拒绝、开标/评审/公示/定标/归档、审计链校验 |
| `BidDeadlineIntegrationTest` | 1 | deadline−1ms 接受、deadline 整点拒绝且回滚无残留；截止前不得开标；重放回执不变 |
| `ConcurrencyIntegrationTest` | 3 | 6 并发同 key 只一个版本/一条审计；不同供应商并发全部接受且每供应商只有最新版参与；5 并发开标/评审/公示各只迁移一次 |
| `EdgeCasesIntegrationTest` | 3 | 撤回→重提版本；篡改密文在开标记无效而不阻塞他人；只有撤回投标导致 FAILED 且可归档不可定标 |
| `AuditTamperIntegrationTest` | 3 | 改字段、删除尾条、重算本条哈希都会断链并被定位 |
| `AuditConcurrencyIntegrationTest` | 1 | 另一事务持续追加审计的同时反复校验，不再因 READ COMMITTED 下两次读的间隙误报断链（`verify()` 使用 REPEATABLE_READ 一致性快照） |
| `WebSurfaceIntegrationTest` | 2 | 静态 SPA 可公网读取（无需登录）、不存在静态资源返回 404 非 500；公钥不含私钥；业务 API 未登录 401 |

除自动化测试外，本次还做了两项实机验证（日志在 `.local/`，已被 git 忽略）：

- **Node WebCrypto 冒烟**：`node scripts/smoke-live.mjs http://127.0.0.1:18080` → `SMOKE OK — archived lot #1`；打印的最低报价胜出、超限无效、真实定时状态变化、提前定标 409、归档快照 SHA-256 和全局审计有效。
- **无头 Edge 页面冒烟**：用 Playwright Core 驱动本机 Edge，实际点击登录、新建草稿、发布、三个供应商无痕上下文 WebCrypto 投标（A 两版）、等待自动流程、在公示期满后定标、归档、查看审计时间线和全局校验，输出 `UI SMOKE OK` 且无页面错误或非预期控制台错误。

## 6. 目录结构

```
jiaoyi-ai-build/
├─ pom.xml                               JDK 17 / Spring Boot 3.5.15 / MyBatis-Plus 3.5.17 / MySQL Connector/J 8.0.33
├─ README.md
├─ docs/
│  ├─ superpowers/plans/2026-12-18-phase1-mvp.md   实现计划与验收范围
│  └─ screenshots/                      无头 Edge 实机截图（登录、密封、公示结果、归档审计）
├─ scripts/
│  ├─ local-mysql.ps1                   可选：项目隔离 MySQL（3307）启停 + 幂等执行版本化 SQL
│  └─ smoke-live.mjs                    真实服务 + Node WebCrypto 端到端冒烟
└─ src/
   ├─ main/java/com/jiaoyi/
   │  ├─ common/                        TimeSource（DbTimeSource）、异常/错误响应、哈希
   │  ├─ config/SecurityConfig.java     无状态 HTTP Basic、角色权限、方法安全
   │  ├─ auth/ bootstrap/               用户、演示数据
   │  ├─ project/ lot/                  项目草稿/发布、标段状态与行锁 SQL
   │  ├─ bid/                           WebCrypto 兼容信封加解密、载荷校验、BidService 幂等提交/撤回
   │  ├─ opening/ evaluation/           开标、最低价纯函数评审、结果持久化
   │  ├─ lifecycle/ archive/            公示、定标、自动 worker、归档快照
   │  ├─ audit/                         append-only SHA-256 哈希链
   │  ├─ persistence/                   MyBatis-Plus 实体、BaseMapper、显式 SQL Mapper 与 UTC 时间类型处理器
   │  └─ web/                           REST 控制器、DTO、角色化查询投影
   ├─ main/resources/
   │  ├─ application.yml                端口 8080、DB/演示/密钥/任务配置
   │  ├─ db/schema/V001__init.sql       全部表结构（MySQL 5.7+、无迁移框架）
   │  └─ static/                        index.html、app.js、styles.css（无外部 CDN）
   └─ test/
      ├─ resources/application-test.yml 测试库、测试 profile 幂等执行同一 SQL 脚本、禁用调度与演示数据
      └─ java/com/jiaoyi/...             单元测试、真实 MySQL 集成/并发测试、测试时钟
```

## 7. 数据库与运维约束

- **不使用 Flyway/Liquibase**。变更做法：新增 `src/main/resources/db/schema/V002__desc.sql` 等纯 SQL，先评审、在测试库演练、由 DBA/发布流程按版本顺序执行并留执行记录；生产 `spring.sql.init.mode=never`，应用不自动建表/改表。测试 profile 仅为了让 32 个自动化测试自初始化，使用同一份 `V001__init.sql` 幂等执行。
- 金额一律 `BIGINT` 分；时间一律 UTC `DATETIME(3)`，JVM 用 `Instant`/UTC `LocalDateTime`；JDBC 连接 `serverTimezone=UTC`，MyBatis-Plus 通过 `UtcInstantTypeHandler` 按 UTC 读写时间。
- 关键 SQL 的兼容性：使用 `LOCK IN SHARE MODE`（5.7/8.0 均支持）、`ON DUPLICATE KEY UPDATE`、普通 `FOR UPDATE`，**未使用** `SKIP LOCKED` 或窗口函数。测试机器 MySQL 5.7.30；生产推荐 MySQL 8.0。
- 生产建议：独立运行时数据库账号只授予业务所需权限（审计日志只 `SELECT, INSERT`）；开启备份/PITR；把定时任务告警接入监控；HTTPS 终止与 WAF；限制上传/请求大小；日志脱敏（当前未记录请求体，报价明文从不到服务端直到开标内存处理）。
- 本次没有做压测/容量基准；并发测试证明的是争用下的状态与幂等正确性（6 并发重试、5 并发状态迁移），不代表生产 QPS/持久容量。

## 8. 建议的下一步

按之前定的节奏：**先打牢这条线，再扩能力**。

1. 资金与保函（保证金/保函状态机、回调验签幂等、对账）；公告与异议投诉（公示期异议对定标门的影响）；专家评审（独立评分/复核）；监管查询与导出。
2. 附件招标文件/投标文件：对象存储（先选型：托管 OSS、Ceph RGW、SeaweedFS 等），预签名分片直传、加密信封同时封装对象密钥、临时区/隔离扫描/正式区对象锁；不要把大文件留在数据库或本地磁盘。
3. 企业身份、CA、电子签章、可信时间戳；独立密钥托管；配置/规则管理与审计锚定。
4. 多地区部署（同一代码+配置/规则版本，区域单元隔离）与其他交易方式、规则引擎化受控规则（只用在适合且可冻结可复算的部分）。

设计背景可回看 `docs/superpowers/plans/2026-12-18-phase1-mvp.md`。

## 9. 实机界面截图

**登录页**  
![登录页](docs/screenshots/01-login.png)

**供应商密封投标（浏览器内 WebCrypto 后，只显示密文回执）**  
![供应商密封投标](docs/screenshots/03-supplier-sealed.png)

**自动开标 + 最低价评审 + 候选人公示 + 审计时间线（采购人视角）**  
![自动评审与公示](docs/screenshots/04-publicity-results.png)

**公示期满定标 → 归档快照 → 审计链校验**  
![归档与审计](docs/screenshots/05-archived-audit.png)
