# jiaoyi-ai-build · 小额采购交易系统（第一、二阶段 + 附件演示）

一个地区、一条采购业务线、最低有效报价自动评审的电子招投标交易核心。  
技术栈：**JDK 17 + Spring Boot 3.5.15 + MySQL + MyBatis-Plus 3.5.17 + Spring Security**，**不使用 Flyway/Liquibase**，不自动建表；业务时间以数据库 UTC 时钟为准。

> 当前交付：第一阶段密封最低价交易核心 + 第二阶段资金担保、公告异议、专家评审与监管查询导出 + **演示级 MinIO 附件**（招标文件、加密投标文件、预签名直传与授权下载解密）。数据访问统一使用 MyBatis-Plus 3.5.17；数据库升级到 `V002__phase2.sql`、`V003__phase2_hardening.sql` 与 `V004__attachments.sql`。自动化测试使用真实 MySQL 5.7.30，测试结果见第 5 节。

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

> 每个阶段读写的表见 [主流程与数据表对应关系](docs/主流程与数据表对应关系.md)。

- **项目与标段**：采购人创建草稿、修改、发布；一个项目当前只有一个标段（`lot_no=01`），数据模型已把项目与标段分开。发布后名称、最高限价、投标截止时间、公示期、评审规则全部冻结。
- **密封投标**：供应商在**浏览器内**用随机 AES-256 密钥加密报价，再以开标公钥包装密钥（RSA-OAEP SHA-256 / MGF1-SHA-256）。提交接口只接收密文信封；服务端从不明文接收报价，数据库 `bid_revision` 没有价格列。开标前任何 API 都不返回价格或他人投标回执。
- **版本与撤回**：截止前可撤回、重新提交，形成不可变新版本，旧版本永久保留；开标只解密当前版本，撤回或旧版本不参与。
- **截止与自动开标**：截止判定使用数据库 `UTC_TIMESTAMP(3)`，`now < deadline` 才接受新提交；`now == deadline` 新提交被拒绝。到期后由应用内定时 worker 自动开标、评审并启动公示；失败保留原状态，下个周期重试。
- **最低价自动评审**：规则代码 `LOWEST_PRICE_V1`，随标段发布冻结。有效条件：解密成功 + 载荷合法 + `0 < priceCents ≤ maxPriceCents`。按报价升序、提交时间升序、投标 ID 升序排序，第一名即唯一中标候选人。评审是纯函数，不读时钟、不访问网络、无随机数。
- **公示与定标**：评审后自动进入候选人公示，`publicity_end_at = 公示开始时刻 + 标段公示秒数`。只有本项目所属采购人组织、且服务器时间到达公示截止后才可定标，只能授予评审产生的第一候选人；管理后台也不能改价改人。
- **归档**：已定标或已流标可归档。归档生成包含项目、标段、开标记录、评审结果及归档前审计链头的 JSON 快照，并保存该 JSON 的 SHA-256；归档后业务操作全部被拒绝，重复归档返回原快照。
- **审计**：所有关键动作写全局只追加哈希链（`audit_log` + `audit_chain`），序号连续、`entry_hash = SHA-256(seq, occurredAt, actor, action, entity, detailsJson, prev_hash)`；与业务写入同一事务提交或回滚。`GET /api/audit/verify` 可发现字段篡改、删除尾条、断链并给出断点序号。
- **权限**：`PURCHASER`（采购人经办）、`SUPPLIER`（供应商经办）、`SUPERVISOR`（监管只读）、`EXPERT`（专家，由采购人在草稿阶段分配为评分人或复核人）。项目修改/发布/定标/归档归属采购人组织；投标与担保归属供应商组织；供应商之间只能看自己的回执与担保；审计明细只对项目采购人和监管开放。
- **演示界面**：同源静态 SPA（原生 HTML/CSS/JS，无外部 CDN），带角色演示账号、草稿弹窗、WebCrypto 密封投标、自动刷新、开标/评审结果表、审计时间线、审计链校验。

### 第一阶段未包含、第二阶段已补齐

第二阶段补上了：投标担保（现金保证金/银行保函状态机与通道回调）、担保结算与监管对账、中标候选人与中标结果公告、公示期异议投诉对定标门的阻断、专家独立评分与复核、监管查询/总览/CSV 导出；同时把归档快照升级为 v2，包含新增的公告/担保/异议/专家数据。

第二阶段明确不包含：真实银行/支付网络与真实保函、合同管理、纪检调查与附件材料、多维度加权评分引擎、附件对象存储/分片上传、CA 数字证书/电子签章、企业 SSO、短信通知、多地区复制。

另外四条安全限制必须在上生产前解决：

1. **密封密钥托管是演示级**：当前 RSA 私钥由应用主机上的 `.local/seal-key.pem`（或配置路径）持有，开标服务使用。它能防止数据库/存储被拖库后提前泄露、防止普通接口泄露，但**不能防御同时掌握应用主机和私钥的平台内部人提前解密**。合规级密封需把密钥释放策略移到独立托管方/KMS/HSM/阈值密钥托管，并让时间条件由应用之外的机制强制执行。
2. **认证是演示级 HTTP Basic + BCrypt**，凭据存于浏览器 `sessionStorage`；生产必须替换成统一身份/CA/SSO/短时令牌并强制 HTTPS、补 CSRF/防重放策略。
3. **审计链是“可发现篡改”而非“不可篡改存储”**：生产应让运行时数据库账号对 `audit_log` 仅 `SELECT/INSERT`，定期把链头锚定到可信时间戳/监管方或离线存储；能同时重写全部日志与链头的超级权限仍可造假，需要外部锚点来发现。
4. **模拟担保成功接口没有环境开关**：`POST /api/finance/orders/{orderNo}/simulate-success` 允许订单所属供应商让自己的待处理担保直接生效，仅用于演示/验收；接入真实资金或对外暴露前必须移除该路由，或在网关/访问控制层禁止外部访问。它不能代替真实渠道的签名回调。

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

# 2) 运行自动化测试（真实 MySQL 测试库 jiaoyi_ai_test；91 tests）
mvn test

