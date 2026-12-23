# 基于 MinIO 的附件存储设计（演示级）

日期：2026-12-22  
状态：已获用户确认，可进入实现
基线：第一、二阶段已完成；本设计只服务近期演示与功能验证，不替代生产化加固。
建造者检查：2026-12-22 由独立子代理完成检查，没有剩下重要问题。

## 1. 意图与成功标准

项目已有密封投标、开标、评审、公示、定标与归档主线，但还没有招标文件、投标文件。近期先用本地 MinIO 补齐“附件”这条演示链路：

1. 采购人能在草稿阶段上传招标文件，发布后冻结；有该标段查看权限的登录用户可以下载。
2. 供应商能在投标期给投标版本附上一个投标文件；文件在浏览器内加密后才交给 MinIO，开标前任何接口都不返回文件密钥；开标后只有采购人本人、监管、分配到该标段的专家和提交该投标的供应商可以下载。
3. 文件只进 MinIO，数据库只存元数据；附件操作写审计，归档快照带附件元数据。
4. 用真实 MinIO 跑通“申请上传凭证 → 浏览器直传 → 确认完成 → 关联投标 → 开标 → 下载解密”，并保持现有密封投标不变量。

## 2. 范围

### 2.1 本阶段包含

- **招标文件**：采购人在 `DRAFT` 上传、删除；每个标段最多 10 个未删除文件。发布后不允许增删；草稿里有 `PENDING` 招标文件时不能发布。
- **投标文件**：每个投标版本最多 1 个文件，可选；供应商在投标期内随该版本提交。重新投标产生新版本，旧版本及其附件记录保留，但只有被开标的当前版本会被解密和披露。
- 两类附件都走预签名 POST 直传（策略绑定精确内容长度），单文件上限 **100MB**；支持 pdf、docx、xlsx、zip、png、jpg/jpeg，扩展名和声明的 MIME 做白名单校验。
- 投标文件在浏览器用独立随机 AES-256-GCM 密钥加密，文件密钥和 IV 放入原 RSA 密封信封的加密载荷；同一份投标信封保持原有“价格 + 附件描述”一起密封。
- 新增 `V004__attachments.sql`、MyBatis-Plus 实体/Mapper、附件服务与控制器、前端界面、审计动作、README 与演示脚本。
- 归档快照版本从 `2` 升到 `3`，新增附件元数据列表；旧快照不动。

### 2.2 明确不做

- 分片/断点续传、进度恢复、大文件并发上传、客户端压缩或 PDF 预览。
- 病毒扫描、 quarantine 隔离区、对象锁/WORM、服务端 KMS 托管；这些属于生产化阶段。
- 异议、投诉、评审意见等其他业务对象的附件；当前只做“招标文件 + 投标文件”。
- 公开下载链接、匿名下载、CDN、历史版本恢复下载；附件只通过登录鉴权后的短时凭证访问。
- 对旧标段补传附件；`V004` 只新增表，不改变 V001/V002/V003。

### 2.3 反目标与底线

- 不把文件字节放进 MySQL，也不写入应用本机磁盘（`.local/minio-data` 是 MinIO 自己的数据目录）。
- 不在开标前返回投标文件密钥、`fileKey`、IV、开标前可读的下载地址或对象键。
- 不允许一个供应商读取另一个供应商的投标文件；不允许供应商读取其他采购人的招标文件。
- 已绑定到投标版本的对象不允许再被客户端改写：上传完成后由服务端复制到新的最终对象键，客户端从未得到该最终键的写凭证。
- 不改变现有价格密封、开标解密、评审、状态机和审计链语义。

## 3. 实现方案与取舍

采用 **S3 兼容接口 + 预签名直传 + 服务端鉴权发下载凭证**：