# 3) 启动本地演示 MinIO（首次会下载固定版本二进制并校验 SHA-256；需要 curl.exe）
#    已有 jiaoyi_ai 库需由 DBA 按顺序执行一次 V004__attachments.sql（见第 7 节）
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\minio-demo.ps1 start

# 4) 启动应用（默认 8080）。也可 mvn -DskipTests package 后 java -jar target\jiaoyi-ai-build-0.1.0-SNAPSHOT.jar
mvn spring-boot:run
```

打开 <http://127.0.0.1:8080>。

> 旧的项目隔离 MySQL 辅助脚本 `scripts/local-mysql.ps1` 仅作为可选工具保留：它默认启动独立的 3307 实例（数据位于 `.local/mysql`），**不再被应用或测试的默认配置使用**，也不是启动本机 3306 服务的方式。生产请由 DBA 用正式账号执行 SQL。

> 附件演示的 `scripts/minio-demo.ps1` 只用于本地：使用官方 GitHub Release 的固定版 Windows
> MinIO/mc 二进制（社区 Docker 镜像现已停止发布），启动 MinIO 于 `127.0.0.1:9000`、控制台
> `127.0.0.1:9001`，数据在 `.local/minio-data`，并创建私有桶 `jiaoyi-attachments`。直连 GitHub
> 慢时可在执行前设置 `JIAOYI_GITHUB_RELEASE_PROXY`（例如 `https://gh-proxy.org/`）；脚本始终
> 校验固定 SHA-256。凭据是演示默认值 `minioadmin`，生产必须覆盖/移除。

### 使用你自己的 MySQL

默认配置已指向 `127.0.0.1:3306`。在全新的 MySQL 上部署时，先按版本顺序执行 `src/main/resources/db/schema/V001__init.sql`、`V002__phase2.sql`、`V003__phase2_hardening.sql`、`V004__attachments.sql`（均可重复执行；**无 Flyway、无 Liquibase、无应用自动建表**）并给应用账号授予 `jiaoyi_ai` / `jiaoyi_ai_test` 的权限，然后按需通过环境变量覆盖：

```
JIAOYI_DB_URL=jdbc:mysql://127.0.0.1:3306/jiaoyi_ai?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true
JIAOYI_DB_USER=...
JIAOYI_DB_PASSWORD=...
JIAOYI_DEMO_ENABLED=true          # 生产必须 false；演示数据初始化会创建以下演示账号
JIAOYI_SEAL_PRIVATE_KEY_PATH=...  # 生产用外部托管的私钥文件/KMS，禁止把私钥提交仓库
JIAOYI_FINANCE_CALLBACK_SECRET=... # 担保通道回调 HMAC 共享密钥；默认值仅用于本地演示
JIAOYI_ATTACHMENT_ENDPOINT=http://127.0.0.1:9000     # 本地演示 MinIO S3 API
JIAOYI_ATTACHMENT_ACCESS_KEY=minioadmin              # 仅演示默认值，生产必须覆盖
JIAOYI_ATTACHMENT_SECRET_KEY=minioadmin              # 仅演示默认值，生产必须覆盖
JIAOYI_ATTACHMENT_BUCKET=jiaoyi-attachments
JIAOYI_REDIS_HOST=127.0.0.1
JIAOYI_REDIS_PORT=6379
JIAOYI_REDIS_PASSWORD=
JIAOYI_ATTACHMENT_MAX_PENDING_BIDS_PER_LOT=3
JIAOYI_RATE_LIMIT_UPLOAD_PER_MINUTE=20
JIAOYI_RATE_LIMIT_COMPLETE_PER_MINUTE=60
JIAOYI_CACHE_ORGANIZATION_TTL_SECONDS=1800
JIAOYI_CACHE_USER_TTL_SECONDS=30
```

本地启动前可用 Docker 启动 Redis：`docker run --name jiaoyi-redis -p 6379:6379 -d redis:7-alpine`；自动化测试使用内嵌 Redis 服务端，不依赖 Docker。应用在 Redis 不可用时仍能启动并降级运行，但限流不生效且缓存直接查库。

本地验证时也可以直接以 `java -jar target\jiaoyi-ai-build-0.1.0-SNAPSHOT.jar --server.port=18080` 启动，然后 `node scripts\smoke-live.mjs http://127.0.0.1:18080` 做真实自动流程冒烟（Node 18+，会等待真实截止时间约 12 秒）。验证附件时，在应用和 MinIO 都启动后运行 `node scripts\attachments-smoke.mjs http://127.0.0.1:18080`（会等待真实截止时间约 20 秒）。

### 演示账号

`app.demo.enabled=true` 且数据库为空时自动创建（登录页可点击填入）。生产必须 `JIAOYI_DEMO_ENABLED=false`。

| 角色 | 账号 | 密码 | 组织 |
|---|---|---|---|
| 采购人经办 | `buyer` | `Buyer@12345` | 示例采购单位 |
| 供应商甲 | `supplier_a` | `Supplier@12345` | 甲供应商有限公司 |
| 供应商乙 | `supplier_b` | `Supplier@12345` | 乙供应商有限公司 |
| 供应商丙 | `supplier_c` | `Supplier@12345` | 丙供应商有限公司 |
| 监管（只读） | `supervisor` | `Supervisor@12345` | 示例监管单位 |
| 评分专家一/二/三 | `expert1` / `expert2` / `expert3` | `Expert@12345` | 示例评审专家库 |
| 复核专家 | `expert_reviewer` | `Expert@12345` | 示例评审专家库 |

### 三分钟走一遍

1. `buyer` 登录 → 新建采购项目 → 填名称、最高限价（元）、公示期（可先填 5–10 秒）、截止时间（本地时间，至少留出几十秒）→ 保存草稿 → 发布招标。

    （项目里的公示期，是自动评审产生第一中标候选人之后、采购人正式定标之前的“中标候选人公示等待期”。第二阶段起，公示期内的未决/成立异议投诉会真实阻断定标。）