- 后端定义 `AttachmentStorage` 端口（签发带精确长度约束的 POST/GET 凭证、HEAD 对象、复制对象、删除对象），默认实现调用 **MinIO Java SDK**；业务层不直接依赖 SDK 类型。
- 浏览器按后端签发的预签名 POST 地址与表单字段，以 `multipart/form-data` 把文件直接传到本地 MinIO；策略由 MinIO 校验对象键、Content-Type 与精确字节数，文件不经过 Spring。
- 上传完成时后端 HEAD 校验大小后，把对象复制到一个新的最终对象键；客户端拿到的旧 URL 不能改动最终对象。
- 下载时后端每次鉴权并返回短时 GET 凭证；投标文件额外返回文件密钥和 IV，由浏览器解密后保存。
- 配置全部走环境变量：endpoint、access key、secret key、bucket、region、凭证有效期、文件大小上限；敏感值仅用于本地演示。

考虑过但未采用：

- **B. 服务端代理上传**：客户端 Multipart 到 Spring，服务端再转存 MinIO。配置更少，但验证不了浏览器直传，也给应用增加大文件流量，后续换云要重做上传链路。
- **C. 继续把附件塞进 `bid_revision.ciphertext`**：改动最少，但只适合小文件，违反“大文件不进数据库”，不采用。

## 4. 数据模型

新增 `src/main/resources/db/schema/V004__attachments.sql`，只 `CREATE TABLE IF NOT EXISTS attachment`；测试 profile 与 README 的建库顺序补上 V004。

`attachment` 一张表同时承载招标文件与投标文件：

| 字段 | 说明 |
|---|---|
| `id BIGINT PK` | 附件 ID |
| `lot_id BIGINT NOT NULL` | 所属标段 |
| `kind VARCHAR(16) NOT NULL` | `TENDER` 或 `BID` |
| `owner_org_id BIGINT NOT NULL` | 所属组织：招标文件为采购人组织，投标文件为供应商组织 |
| `uploaded_by BIGINT NOT NULL` | 发起上传的用户 |
| `original_name VARCHAR(255) NOT NULL` | 原始文件名（只用于展示和下载文件名，不参与对象键） |
| `content_type VARCHAR(100) NOT NULL` | 原始 MIME 类型 |
| `size_bytes BIGINT NOT NULL` | **明文**文件字节数 |
| `sha256 CHAR(64) NOT NULL` | 客户端计算的明文 SHA-256，用于下载后的完整性校验 |
| `object_key VARCHAR(512) NOT NULL` | 最终对象键，服务端生成，客户端不可指定 |
| `status VARCHAR(16) NOT NULL` | `PENDING`、`READY`、`BOUND`、`OPENED`、`DELETED` |
| `bid_revision_id BIGINT NULL` | 仅 `BID` 使用；提交时绑定到投标版本 |
| `file_key VARCHAR(64) NULL` | 仅 `BID` 且开标成功后写入：Base64 的 AES-256 文件密钥 |
| `file_iv VARCHAR(32) NULL` | 仅 `BID` 且开标成功后写入：Base64 的 12 字节 GCM IV |
| `created_at` / `completed_at` / `opened_at DATETIME(3)` | 创建、上传完成确认、开标解密时间（UTC） |

约束与索引：

- `UNIQUE (object_key)`；`UNIQUE (bid_revision_id)`（MySQL 允许多个 NULL），保证每个投标版本最多一个 BID 附件。
- `KEY (lot_id, kind, status)`、`KEY (bid_revision_id)`。
- 外键到 `tender_lot(id)`、`organization(id)`、`sys_user(id)`、`bid_revision(id)`。
- 只存 `file_key`/`file_iv` 用于开标后授权下载；开标前这两列必须为 NULL。附件列表接口不返回这两个字段，`object_key` 也不出现在列表响应中。

状态含义与迁移：

```
TENDER: PENDING → READY → DELETED（仅草稿期可删除）
BID:    PENDING → READY → BOUND（随密封投标提交绑定） → OPENED（开标解密并校验成功）
```