2. 换浏览器隐私窗口或无痕窗口分别用 `supplier_a`、`supplier_b`、`supplier_c` 登录 → 打开项目 → 在“提交密封投标”填写报价（比如 8500、8000、12000；最高限价 10000）→ 点击“加密并提交密封投标”。`supplier_a` 可再提交一次 8300，页面显示版本 v2，旧版本保留但不参与开标。开标前页面和接口都看不到任何人报价。
3. 回到 `buyer` 窗口，到点后点击“刷新状态”（或等页面轮询）：应看到自动开标记录、评审结果（甲 8300 为第一中标候选人、丙 12000 超过最高限价无效）、候选人公示。
4. 公示期未满时按钮是“公示期未满”；期满后变为可点击的“公示期满 · 确认定标”。点击定标 → 点击归档 → 查看归档快照 SHA-256、审计时间线和“全局审计链有效”。
5. 用 `supervisor` 登录可查看总览、按状态/关键词/时间筛选标段、导出 CSV、提交通道对账，并查看审计时间线与校验全局审计链；不能创建、投标、定标或归档。

第二阶段演示补充：

1. **担保**：新建草稿时填投标担保金额（元）> 0 并发布 → 供应商打开标段，在“投标担保与结算”中申请现金保证金/银行保函 → 页面在申请成功后自动调用 `POST /api/finance/orders/{orderNo}/simulate-success`，服务端按真实渠道同样的 Hmac 规范生成签名并回发 `ORDER_SUCCEEDED` 回调，担保随即“已生效”，可以提交新的密封投标。自动调用失败时，在待处理的激活订单行点击“模拟渠道成功”重试；也可继续用 `scripts/finance-callback.mjs` 或真实通道按同样规范回调。定标后落标人的退还/解除单自动生成；`AWARDED` 后归档前采购人可没收中标担保；归档前未没收则归档自动生成中标人的退还/解除单。
2. **专家评审**：新建草稿选择评审规则 `EXPERT_SCORE_V1`，在专家面板确认 3 名评分专家 + 1 名复核人 → 发布、供应商投标、到期自动进入“专家评审” → 分别用 `expert1`、`expert2`、`expert3` 在任务面板提交独立评分 → 用 `expert_reviewer` 查看全部评分后确认或退回；确认后才生成排名、候选人和公示。
3. **公告与异议**：公示开始后页面显示候选人公告，供应商可在公示期提交异议/投诉；案件未决或成立时采购人的定标按钮被禁用；采购人处理异议/监管处理投诉为“驳回”后解除阻断，认定“成立”后只能终止采购并归档。
4. **对账**：监管在列表页展开“通道对账”，提交 `channel/asOf/lines` JSON 或调用 `POST /api/finance/reconciliations`，查看匹配、金额不符、状态不符、仅内部、仅外部五类差异。

附件演示（演示级 MinIO）：

1. 运行 `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\minio-demo.ps1 start`；它会在
   `.local/minio-data` 启动 MinIO（S3 `http://127.0.0.1:9000`、控制台 `http://127.0.0.1:9001`）并
   创建私有桶 `jiaoyi-attachments`。已有 `jiaoyi_ai` 库要先执行一次 `V004__attachments.sql`。
2. `buyer` 新建草稿 → 在详情顶部“招标文件”上传 PDF/DOCX/XLSX/ZIP/图片（单个 ≤100MB）→ 发布。
   发布后招标文件冻结，只可下载；草稿内有仍未 complete 的上传时发布会返回 409。
3. `supplier_a` 在“提交密封投标”选择一个“投标文件”（可选，单个 ≤100MB），提交时浏览器先用
   AES-256-GCM 加密文件，再直传 MinIO；文件密钥随原有 RSA 密封信封提交。开标前列表/下载不会返回
   密钥或下载凭证；重复提交新版本需要重新上传附件，旧版本及其附件记录仍保留。
4. 到点自动开标后，采购人/监管/本标段分配专家/提交该投标的供应商会看到“投标文件”列表和“下载并解密”，
   其他供应商 403。下载后浏览器解密并校验 SHA-256；摘要不一致会拒绝保存。演示级限制：不做分片上传、
   断点续传、病毒扫描、隔离区、对象锁或外部 KMS。
5. 真实 MinIO 冒烟：`node scripts\attachments-smoke.mjs http://127.0.0.1:18080`（应用和 MinIO 已启动；
   需要演示账号）。2026-12-23 本机已跑通：`ATTACHMENTS SMOKE OK — lot #20`。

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
- 金额、状态、投票记录、审计用 Hikari `TRANSACTION_READ_COMMITTED`；一致性阅读使用锁定读。InnoDB 行锁是正确性来源，不用 Redis 锁。Redis 只用于附件接口限流（ZSET + Lua 滑动窗口）与组织名称、用户查询的读缓存，不承担一致性或分布式锁；Redis 不可用时，限流 fail-open、缓存回退 MySQL。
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

### 3.8 资金与保函（第二阶段）