`BOUND` 的附件如果开标校验失败，保持 `BOUND`，投标记为 `INVALID`，永远不进入 `OPENED`、不可下载。未完成或未绑定的上传只是孤儿对象/记录，不影响业务。

## 5. 业务流程

### 5.1 招标文件

1. 采购人（仅项目所属采购人组织）在 `DRAFT` 调上传意图接口，提交 `kind=TENDER`、文件名、MIME、`sizeBytes`、`sha256`。服务端生成随机对象键并签发预签名 POST 凭证（默认 5 分钟有效，策略绑定该键、Content-Type 与 `content-length-range=[sizeBytes, sizeBytes]`），写入 `PENDING` 行。
2. 浏览器把文件以 `multipart/form-data` POST 到预签名地址（超出策略长度会被 MinIO 直接拒绝），再调用 `complete`。`complete` 重新取得标段锁并确认仍为 `DRAFT`，HEAD 校验对象存在且长度等于 `sizeBytes`；随后服务端把对象复制到一个新的随机最终键，更新 `object_key`，置 `READY`，写审计，尽力删除暂存对象。
3. 草稿期采购人可删除 `READY` 或 `PENDING` 的招标文件（`DELETED`，对象尽量删除）。发布后接口拒绝任何新增、完成或删除；`publish` 前若存在 `PENDING` 的 TENDER 附件，以冲突错误拒绝发布。
4. 具备该标段详情查看权限的登录用户（沿用现有规则）可列出并下载 `READY` 的招标文件。招标文件不加密。
5. 超过 `app.attachments.pending-expire-seconds`（默认 900 秒）仍未确认的 `PENDING` 附件由定时清理任务条件更新为 `DELETED` 并删除 `staging/` 暂存对象；MinIO 桶另配 `staging/` 前缀 1 天过期生命周期规则兜底清理孤儿对象。

### 5.2 投标文件上传与密封

1. 供应商在投标期（`PUBLISHED` 且 `now < bidDeadline`，业务时钟取自 `TimeSource`）申请上传：提交 `kind=BID`、文件名、MIME、明文大小、明文 SHA-256。写入 `PENDING`，返回 POST 表单字段和附件 ID。
2. 浏览器生成随机 AES-256-GCM 密钥与 12 字节 IV，加密整个文件；密文长度为明文长度 + 16 字节（GCM 标签）。浏览器把密文 POST 到预签名地址（策略绑定 `content-length-range=[sizeBytes+16, sizeBytes+16]`），调用 `complete`。`complete` 验证仍处于可投标期，HEAD 对象长度等于 `sizeBytes + 16`，复制到最终键，置 `READY`。
3. 浏览器把 `{id, key, iv}` 作为可选 `attachment` 字段加入原有报价 JSON（同一次加密信封内），再调用现有 `POST /api/lots/{lotId}/bids`；请求体同时在信封外带可选的 `attachmentId`。**信封内 ID 用于开标后证明报价与文件同封，信封外 ID 仅用于提交时定位要绑定的附件。**
4. 提交事务仍在标段共享锁与投标行锁下执行；幂等命中前先算含 `attachmentId` 的请求指纹。若未命中幂等，再校验该附件属于当前供应商、同一标段、`READY` 且未绑定，成功后把其置为 `BOUND` 并设置 `bid_revision_id`；再次投递同一幂等键返回原回执，不重复绑定。新版本要换文件就重新上传；旧版本附件保持 `BOUND`（不会被本次开标读取）。
5. 撤回投标不删除已上传对象或旧版本附件。投标被撤回或该版本不是当前版本，就不参加开标，附件永远不会变为 `OPENED`。

密封载荷新增的可选结构（其余字段与校验沿用 `BidPayloadCodec`）：

```json
{
  "priceCents": 800000,
  "deliveryDays": 30,
  "remark": "",
  "attachment": { "id": 42, "key": "<base64 32字节>", "iv": "<base64 12字节>" }
}
```