- 标段扩展表 `lot_extension.bid_bond_cents` 冻结担保要求，缺省 0；发布后不能修改。供应商只能按标段要求金额申请 `CASH`（现金保证金，`PAY` 通道）或 `GUARANTEE`（银行保函，`BANK` 通道），不能自定金额。
- 担保状态机：`PENDING`（待生效）→ `ACTIVE`（已生效）→ `RELEASED`（已退还/解除）或 `FORFEITED`（已没收）；激活失败进入 `FAILED`。投标新写入要求 `ACTIVE` 且未过期的担保；相同 `Idempotency-Key` + 相同信封的既有回执重放仍先返回原回执，不受后来担保已退还影响。
- 回调地址为 `POST /api/finance/callbacks/{PAY|BANK}`，需要 `X-Finance-Event-Id`、`X-Finance-Timestamp`（Unix 秒）、`X-Finance-Signature`。签名原文是 `timestamp + "\n" + channel + "\n" + eventId + "\n" + rawBody` 的 HMAC-SHA256 小写 hex；密钥为 `app.finance.callback-secret`（环境变量 `JIAOYI_FINANCE_CALLBACK_SECRET`），默认值仅供本地演示。新事件要求时间戳在 300 秒内；同一渠道同一事件 ID 的相同原文原样重放首次保存的状态码与响应体，不重复改状态、不重复写审计；同事件不同原文返回 409。
- 页面模拟成功：`POST /api/finance/orders/{orderNo}/simulate-success` 仅允许订单所属组织的 `SUPPLIER` 调用，且订单用途必须为 `ACTIVATE`（其他供应商 403 `ORDER_FORBIDDEN`，非激活订单 409 `ORDER_NOT_ACTIVATABLE`）。接口从订单读取 `channel`、`amountCents` 与 `orderNo`，按上面的签名规范生成 `ORDER_SUCCEEDED` 报文和 `X-Finance-*` 头，通过 `RestClient` 真正 `POST` 到 `app.finance.callback-base-url`（默认 `http://127.0.0.1:${server.port:8080}`，可用 `JIAOYI_FINANCE_CALLBACK_BASE_URL` 覆盖）下的 `/api/finance/callbacks/{channel}`，并原样返回回调的状态码与 JSON 响应体。订单已终态时回调按既有规则返回 `200 IGNORED`（`applied=false`），不重复迁移、不重复写审计；回调地址不可达时返回 `502 SIMULATED_CALLBACK_FAILED`，订单保持 `PENDING`。自回发使用 Spring Boot 自动配置的 `RestClient`，连接/读取超时默认 2 秒 / 10 秒（可用 `spring.http.client.connect-timeout`、`spring.http.client.read-timeout` 调整）；读超时可能发生在回调已生效但响应未返回时，刷新详情或点击重试即可，终态重试按 `IGNORED` 幂等处理。**按当前需求该接口所有环境可用：任何供应商都能让自己的待处理担保直接生效，只用于模拟渠道成功，不代表真实到账；接入真实资金前必须移除或禁用该路由。**
- 结算：定标后自动为未中标且 `ACTIVE` 的担保创建 `REFUND`/`RELEASE` 订单；归档前为剩余 `ACTIVE` 担保创建同类订单；`AWARDED` 后归档前采购人可对中标担保发起 `FORFEIT`。`LifecycleWorker` 每轮追加补偿 `settleTerminalLots()`，处理归档后才到达的激活回调及失败的结算重试。数据库用 `finance_order.pending_guard` 生成列唯一索引保证一笔担保至多一笔 `PENDING` 结算单。
- 对账：`POST /api/finance/reconciliations`（仅监管）提交 `channel`、`asOf`、`lines[{orderNo,amountCents,status,externalTradeNo,occurredAt}]`，按 `orderNo` 匹配并分类为 `MATCHED`、`AMOUNT_MISMATCH`、`STATUS_MISMATCH`、`INTERNAL_ONLY`、`EXTERNAL_ONLY`；金额不一致优先于状态不一致，重复订单号整批拒绝。批次保存汇总和逐笔 JSON，`GET /api/finance/reconciliations/{id}` 回读。
- 本地手动模拟通道回调（脚本仍可用于任何回调类型；页面申请担保后的成功回调已自动走新接口）：

  ```powershell
  # baseUrl、通道、订单号、金额（分）、事件类型、外部流水号
  node scripts\finance-callback.mjs http://127.0.0.1:8080 PAY FO-你的订单号 50000 ORDER_SUCCEEDED EXT-001

  # 或调用新接口重试（订单所属供应商的 Basic 凭据；页面申请成功后会自动调它）
  curl.exe -u supplier_a:Supplier@12345 -X POST http://127.0.0.1:8080/api/finance/orders/FO-你的订单号/simulate-success
  ```

  该脚本从 `JIAOYI_FINANCE_CALLBACK_SECRET` 读取共享密钥（未设置时使用默认本地演示值），不会把密钥发送到浏览器。

### 3.9 公告、异议与投诉（第二阶段）

- 候选人公示开始时同事务生成 `CANDIDATE_PUBLICITY` 公告；定标时生成 `AWARD_RESULT` 公告。公开查询 `GET /api/public/announcements` 无需登录，只返回公告快照正文。
- 参与本标段投标的供应商可在 `PUBLICITY` 且公示期未终止前提交 `OBJECTION`（采购人处理）或 `COMPLAINT`（监管处理）；案件提交、处理都与定标一起先锁标段行。案件 `OPEN` 或 `UPHELD` 计入定标阻断，`awardable` 返回 false，`award` 返回 409 `AWARD_BLOCKED_BY_OBJECTION`；只有 `REJECTED` 解除阻断。
- 存在 `UPHELD` 案件时采购人只能 `POST /api/lots/{id}/terminate` 终止采购进入 `FAILED`，同事务为所有 `ACTIVE` 担保创建退还/解除订单，再归档；不能直接定标，其他状态下也不能终止。

### 3.10 专家独立评分与复核（第二阶段）

- 可选规则 `EXPERT_SCORE_V1`；采购人在 `DRAFT` 通过 `PUT /api/lots/{id}/expert-panel` 指定 3 名不同启用 `EXPERT` 评分专家和 1 名与他们不同的复核专家，发布时再次核验；缺面板不允许发布。`GET /api/expert-users` 返回启用专家列表。
- worker 在 `OPENED` 按规则分流：专家标段进入 `EXPERT_REVIEW`（第一轮 `PENDING`），无有效投标则流标；最低价标段保持原 `OPENED → EVALUATED/FAILED` 路径。
- 每名评分专家对全部有效投标提交一次 0–100 整数分；不能缺少/重复/对无效投标评分；本轮提交不可修改。评分专家始终只能看自己的 `myScores`，`allScores` 固定为 null。3 人全部提交后进入 `READY`；复核人可 `return`（原轮保留、产生下一轮 `PENDING`）或 `confirm`（按总分、报价、提交时间、投标 ID 生成 `evaluation_result` 与候选人）。审计 `EXPERT_SCORES_SUBMITTED` 只记录轮次/专家/数量，不记原始分值。

### 3.11 监管查询与导出（第二阶段）

- 仅 `SUPERVISOR` 可访问 `GET /api/supervision/summary`、`GET /api/supervision/lots?status=&keyword=&from=&to=&page=&size=`、`GET /api/supervision/lots/export.csv`、`GET /api/supervision/audit/export.csv`。列表按标段创建时间 UTC 闭区间筛选，`size` 上限 100。
- 标段 CSV 与审计 CSV 均带 UTF-8 BOM、CRLF 行尾，正确转义逗号/双引号/换行，对以 `=`、`+`、`-`、`@`、制表符或回车开头的单元格前置单引号防公式注入。