- `BidPayloadCodec` 只接受这个附加字段及上述三个子字段；未知字段继续拒绝。`key` 必须是 32 字节、`iv` 必须是 12 字节，`id` 为正整数。
- 无附件时，载荷的规范化 JSON、信封格式和现有行为完全不变。
- 浏览器失败重试沿用现有 `state.pendingSubmission` 思路：同一次逻辑提交复用同一个附件 ID、文件密钥、IV、信封与 Idempotency-Key；表单或文件变化时才重新上传并生成新的标识。

### 5.3 开标

`OpeningService` 在每个投标的现有解密/规范化 try 块内新增附件一致性校验，不调用 MinIO，也不让对象存储故障影响开标：

- 该版本在 `BOUND` 状态有附件时，解密后的载荷必须带 `attachment` 且 `attachment.id` 等于该附件 ID；该附件必须属于当前标段、当前投标供应商，且 `READY`→`BOUND` 状态正确。
- 该版本没有 `BOUND` 附件时，载荷不能出现 `attachment`；指向不存在、他人的、已 `OPENED` 或状态不符的附件都让该投标成为 `INVALID`（原因如“投标附件与密封信封不一致”）。
- 校验通过、开标记录写入成功后，把附件置为 `OPENED`，写入 `file_key`、`file_iv`、`opened_at`（均来自解密载荷），并在开标审计明细中带 `attachmentId`、文件名、大小。校验失败时附件保持 `BOUND`，不写密钥。
- 开标前不访问 MinIO；因此“上传已 complete 后对象被人为删除”不会让开标失败，只会在下载时报错（演示可接受）。

### 5.4 下载与权限

所有下载都先登录，再调用后端；后端每次重新鉴权并签发短期 GET 凭证：

- **TENDER**：复用现有 `LotQueryService.detail` 的标段可见性规则（供应商看不到 DRAFT；采购人只能看本组织项目；监管和专家按现有详情可见范围）。返回预签名 GET URL，不返回文件密钥。
- **BID**：
  - 必须 `lot.status().hasOpeningDisclosure()`；
  - 只有状态为 `OPENED` 的附件可下载；
  - 可访问者：`SUPERVISOR`；本项目采购人组织；该标段 `LotExtension` 中分配的评分专家或复核专家；附件所属供应商组织。其他供应商务必拒绝。
  - 响应返回预签名 GET URL（目标是密文）以及 Base64 `fileKey`、`iv`、`encrypted: true`；浏览器取密文后 AES-GCM 解密、核对 SHA-256，再触发本地下载。密钥只在授权下载响应里出现，不进入列表、审计或日志。
- 建议 POST/GET 凭证有效期均为 300 秒（可配置）。直传 POST 和浏览器 fetch 密文的 GET 需要 MinIO 的 CORS 允许 SPA 来源的 `POST`、`GET`、`HEAD`；本地脚本配置 `http://127.0.0.1:8080`、`http://localhost:8080` 两个来源。

### 5.5 列表与页面

- 标段详情加载时额外调用附件列表接口，不把附件塞进现有 `LotDetailResponse` 的大响应里。列表只返回元数据：ID、种类、原文件名、MIME、大小、SHA-256、上传人/供应商名、状态、开标时间；**不返回对象键、密钥、IV 或预签名 URL**。
- 页面“招标文件”区域：有权限的登录用户可看列表/下载；采购人在 DRAFT 还看到上传、删除按钮和上传进度。发布后显示“已冻结”。
- 供应商投标面板：选择一个可选文件；提交时按“加密文件 → 申请上传 → 直传 MinIO → complete → 构造含附件描述的信封 → 提交投标”顺序显示进度。投标回执显示附件文件名和大小。
- 开标后页面出现“投标文件”列表或行内下载链接。下载 BID 文件时浏览器先显示“解密中”，校验摘要失败则提示且不保存。
- 审计时间线补新动作的中文标签；只显示附件名、大小、数量等摘要，不显示密钥。

## 6. 接口契约

所有接口都要求登录；角色限制在服务内再次校验，不依赖前端隐藏按钮。

| 方法与路径 | 说明 |
|---|---|
| `POST /api/lots/{lotId}/attachments` | 创建上传意图。请求：`kind`（`TENDER`/`BID`）、`fileName`、`contentType`、`sizeBytes`、`sha256`；响应 201：`id`、`status=PENDING`、`uploadUrl`、`uploadFields`（浏览器必须原样提交的表单字段）、`expiresAt`。 |
| `POST /api/attachments/{id}/complete` | 确认上传。只允许上传人（同组织且同角色前提）；重复调用已完成的上传返回同一 READY 信息（幂等）；状态不允许时 409。返回附件元数据。 |
| `DELETE /api/attachments/{id}` | 仅草稿期的 TENDER 附件，采购人本人组织可删；发布后拒绝。 |
| `GET /api/lots/{lotId}/attachments` | 返回 `tenderAttachments`、`bidAttachments`、`myBidAttachment`。`bidAttachments` 只给开标后有权角色，供应商只看自己 `OPENED` 的附件元数据；`myBidAttachment` 是当前供应商自己当前版本附件的元数据（开标前也能看到文件名/大小，但没有下载凭证）。 |
| `GET /api/attachments/{id}/download` | 返回下载描述：`url`、`expiresAt`、`fileName`、`contentType`、`sizeBytes`、`encrypted`；`encrypted=true` 时追加 `fileKey`、`iv`（Base64）。无权限 403，未开标/未完成 409，不存在 404。 |

`POST /api/lots/{lotId}/bids` 请求在原有四个信封字段外增加可选 `attachmentId`。无附件的旧调用保持兼容。幂等指纹包含该字段，同一 Idempotency-Key 改附件 ID 或改信封都返回冲突。

错误场景与现有项目风格一致：`401` 未登录、`403` 无权限、`404` 不存在、`409` 状态/截止/幂等冲突、`400` 元数据非法、`413`（或 400）文件超限、`503` 对象存储暂不可用。具体错误码字符串留给实现者，但需稳定、可测试。

## 7. 权限速查

| 操作 | PURCHASER | SUPPLIER | SUPERVISOR | EXPERT |
|---|---|---|---|---|
| 上传/删除 TENDER | 仅本项目、仅 DRAFT | 禁止 | 禁止 | 禁止 |
| 列出/下载 TENDER | 本项目 | 非 DRAFT | 可 | 按现有详情可见范围 |
| 申请/完成 BID 上传 | 禁止 | 仅本组织、投标期内 | 禁止 | 禁止 |
| 绑定附件到投标版本 | 禁止 | 仅本组织投标 | 禁止 | 禁止 |
| 列出/下载 BID | 仅本项目、开标后 | 仅本组织、仅 OPENED、开标后 | 开标后全部 | 开标后且仅本标段已分配 |

说明：`EXPERT` 对招标文件沿用现有详情可见性；对投标文件则必须限制为分配专家，不能因为能看标段详情就下载所有投标文件。

## 8. 配置与本地 MinIO

`application.yml` 新增 `app.attachments`（环境变量均可覆盖）：

```
app.attachments:
  endpoint: ${JIAOYI_ATTACHMENT_ENDPOINT:http://127.0.0.1:9000}
  region: ${JIAOYI_ATTACHMENT_REGION:us-east-1}
  access-key: ${JIAOYI_ATTACHMENT_ACCESS_KEY:minioadmin}
  secret-key: ${JIAOYI_ATTACHMENT_SECRET_KEY:minioadmin}
  bucket: ${JIAOYI_ATTACHMENT_BUCKET:jiaoyi-attachments}
  presign-ttl-seconds: 300
  max-file-bytes: 104857600
```