### 3.12 归档快照 v3 与阶段边界

- 归档快照版本为 `3`，在 v2 字段（`announcements`、`financeBonds`、`financeOrders`、`objectionCases`、`expertReviews`、`expertScores`）基础上增加 `attachments`（仅元数据，不含文件密钥/IV/对象键）；摘要仍按持久化 JSON 原文字节 SHA-256 计算。快照是“归档时点”版本：交易主数据不可修改，但归档后到达的担保/订单回调仍会更新担保与订单并追加全局审计。
- 担保通道、专家评审与对账在本阶段是真实数据库状态机 + 签名回调/外部对账单模拟，不连接真实银行或支付机构；专家评分规则为固定单值 0–100 总分，不包含多维度权重配置。

### 3.13 附件（演示级 MinIO）

- 新增 `V004__attachments.sql` 的 `attachment` 表只存元数据（原文件名、MIME、明文大小、SHA-256、对象键、归属、状态、投标版本）；文件字节只进 MinIO，私有桶 `jiaoyi-attachments`，不提供公开 URL。
- 招标文件：`POST /api/lots/{id}/attachments`（`kind=TENDER`，采购人、仅草稿，≤10 个）→ 浏览器预签名 POST 直传 → `POST /api/attachments/{id}/complete`（校验对象大小并复制到最终键）→ 发布后冻结。`publish` 遇到 `PENDING` 招标附件会拒绝。
- 上传防滥用与清理：预签名 POST 策略绑定对象键、Content-Type 与精确的 `content-length-range`（投标文件为明文字节数 + 16 字节），MinIO 在接收请求体前拒绝超限上传；超过 `app.attachments.pending-expire-seconds`（默认 900 秒）仍未确认的 `PENDING` 记录由定时任务置为 `DELETED` 并删除暂存对象，`staging/` 前缀另由 MinIO 生命周期规则（1 天过期）兜底回收。
- 限流与缓存：创建上传意图每用户默认 20 次/分钟、确认上传默认 60 次/分钟（Redis ZSET + Lua 滑动窗口，超限返回 429 与 `Retry-After`）；每供应商每标段最多保留 3 个 `PENDING` 投标上传意图（标段行锁内计数，超限 409）。组织名称（默认 1800 秒 TTL）与按用户名查询用户（默认 30 秒 TTL，禁用/改密最多延迟一个 TTL 生效）走 Redis 读缓存，故障时自动回退 MySQL。
- 投标文件：供应商在投标期上传（`kind=BID`，单个 ≤100MB，需先 `complete` 为 READY），浏览器用独立 AES-256-GCM 密钥加密整个文件，明文 SHA-256、大小、文件名登记在服务端；文件密钥与 IV 放进原有加密报价 JSON 的 `attachment` 字段（`{id,key,iv}`），提交投标时信封外再带 `attachmentId`，事务里将附件 `READY → BOUND` 并绑定 `bid_revision_id`。幂等指纹包含 `attachmentId`，无附件旧请求的指纹与响应保持兼容。
- 开标只处理当前版本：`BidPayloadCodec` 严格校验 `attachment`（id 正整数、key 32 字节、iv 12 字节、无未知字段）；`OpeningService` 核对绑定附件与载荷描述一致后 `BOUND → OPENED`，写入 `file_key`/`file_iv`，附件缺失或不匹配的投标记 `INVALID`。开标不访问 MinIO。
- 下载：`GET /api/attachments/{id}/download` 每次重新鉴权并返回 300 秒有效的预签名 GET 地址与（仅 BID 开标后）`fileKey`/`iv`/`sha256`。招标文件沿用标段详情可见性；投标文件只允许 `SUPERVISOR`、项目采购人、本标段已分配评分/复核专家、附件所属供应商，且需开标后 `OPENED` 状态。浏览器解密后核对 SHA-256，错误密钥或篡改密文会被 GCM 拒绝。
- 演示边界：只做单文件预签名直传，**不做分片/断点续传、病毒扫描、quarantine、对象锁、外部 KMS**；生产前必须补充这些能力。`scripts/minio-demo.ps1` 下载固定版本的官方 GitHub Release Windows 二进制并校验 SHA-256，不依赖当前已停止发布的社区 Docker 镜像；`scripts/attachments-smoke.mjs` 用 Node WebCrypto 跑真实 MinIO 链路的冒烟。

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
| `POST /api/lots/{id}/bids`，请求头 `Idempotency-Key` | 供应商 | 提交/替换密封投标，返回回执；请求体可选 `attachmentId` 绑定 READY 投标附件 |
| `POST /api/lots/{id}/bids/withdraw` | 供应商 | 截止前撤回当前投标 |
| `POST /api/lots/{id}/attachments` | 采购人（TENDER，仅草稿）/ 供应商（BID，仅投标期） | 创建上传意图，返回预签名 POST 地址、必需表单字段（`uploadFields`）与过期时间；超每用户额度返回 429 + `Retry-After` |
| `POST /api/attachments/{id}/complete` | 上传人（同组织） | 确认对象已上传，校验大小并置 READY（幂等）；超每用户额度返回 429 + `Retry-After` |
| `DELETE /api/attachments/{id}` | 采购人本人组织 | 仅草稿期招标文件；发布后拒绝 |
| `GET /api/lots/{id}/attachments` | 有标段查看权限的登录用户 | 返回附件元数据（不含对象键/密钥/IV）；投标文件按角色授权 |
| `GET /api/attachments/{id}/download` | 有权限的登录用户 | 短时下载地址、明文 SHA-256、加密标记；投标文件开标后返回 `fileKey`/`iv` |
| `GET /api/audit/verify` | 采购人/监管 | 校验全局审计链 |
| `POST /api/lots/{id}/bonds` | 供应商 | 申请现金保证金/银行保函（金额取标段要求） |
| `GET /api/lots/{id}/bonds` | 供应商本人/采购人本人/监管 | 查询担保与订单状态 |
| `POST /api/lots/{id}/bonds/{bondId}/forfeit` | 采购人本人 | `AWARDED` 后、归档前对中标担保发起没收 |
| `POST /api/finance/callbacks/{PAY\|BANK}` | 公开，Hmac 验签 | 担保生效/退款/解除/没收回调，事件幂等 |
| `POST /api/finance/orders/{orderNo}/simulate-success` | 订单所属供应商 | 模拟渠道发送签名 `ORDER_SUCCEEDED` 回调：仅 `ACTIVATE` 订单，原样透传回调响应，所有环境可用 |
| `POST /api/finance/reconciliations`、`GET .../{id}` | 监管 | 导入对账批次 / 回读批次 |
| `GET /api/public/announcements`、`GET .../{id}` | 公开 | 候选人公示与中标结果公告 |
| `GET /api/lots/{id}/objections` | 监管/项目采购人/提交供应商 | 异议投诉列表 |
| `POST /api/lots/{id}/objections` | 参与投标的供应商 | 公示期提交异议或投诉 |
| `POST /api/objections/{caseId}/decision` | 异议：项目采购人；投诉：监管 | 驳回或认定成立 |
| `POST /api/lots/{id}/terminate` | 项目采购人 | 存在成立案件时终止采购进入流标 |
| `GET /api/expert-users` | 采购人/监管 | 启用专家库 |
| `PUT /api/lots/{id}/expert-panel` | 采购人本人 | 仅草稿配置 3 名评分 + 1 名复核专家 |
| `GET /api/lots/{id}/expert-review` | 分配专家/监管/项目采购人 | 评审轮次、进度与按角色可见的评分 |
| `POST /api/lots/{id}/expert-scores` | 分配评分专家 | 一次性提交本轮全部有效投标评分 |
| `POST /api/lots/{id}/expert-review/{roundNo}/return` | 复核专家 | `READY` 轮退回并开启下一轮 |
| `POST /api/lots/{id}/expert-review/confirm` | 复核专家 | `READY` 轮确认并产生评审结果 |
| `GET /api/supervision/summary`、`GET .../lots` | 监管 | 总览与组合查询分页 |
| `GET /api/supervision/lots/export.csv`、`GET .../audit/export.csv` | 监管 | 导出标段台账 / 审计日志 CSV |