* 增加 `scripts/minio-demo.ps1`（或等价的 compose+脚本），只用于本地演示：启动/停止固定版本的 MinIO 容器，数据放 `.local/minio-data`，映射 9000（S3 API）/9001（控制台），创建私有桶 `jiaoyi-attachments`，配置 `staging/` 前缀 1 天过期的生命周期规则兜底清理孤儿暂存对象，并配置 CORS 允许 SPA 本地来源的 POST/GET/HEAD。脚本、README 写清凭据仅供演示、不能用于生产。
* 新增依赖 `io.minio:minio`（具体版本实现时锁定，避免使用浮动版本）；通过一个 `AttachmentStorage` 端口隔离，方便以后换成阿里云 OSS/腾讯云 COS/R2。
* 应用启动不依赖 MinIO 可用；只有调用附件相关接口时才出错。`mvn test` 不要求本地启动 MinIO：使用可注入的内存 `AttachmentStorage` 测试替身。真实的 MinIO 预签名/CORS 流程用单独的本地冒烟验证并记录命令和结果。

### 8.1 Redis 限流与读缓存

* 新增 `spring-boot-starter-data-redis`（Lettuce）；连接参数走 `spring.data.redis.*`，可用 `JIAOYI_REDIS_HOST/PORT/PASSWORD/DATABASE/TIMEOUT` 覆盖。测试使用 test 作用域的 `com.github.codemonstur:embedded-redis` 在随机端口启动内嵌 Redis，不依赖 Docker。
* 限流：`RateLimiter` 端口 + `RedisRateLimiter` 实现，用 ZSET + Lua 在单次脚本调用中完成过期清理、计数与写入，实现每用户滑动窗口。`POST /api/lots/{id}/attachments` 默认 20 次/分钟（`app.rate-limit.upload-intent-per-minute`），`POST /api/attachments/{id}/complete` 默认 60 次/分钟（`app.rate-limit.complete-per-minute`）；超限返回 429、`code=RATE_LIMITED` 与 `Retry-After` 响应头。
* 状态型上限：每供应商每标段最多保留 3 个 `PENDING` 投标意图（`app.attachments.max-pending-bids-per-lot`），在标段行锁内按数据库计数，超限返回 409 `ATTACHMENT_PENDING_LIMIT_EXCEEDED`；这是状态约束而非时间窗口限流。
* 读缓存：`RedisJsonCache` 封装 JSON 缓存读写。`OrganizationRepository.nameOf` 缓存组织名称（`app.cache.organization-ttl-seconds`，默认 1800 秒）；`UserRepository.findByUsername` 缓存账号（`app.cache.user-ttl-seconds`，默认 30 秒），减少 HTTP Basic 鉴权与 `CurrentUserService` 的重复查库，账号禁用/改密最多延迟一个 TTL 生效。不缓存标段、投标、附件等可变交易状态，避免一致性风险。
* 降级：Redis 故障时限流 fail-open 仅记录告警并放行；缓存读写抛出异常时返回空并回退 MySQL。数据库行锁仍是正确性唯一来源。

## 9. 审计、归档与数据一致性

- 新增审计动作：`TENDER_ATTACHMENT_ADDED`（complete 成功）、`TENDER_ATTACHMENT_REMOVED`、`BID_ATTACHMENT_UPLOADED`（complete 成功）、`BID_ATTACHMENT_OPENED`（开标绑定成功）。明细含 attachmentId、kind、原文件名、大小、sha256、bidRevisionId（如有）；**不含 fileKey/IV/预签名 URL**。`BID_SEALED` 与 `BID_OPENED` 旧事件可补附件 ID 摘要，但不改变已有字段。
- 招标文件的 `publish` 与 `complete`/`delete` 通过标段行锁串行化：要么先完成，要么发布后继续被拒绝。投标附件的 `complete` 与截止/开标同样按既有共享锁/排他锁规则；提交绑定时锁标段和投标行，附件绑定用条件更新防止并重复绑定。
- 对象存储调用不要长时间持有数据库锁：先完成外部 HEAD/复制，再进短事务做锁内的状态复核和写入；如锁内发现状态已变化，尽力删除刚复制的对象后返回冲突。允许留下孤儿对象，不允许返回错误成功。
- 归档快照 `schemaVersion` 从 `2` 升到 `3`，新增 `attachments`（该标段所有非 DELETED 附件元数据，按 ID 排序；不含密钥/IV/URL 或字节内容）。原 `openingRecords` 继续按原样包含解密后的 `payloadJson`。`SupervisionIntegrationTest` 对 `schemaVersion` 的断言改为 3，并验证附件元数据。

## 10. 验证与验收

自动化（真实 MySQL + MockMvc，使用内存存储替身；不依赖 MinIO 进程）：

1. **招标文件**：采购人 DRAFT 上传意图 → complete → 列表可见 → 发布后供应商可列可下；发布后上传/删除/再 complete 被拒；有未完成上传时发布被拒；其他采购人/供应商不能上传；匿名 401。
2. **投标文件绑定**：供应商投标期上传并 complete；提交时带 attachmentId 成功绑定；重复同一幂等键返回原回执且不重复绑定；改 attachmentId 重放 409；未 READY、他人、他标段的附件被拒；新版本换附件后旧版本记录仍保留；撤回后的版本不会被开标。
3. **开标**：无附件投标保持旧行为；有附件投标解密后变为 OPENED 并记录密钥；附件 ID 不匹配/缺失/把他人附件写进载荷时该投标 INVALID；开标不调用存储端口。
4. **权限与下载**：投标期内/开标前任何接口不返回文件密钥/IV/下载凭证；开标后采购人、监管、分配专家、本供应商可取得下载描述，未分配专家和其他供应商 403；TENDER 的可见范围按现有详情规则。
5. **载荷校验**：`BidPayloadCodec` 对 `attachment` 的 key 长度、IV 长度、ID、未知子字段做严格校验；无附件时规范化 JSON 与旧测试一致。
6. **审计与归档**：新增动作各产生一条审计，明细无密钥；归档 `schemaVersion=3` 且含附件元数据；原测试全量通过（更新受影响的 schemaVersion 断言与测试夹具清理表）。
7. **前端**：`node --check src/main/resources/static/app.js`；`mvn test` 全量通过。

真实 MinIO 冒烟（交付前必须实际做一次）：启动本地 MinIO 与打包后的应用，使用真实浏览器或脚本走完“上传招标文件→发布→供应商下载；投标期上传加密投标文件→提交→开标→四类授权角色下载并解密”；用错误的密钥/篡改密文确认解密失败，确认未授权角色拿不到下载描述。记录结果到 README/交付说明。

## 11. 实现落点与留给实现者的决定

预计新增/修改：`attachment` 包（领域 record、服务、仓储）、`persistence` 下的实体/Mapper、`web/AttachmentController`、`ApiDtos` 的附件 DTO、`BidPayload`/`BidPayloadCodec`、`BidService`、`OpeningService`/`OpeningRecord` 的审计明细、`ArchiveService`、`AuditAction`、`application.yml`/`application-test.yml`、前端 `app.js`/`styles.css`、`README.md`、`docs/主流程与数据表对应关系.md`、`scripts/minio-demo.ps1`、测试。

已定选择（不再重开）：MinIO、S3 兼容、预签名直传、私有桶、浏览器端 AES-GCM 加密投标文件、文件密钥随 RSA 密封信封、单文件 ≤100MB 不分片、只做招标文件和投标文件、不做杀毒/对象锁。

留给实现者：精确列类型/约束名与 DTO 字段名、错误码字符串、SDK 版本、脚本写法、页面布局与文案、孤儿对象清理策略、具体测试桩接法。实现时若发现这里的设计与现有代码事实冲突，先停下来说明，不静默扩大范围。