示例（较完整的真实流程脚本）：`scripts/smoke-live.mjs`，已经用 Node 的 WebCrypto 与运行中的应用验证通过，包含：4 次密封提交（A 两版）、开标前响应无价格、真实到点自动开标/评审/公示、提前定标 409、期满定标、归档、监管校验审计链。

## 5. 自动化验证

命令（真实 MySQL 5.7.30，数据库 `jiaoyi_ai_test`，端口 3306；确保本机 MySQL 服务已运行）：

```powershell
mvn test
```

2026-12-19 本机 `mvn test` 结果：**Tests run: 61, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS**（真实 MySQL 5.7.30）。`mvn -DskipTests package` 产出可执行 `target\jiaoyi-ai-build-0.1.0-SNAPSHOT.jar`。第一阶段 32 个用例全部保留并与新用例一起通过。

2026-12-20 新增模拟成功回调后本机 `mvn test` 结果：**Tests run: 70, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS**（真实 MySQL 5.7.30）。

2026-12-23 新增演示级 MinIO 附件后本机 `mvn test` 结果：**Tests run: 91, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS**（真实 MySQL 5.7.30，29 个测试类）。

| 测试类 | 数量 | 验证点 |
|---|---:|---|
| `LowestPriceEvaluatorTest` | 4 | 最低价与排名；限价含等于、超限/非法无效；同价按提交时间再按 bidId；无有效报价流标 |
| `LotStatusTest` | 3 | 允许迁移矩阵；越过阶段禁止；披露标志随阶段 |
| `SealCodecTest` | 4 | 加解密往返；篡改密文被 GCM 拒绝；错密钥是系统错误；坏形状/超大小拒绝 |
| `BidPayloadCodecTest` | 3 | 合法载荷规范化；未知字段/小数/缺失/非对象拒绝；边界校验（附件描述新增 2 个见下表） |
| `TenderingFlowIntegrationTest` | 1 | MockMvc 真实 HTTP 全流程：权限、草稿/发布冻结、密封提交、重放、重提、截止拒绝、开标/评审/公示/定标/归档、审计链校验 |
| `BidDeadlineIntegrationTest` | 1 | deadline−1ms 接受、deadline 整点拒绝且回滚无残留；截止前不得开标；重放回执不变 |
| `ConcurrencyIntegrationTest` | 3 | 6 并发同 key 只一个版本/一条审计；不同供应商并发全部接受且每供应商只有最新版参与；5 并发开标/评审/公示各只迁移一次 |
| `EdgeCasesIntegrationTest` | 3 | 撤回→重提版本；篡改密文在开标记无效而不阻塞他人；只有撤回投标导致 FAILED 且可归档不可定标 |
| `AuditTamperIntegrationTest` | 3 | 改字段、删除尾条、重算本条哈希都会断链并被定位 |
| `AuditConcurrencyIntegrationTest` | 1 | 另一事务持续追加审计的同时反复校验，不再因 READ COMMITTED 下两次读的间隙误报断链（`verify()` 使用 REPEATABLE_READ 一致性快照） |
| `WebSurfaceIntegrationTest` | 3 | 静态 SPA 可公网读取、不存在静态资源 404；公钥不含私钥；业务 API 未登录 401；第二阶段 SPA 与附件上传/解密入口存在 |

第二阶段新增用例：

| 测试类 | 数量 | 验证点 |
|---|---:|---|
| `Phase2FoundationTest` | 2 | V002 九张表存在；EXPERT 角色、EXPERT_REVIEW 状态与披露边界 |
| `FinanceSignatureTest` | 1 | 回调 HMAC 稳定、任一字段/密钥篡改验签失败 |
| `FinanceBondIntegrationTest` | 6 | 担保申请/投标准入、幂等回执不误伤、保函有效期、验签/时间窗、事件重放与冲突、失败激活不可投、终态不被迟到失败反转、超长字段/跨渠道拒绝、并发同事件只生效一次 |
| `FinanceSettlementIntegrationTest` | 3 | 定标退还落标、没收窗口、归档退还、失败补偿与并发唯一、归档后迟到激活仍可结算 |
| `FinanceReconciliationIntegrationTest` | 2 | 五类对账结果、金额优先、重复行拒绝、权限、未来订单排除 |
| `FinanceSimulatedSuccessIntegrationTest` | 6 | 模拟成功接口经现有验签回调激活（现金/保函）、订单归属与角色校验、非激活订单拒绝、终态重放幂等、匿名 401 |
| `FinanceCallbackSenderTest` | 3 | 回调地址不可达映射 502；回调 4xx 响应原样透传；回调挂起时读取超时并映射 502 |
| `ObjectionAwardGateIntegrationTest` | 3 | 公示期案件阻断定标、驳回解除、成立后只能终止并触发担保退款、角色/投标人/时间边界 |
| `AnnouncementIntegrationTest` | 1 | 候选人/中标公告只在提交后公开、无泄露字段、草稿不生成 |
| `ExpertScoreRankerTest` | 2 | 总分→报价→提交时间→投标 ID 的稳定排序 |
| `ExpertReviewIntegrationTest` | 3 | 面板校验与身份隐藏、独立评分可见性、覆盖/范围/重复提交、复核退回新轮、确认排名、重复确认防重、无有效投标仍固化无效结论 |
| `CsvWriterTest` | 2 | CSV 转义、BOM/CRLF、公式注入前缀防护 |
| `SupervisionIntegrationTest` | 3 | 监管总览/筛选/分页/权限、CSV 导出安全、归档快照 v3 与附件元数据摘要 |

2026-12-23 附件新增用例（21 个）：

| 测试类 | 数量 | 验证点 |
|---|---:|---|
| `TenderAttachmentIntegrationTest` | 7 | 招标文件上传意图/直传/complete、发布冻结、待完成时禁止发布、草稿删除、元数据/角色校验、大小不一致、PENDING 对采购人可见可取消 |
| `BidAttachmentIntegrationTest` | 7 | 投标期上传、GCM 密文长度、提交绑定与幂等重放、他人/未就绪/不存在附件拒绝、换附件重放冲突、新版本附件、PENDING 意图上限 |
| `BidAttachmentOpeningIntegrationTest` | 6 | 密封载荷附件描述、开标校验与密钥落库、不匹配判无效、开标前禁止下载、列表脱敏、授权下载与撤回版本 |
| `BidPayloadCodecTest`（新增 2 个） | +2 | 合法附件描述规范化；非法 key/iv/ID/未知字段/数组/null 拒绝 |

2026-12-23 Redis 新增用例：`RedisRateLimiterTest` 3 个、`RedisCacheIntegrationTest` 2 个、`RedisJsonCacheTest` 1 个、`AttachmentRateLimitIntegrationTest` 2 个、`AttachmentCleanupIntegrationTest` 3 个、`MinioAttachmentStorageTest` 1 个，`BidAttachmentIntegrationTest` 增加 PENDING 上限 1 个；全量 `mvn test` 通过。

除自动化测试外，本次还做了两项实机验证（日志在 `.local/`，已被 git 忽略）：

- **Node WebCrypto 冒烟**：`node scripts/smoke-live.mjs http://127.0.0.1:18080` → `SMOKE OK — archived lot #1`；打印的最低报价胜出、超限无效、真实定时状态变化、提前定标 409、归档快照 SHA-256 和全局审计有效。
- **无头 Edge 页面冒烟**：用 Playwright Core 驱动本机 Edge，实际点击登录、新建草稿、发布、三个供应商无痕上下文 WebCrypto 投标（A 两版）、等待自动流程、在公示期满后定标、归档、查看审计时间线和全局校验，输出 `UI SMOKE OK` 且无页面错误或非预期控制台错误。

第二阶段在 2026-12-19 又用真实打包应用（18080 端口、本机 MySQL）复验：原有 `UI SMOKE OK` 仍然通过；新增无头 Edge 点击脚本覆盖专家面板创建、两名供应商投标、三名专家独立评分、复核确认、采购人驳回异议后定标、监管筛选/CSV 下载/对账，以及现金担保申请→验签回调→担保生效后投标→银行保函申请；两次均无页面/控制台错误，输出 `PHASE2 UI SMOKE OK`、`PHASE2 FINANCE UI SMOKE OK`。`scripts/finance-callback.mjs` 亦对真实待处理银行保函订单返回 200 且担保 `ACTIVE`。

2026-12-23 使用真实打包应用（18080 端口、本机 MySQL `jiaoyi_ai`）与本地 MinIO `RELEASE.2025-09-07T16-13-09Z` 完成附件冒烟：
`node scripts\attachments-smoke.mjs http://127.0.0.1:18080` 输出 `ATTACHMENTS SMOKE OK — lot #20`；修复评审发现后重打包复验输出 `ATTACHMENTS SMOKE OK — lot #21`。验证了招标/投标附件预签名直传、投标文件 AES-GCM 加密与密封绑定、开标前不暴露密钥、自动开标后采购人解密并校验 SHA-256、其他供应商 403 以及篡改密文被拒绝。MinIO 中该标段招标文件 49 字节、投标文件 65 字节（49 字节明文 + 16 字节 GCM 标签），桶 `jiaoyi-attachments` 为 private。本机需先对 `jiaoyi_ai` 执行一次 `V004__attachments.sql`（应用不自动建表）。

## 6. 目录结构

```
jiaoyi-ai-build/
├─ pom.xml                               JDK 17 / Spring Boot 3.5.15 / MyBatis-Plus 3.5.17 / MySQL Connector/J 8.0.33
├─ README.md
├─ docs/
│  ├─ 主流程与数据表对应关系.md               主流程各阶段用到的表与反查清单
│  ├─ superpowers/plans/2026-12-18-phase1-mvp.md   第一阶段实现计划
│  ├─ superpowers/plans/2026-12-19-phase2-governance.md  第二阶段实现计划
│  ├─ superpowers/specs/2026-12-19-phase2-governance-design.md  第二阶段设计
│  ├─ superpowers/specs/2026-12-20-finance-simulated-success-callback-design.md  模拟担保成功回调接口设计
│  ├─ superpowers/plans/2026-12-20-finance-simulated-success-callback.md  对应实现计划
│  ├─ superpowers/specs/2026-12-22-attachments-minio-design.md  演示级 MinIO 附件设计
│  ├─ superpowers/plans/2026-12-22-attachments-minio.md  附件实现计划
│  └─ screenshots/                      无头 Edge 实机截图（登录、密封、公示结果、归档审计）
├─ scripts/
│  ├─ local-mysql.ps1                   可选：项目隔离 MySQL（3307）启停 + 幂等执行版本化 SQL
│  ├─ smoke-live.mjs                    真实服务 + Node WebCrypto 端到端冒烟
│  ├─ minio-demo.ps1                    本地演示 MinIO 启停 + 私有桶初始化（固定版二进制）
│  ├─ attachments-smoke.mjs             真实 MinIO 附件冒烟（加密直传、开标后解密校验）
│  └─ finance-callback.mjs              本地生成 Hmac 签名担保回调（密钥只从环境变量读取）
└─ src/
   ├─ main/java/com/jiaoyi/
   │  ├─ common/                        TimeSource（DbTimeSource）、异常/错误响应、哈希
   │  ├─ config/SecurityConfig.java     无状态 HTTP Basic、角色权限、方法安全
   │  ├─ auth/ bootstrap/               用户、演示数据
   │  ├─ project/ lot/                  项目草稿/发布、标段状态与行锁 SQL
   │  ├─ bid/                           WebCrypto 兼容信封加解密、载荷校验、BidService 幂等提交/撤回
   │  ├─ opening/ evaluation/           开标、最低价纯函数评审、结果持久化
   │  ├─ attachment/                   附件元数据、MinIO 端口与实现、授权下载
   │  ├─ finance/                       担保状态机、回调验签幂等、结算补偿、对账
   │  ├─ announcement/ objection/       公告快照、异议投诉与定标阻断
   │  ├─ expert/                        专家面板、独立评分、复核退回与排名
   │  ├─ supervision/                   监管查询统计与安全 CSV 导出
   │  ├─ lifecycle/ archive/            公示、定标、自动 worker、归档快照
   │  ├─ audit/                         append-only SHA-256 哈希链
   │  ├─ persistence/                   MyBatis-Plus 实体、BaseMapper、显式 SQL Mapper 与 UTC 时间类型处理器
   │  └─ web/                           REST 控制器、DTO、角色化查询投影
   ├─ main/resources/
   │  ├─ application.yml                端口 8080、DB/演示/密钥/任务配置
   │  ├─ db/schema/V001__init.sql       第一阶段表结构
   │  ├─ db/schema/V002__phase2.sql     第二阶段新增九张表（含唯一约束生成列）
   │  ├─ db/schema/V003__phase2_hardening.sql  回调事件键大小写敏感加固
   │  ├─ db/schema/V004__attachments.sql  附件元数据表（文件字节在 MinIO）
   │  └─ static/                        index.html、app.js、styles.css（无外部 CDN）
   └─ test/
      ├─ resources/application-test.yml 测试库、测试 profile 幂等执行同一 SQL 脚本、禁用调度与演示数据
      └─ java/com/jiaoyi/...             单元测试、真实 MySQL 集成/并发测试、测试时钟
```

## 7. 数据库与运维约束

- **不使用 Flyway/Liquibase**。变更做法：新增 `src/main/resources/db/schema/V002__phase2.sql`、`V003__phase2_hardening.sql`、`V004__attachments.sql` 等纯 SQL，先评审、在测试库演练、由 DBA/发布流程按版本顺序执行并留执行记录；生产 `spring.sql.init.mode=never`，应用不自动建表/改表。测试 profile 为让 91 个自动化测试自初始化，按顺序幂等执行 `V001__init.sql`、`V002__phase2.sql`、`V003__phase2_hardening.sql`、`V004__attachments.sql`。
- **附件只存元数据**：`attachment` 表不保存文件字节/路径以外的磁盘副本；对象键由服务端随机生成，最终键不包含原文件名。本地 MinIO 数据在 `.local/minio-data`；此目录与下载的演示二进制均在 `.gitignore` 的 `.local/` 下。生产前要换成受管对象存储、独立密钥与访问策略，并补分片/病毒扫描/对象锁。
- 金额一律 `BIGINT` 分；时间一律 UTC `DATETIME(3)`，JVM 用 `Instant`/UTC `LocalDateTime`；JDBC 连接 `serverTimezone=UTC`，MyBatis-Plus 通过 `UtcInstantTypeHandler` 按 UTC 读写时间。
- 关键 SQL 的兼容性：使用 `LOCK IN SHARE MODE`（5.7/8.0 均支持）、`ON DUPLICATE KEY UPDATE`、普通 `FOR UPDATE`，**未使用** `SKIP LOCKED` 或窗口函数。测试机器 MySQL 5.7.30；生产推荐 MySQL 8.0。
- 生产建议：独立运行时数据库账号只授予业务所需权限（审计日志只 `SELECT, INSERT`）；开启备份/PITR；把定时任务告警接入监控；HTTPS 终止与 WAF；限制上传/请求大小；日志脱敏（当前未记录请求体，报价明文从不到服务端直到开标内存处理）。
- 本次没有做压测/容量基准；并发测试证明的是争用下的状态与幂等正确性（6 并发重试、5 并发状态迁移），不代表生产 QPS/持久容量。

## 8. 建议的下一步

按之前定的节奏：**先打牢这条线，再扩能力**。

1. 第二阶段已完成：资金与保函（保证金/保函状态机、回调验签幂等、对账）；公告与异议投诉（公示期异议对定标门的影响）；专家评审（独立评分/复核）；监管查询与导出。后续需替换真实银行/支付通道并接入独立密钥托管、电子签章与统一身份。
2. 附件招标文件/投标文件（**2026-12-23 已完成演示级 MinIO 闭环**）：预签名直传、加密信封同时封装对象密钥、私有桶、授权下载解密均已在 `V004` 和 §3.13 落地。生产化还差：分片/断点续传、病毒扫描与隔离区、对象锁/WORM、外部 KMS、存储配额与运维监控；当前不把附件字节放进数据库。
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
