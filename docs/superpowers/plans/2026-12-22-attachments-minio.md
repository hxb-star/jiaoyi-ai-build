# 基于 MinIO 的附件存储实现计划

> **面向 AI 代理的工作者：** 必需子技能：使用 subagent-driven-development（推荐）或 executing-plans 逐任务实现此计划。步骤使用复选框（`- [ ]`）语法来跟踪进度。

**目标：** 为演示环境补齐招标文件与密封投标文件附件：MinIO 私有桶、浏览器预签名直传、投标文件浏览器端加密并随密封信封开标、按角色授权下载、审计与归档快照。

**架构：** 新增 `attachment` 领域包与 S3 兼容存储端口，默认由 MinIO Java SDK 实现；业务层只做元数据、鉴权与审计。招标文件走“上传意图 → 直传 → 确认完成”。投标文件在浏览器加密后上传，提交投标时绑定到 `bid_revision`，开标时校验并暴露文件密钥，下载时用短时凭证取密文并在浏览器解密。

**技术栈：** Java 17、Spring Boot 3.5.15、MyBatis-Plus 3.5.17、MySQL、MinIO Java SDK 8.6.0、原生 SPA + WebCrypto、JUnit 5、MockMvc。

**规格：** [2026-12-22-attachments-minio-design.md](../specs/2026-12-22-attachments-minio-design.md)

## 全局约束

- 新增或修改的代码注释、Javadoc 一律使用中文；新增 record、enum 必须写类注释与字段/常量说明。
- 不修改 V001/V002/V003；新增 `V004__attachments.sql`，只建 `attachment` 表并保持幂等。测试 profile 的 schema 列表同步加入 V004。
- 文件字节只进 MinIO；数据库只存元数据。禁止新增本地磁盘存储或把大文件塞进已有 `bid_revision.ciphertext`。
- 开标前任何接口都不得返回 `fileKey`、`iv`、对象键或 BID 下载凭证；`fileKey`/`iv` 只在开标成功后的授权下载响应中出现。
- 不破坏无附件投标：旧请求不传 `attachmentId`、旧载荷不含 `attachment` 时行为与规范化 JSON 不变。
- 业务时间只用 `TimeSource`；时间写 UTC `Instant`。金额、时间、审计与状态迁移沿用现有行锁约定。
- 外部存储调用不持有长数据库锁；状态以锁内复核结果为准。对象存储故障映射为可重试错误，不能伪成功。
- 每个任务只暂存本任务相关文件后提交；提交前确认 `git diff --cached --name-only` 不含其他任务或无关文件。
- 现有 70 个测试必须持续通过。`mvn test` 使用内存存储替身，不依赖本地 MinIO；真实 MinIO 流程由任务 5 的冒烟脚本验证。

## 审查重点（Review Focus）

1. **跨组织越权**：别人用其他供应商的 `attachmentId` 提交、供应商读另一家的投标文件、其他采购人读别家项目附件，都必须被拒绝且不改变任何状态。→ 任务 1 `tenderUploadRejectsBadMetadataAndUnauthorizedCallers`，任务 2 `submitRejectsForeignUnreadyOrMissingAttachment`，任务 3 `bidDownloadAllowedOnlyForAuthorizedRolesAfterOpening`。
2. **开标前泄露**：开标前列表/下载/响应 JSON 中出现 `fileKey`、`iv`、对象键或可下载凭证。→ 任务 3 `downloadDescriptorBeforeOpeningIsRejected` 与 `listNeverLeaksKeysOrObjectKeys`。
3. **信封与附件绑定不一致仍被接受**：外层 `attachmentId` 与加密载荷里的 `attachment.id` 不一致、只有绑定附件但载荷缺描述、或引用他人/未就绪附件，该投标应 `INVALID` 且附件不进入 `OPENED`。→ 任务 3 `openingRejectsAttachmentMismatchAndReleasesNothing`。
4. **状态边界绕过**：草稿未完成上传仍发布、发布后加删招标文件、截止后完成/绑定投标附件、撤回版本被开标。→ 任务 1 `publishRejectsPendingTenderAttachment`、`tenderChangesAreFrozenAfterPublish`，任务 2 `bidUploadRequiresSupplierAndOpenBidding`，任务 3 `withdrawnRevisionAttachmentIsNeverOpened`。
5. **重试导致重复绑定或审计**：同一 Idempotency-Key 同内容重放必须返回原回执且只绑定一次；同键换附件必须 409。→ 任务 2 `submitBindsReadyAttachmentAndIsIdempotent`、`idempotencyReplayWithDifferentAttachmentIsConflict`。

---

### 任务 1：附件存储底座与招标文件闭环

**文件：**
- 创建：`src/main/resources/db/schema/V004__attachments.sql`
- 修改：`pom.xml`（加入 `io.minio:minio:8.6.0`）
- 修改：`src/main/resources/application.yml`（`app.attachments.*`，见规格 §8）
- 创建：`src/main/java/com/jiaoyi/attachment/AttachmentKind.java`、`AttachmentStatus.java`、`Attachment.java`、`AttachmentStorage.java`、`MinioAttachmentStorage.java`、`AttachmentRepository.java`、`AttachmentService.java`
- 创建：`src/main/java/com/jiaoyi/persistence/entity/AttachmentEntity.java`、`src/main/java/com/jiaoyi/persistence/mapper/AttachmentMapper.java`
- 创建：`src/main/java/com/jiaoyi/web/AttachmentController.java`
- 修改：`src/main/java/com/jiaoyi/web/ApiDtos.java`、`src/main/java/com/jiaoyi/audit/AuditAction.java`（加 `TENDER_ATTACHMENT_ADDED`、`TENDER_ATTACHMENT_REMOVED`）
- 修改：`src/test/resources/application-test.yml`（schema-locations 加 V004）、`src/test/java/com/jiaoyi/support/IntegrationTestBase.java`（清理列表最前加 `attachment`）
- 测试：`src/test/java/com/jiaoyi/attachment/TenderAttachmentIntegrationTest.java`、`AttachmentIntegrationTestBase.java`
- 测试：`src/test/java/com/jiaoyi/support/InMemoryAttachmentStorage.java`、`AttachmentTestConfig.java`

**接口与类型约定：**
- `AttachmentKind { TENDER, BID }`；`AttachmentStatus { PENDING, READY, BOUND, OPENED, DELETED }`，每个常量写中文 Javadoc。
- `Attachment` record 字段固定为：`id, lotId, kind, ownerOrgId, uploadedBy, originalName, contentType, sizeBytes, sha256, objectKey, status, bidRevisionId(Long), fileKey, fileIv, createdAt, completedAt, openedAt`。为所有组件写 `@param` 中文说明。
- `AttachmentStorage`：
  - `UploadGrant presignPut(String objectKey, String contentType, Duration ttl)`；
  - `String presignGet(String objectKey, Duration ttl)`；
  - `Optional<StoredObject> stat(String objectKey)`（不存在返回 `Optional.empty()`）；
  - `void copy(String sourceKey, String targetKey)`；`void delete(String objectKey)`；
  - 嵌套 record `UploadGrant(String url, Map<String, String> headers)`、`StoredObject(long sizeBytes)`。
- `MinioAttachmentStorage` 用配置构造 `MinioClient`（构造函数不访问网络、不建桶）；对象键由服务端生成。SDK 受检异常包装为 `ApiException`（HTTP 503，稳定错误码如 `ATTACHMENT_STORAGE_UNAVAILABLE`）。
- 上传意图在 `PENDING` 时 `object_key` 是随机暂存键；`complete` 复制到新的随机最终键并把 `object_key` 改为最终键、暂存键尽力删除。键中不得包含原始文件名。
- `AttachmentRepository` 至少提供：`findById`、`findByIdForUpdate`、`findByLot`、`findByBidRevisionId`、`countActiveTender(lotId)`、`insertPending`、`markReadyIfPending`、`markDeletedIfAllowed`。任务 2/3 还会追加 `bindToRevision`、`markOpened`。
- API 与 DTO（字段必须有中文 Javadoc）按规格 §6：新增 `AttachmentUploadRequest(kind,fileName,contentType,sizeBytes,sha256)`、`AttachmentUploadResponse(id,status,uploadUrl,headers,expiresAt)`、`AttachmentView(...)`、`LotAttachmentsResponse(tenderAttachments,bidAttachments,myBidAttachment)`、`AttachmentDownloadResponse(url,expiresAt,fileName,contentType,sizeBytes,encrypted,fileKey,iv)`。`AttachmentView` 至少含 id、kind、originalName、contentType、sizeBytes、sha256、status、供应商名（BID 时）、createdAt、completedAt、openedAt；不得含 `objectKey`、`fileKey`、`fileIv`。
- 本任务 `AttachmentService` 实现 TENDER 的创建、完成、删除、列表、下载；`kind=BID` 的创建先返回 400/403 中一种稳定拒绝（任务 2 才实现）。`complete` 的 `expectedSize = sizeBytes`（任务 2 对 BID 改成 `sizeBytes + 16`）。
- 上传凭证有效期读取 `app.attachments.presign-ttl-seconds`（默认 300）；上限读取 `app.attachments.max-file-bytes`（默认 104857600）。MIME 白名单：pdf、docx、xlsx、zip、png、jpg/jpeg，扩展名与声明的 MIME 必须匹配。文件名 trim 后非空、≤255、不含路径分隔符。
- `InMemoryAttachmentStorage` 用 Map 保存 byte[]，提供测试方法 `put(objectKey, bytes)`、`get(objectKey)`、`clear()`；`copy` 真复制、`delete` 真删除、`stat` 按实际长度。`AttachmentTestConfig` 是 `@TestConfiguration(proxyBeanMethods=false)`，提供 `@Bean @Primary InMemoryAttachmentStorage`。`AttachmentIntegrationTestBase` 继承 `IntegrationTestBase`、导入该配置、每个测试前清空替身，并提供创建草稿和模拟直传的辅助方法。

- [ ] **步骤 1：先写失败的招标文件集成测试**

  新建 `TenderAttachmentIntegrationTest`（继承 `AttachmentIntegrationTestBase`）与上面的测试替身，覆盖：

  1. `tenderUploadCompletesAndPublishesToRegisteredViewers`：采购人建草稿 → `POST /api/lots/{id}/attachments` 传入 `kind=TENDER`、`fileName=采购需求.pdf`、`contentType=application/pdf`、`sizeBytes=bytes.length`、`sha256=Hashes.sha256Hex(bytes)`，断言 201 且 `status=PENDING`、`uploadUrl` 非空、`headers.Content-Type=application/pdf`、`expiresAt=T0+300s`；从 `attachment.object_key` 取暂存键并 `storage.put(暂存键, bytes)`；`POST /api/attachments/{id}/complete` 返回 200/READY，`object_key` 已变为另一最终键，替身中暂存键消失、最终键字节一致；`GET /api/lots/{id}/attachments` 采购人可见 1 条；供应商在草稿期读详情、附件列表、下载均 404；发布后供应商列表可见，`GET /api/attachments/{id}/download` 返回 `encrypted=false`、非空 `url`、没有 `fileKey`；`TENDER_ATTACHMENT_ADDED` 审计 1 条。
  2. `publishRejectsPendingTenderAttachment`：草稿只建上传意图不 complete；`POST /api/lots/{id}/publish` 返回 409；DB 中标段仍是 DRAFT。complete 后再发布返回 200。
  3. `tenderChangesAreFrozenAfterPublish`：先完成 1 个招标文件并发布；此后为该标段发起新的上传意图、对该 READY 附件再 complete、DELETE 该附件都返回 409，附件记录仍 READY。
  4. `tenderDeleteRemovesFileOnlyInDraft`：草稿上传并完成、DELETE 返回 204；列表为空，替身中最终对象已删除，`TENDER_ATTACHMENT_REMOVED` 审计 1 条；重复 DELETE 返回 404/409 不产生新审计。
  5. `tenderUploadRejectsBadMetadataAndUnauthorizedCallers`：扩展名/MIME 不匹配（如 `evil.exe`+application/pdf）、`sizeBytes=0`、`sizeBytes=104857601`、非法 sha256 均 400；另一个采购人、任一供应商调用上传意图均 403；匿名调用 401。每次失败后 `attachment` 行数为 0。
  6. `tenderCompleteRejectsSizeMismatch`：声明 `sizeBytes=10`、替身只放 9 字节，complete 返回 409，状态仍 PENDING，无 ADDED 审计与 READY 记录。

- [ ] **步骤 2：运行测试确认红灯**

  运行：`mvn -q -Dtest=TenderAttachmentIntegrationTest test`
  预期：测试因新表/新类/新接口不存在而失败；此步骤不写生产代码。

- [ ] **步骤 3：实现任务 1 的最小生产代码**

  按规格 §4 建 V004；加依赖与配置；实现 `AttachmentStorage`/`MinioAttachmentStorage`/仓储/服务/控制器/DTO/审计枚举。TENDER 上传意图校验采购人负责人、DRAFT、条数 ≤10、白名单与大小；`complete` 重新校验状态，外部 stat/copy 后在带标段行锁的短事务内复核并置 READY，幂等返回已完成的结果；`delete` 仅草稿、置 DELETED 并尽力删对象；`publish` 若存在 PENDING 的 TENDER 附件抛 409；列表与下载复用 `LotQueryService.detail` 可见性规则。日志和审计不写 URL、对象键、文件密钥。`AttachmentService` 所有 public 方法加中文 Javadoc。

- [ ] **步骤 4：运行测试确认绿灯**

  运行：`mvn -q -Dtest=TenderAttachmentIntegrationTest test`
  预期：PASS，0 failures。

- [ ] **步骤 5：Commit**

  ```powershell
  git add pom.xml src/main/resources/application.yml src/main/resources/db/schema/V004__attachments.sql src/main/java/com/jiaoyi/attachment src/main/java/com/jiaoyi/persistence/entity/AttachmentEntity.java src/main/java/com/jiaoyi/persistence/mapper/AttachmentMapper.java src/main/java/com/jiaoyi/web/AttachmentController.java src/main/java/com/jiaoyi/web/ApiDtos.java src/main/java/com/jiaoyi/audit/AuditAction.java src/test/resources/application-test.yml src/test/java/com/jiaoyi/support/IntegrationTestBase.java src/test/java/com/jiaoyi/support/InMemoryAttachmentStorage.java src/test/java/com/jiaoyi/support/AttachmentTestConfig.java src/test/java/com/jiaoyi/attachment/TenderAttachmentIntegrationTest.java src/test/java/com/jiaoyi/attachment/AttachmentIntegrationTestBase.java
  git commit -m "feat: 接入 MinIO 并实现招标文件附件"
  ```

### 任务 2：投标附件上传与投标提交绑定

**文件：**
- 修改：`src/main/java/com/jiaoyi/attachment/AttachmentService.java`、`AttachmentRepository.java`（BID 分支与 `bindToRevision`）
- 修改：`src/main/java/com/jiaoyi/bid/BidService.java`、`src/main/java/com/jiaoyi/web/LotController.java`、`src/main/java/com/jiaoyi/web/ApiDtos.java`（`SealedEnvelopeRequest` 加可选 `Long attachmentId`）
- 修改：`src/main/java/com/jiaoyi/audit/AuditAction.java`（加 `BID_ATTACHMENT_UPLOADED`）
- 测试：`src/test/java/com/jiaoyi/attachment/BidAttachmentIntegrationTest.java`

**接口与类型约定：**
- `BidService.submit(long lotId, CurrentUser actor, String idempotencyKey, SealedEnvelope rawEnvelope, Long attachmentId)`；`LotController.submitBid` 传入 `body.attachmentId()`。无 `attachmentId` 的旧请求保持兼容。
- 幂等请求指纹必须同时覆盖原有五个字符串（算法版本、lotId、keyId、wrappedKey、iv、ciphertext）和 `attachmentId`；同键同内容才返回原回执，同键换 `attachmentId` 或换信封返回 409（现有 `IDEMPOTENCY_KEY_REUSED` 语义）。指纹计算抽成小方法便于测试。
- 提交事务在现有状态/担保检查后、插入版本前校验：`attachmentId != null` 时附件必须存在、`kind=BID`、`lotId` 相同、`ownerOrgId == actor.orgId()`、`status == READY`、`bidRevisionId == null`；通过 `bids.insertRevision` 取得 `revisionId` 后调用 `bindToRevision(id, revisionId)`（条件更新 `READY → BOUND` 并写 `bid_revision_id`），更新 0 行视为冲突并回滚；`BID_SEALED` 审计明细带上 `attachmentId`。
- BID 的上传意图与 complete 只允许 `SUPPLIER` 且标段 `PUBLISHED`、`now < bidDeadline`；BID 的 complete 校验对象长度 = `sizeBytes + 16`（AES-GCM 标签）。上传意图不要求已有担保，最终提交仍按旧逻辑校验担保。
- `BID_ATTACHMENT_UPLOADED` 在 complete 时写审计，明细不包含密钥/IV。`AttachmentRepository` 增加 `findByIdForUpdate` 与 `bindToRevision`。
- `AttachmentService.createUpload` 的 BID 路径：`sizeBytes` 按明文计，白名单同上；`upload` 头使用 `application/octet-stream`（密文），原始 MIME 只存库。

- [ ] **步骤 1：先写失败的投标附件测试**

  新建 `BidAttachmentIntegrationTest`（继承 `AttachmentIntegrationTestBase`），覆盖：

  1. `bidUploadRequiresSupplierAndOpenBidding`：草稿期和截止后（把 clock 调到 deadline 之后）供应商发起 BID 上传意图都 409；采购人、监管、专家发起均 403；正常 PUBLISHED 期内返回 201/PENDING。截止后对截止前已创建的 PENDING 附件调用 complete 返回 409。
  2. `bidCompleteChecksCiphertextSize`：声明 `sizeBytes=5`，替身放 21 字节 → READY；另一份放 20 字节或 22 字节 → 409，仍 PENDING，无 `BID_ATTACHMENT_UPLOADED` 重复审计。
  3. `submitBindsReadyAttachmentAndIsIdempotent`：准备 READY 附件 A；用 `envelopeFor(800000)` 加 `attachmentId=A` 的 JSON 提交 `supplier_a`，200 后 DB `attachment.status=BOUND` 且 `bid_revision_id` 等于新版本 ID；用同一 Idempotency-Key、同一信封、同一 attachmentId 重放 → 200 且 version 相同，`bid_revision` 仍 1 条、`BID_SEALED` 审计仍 1 条。本任务先不要求信封里有 `attachment` 描述（那是任务 3）。
  4. `submitRejectsForeignUnreadyOrMissingAttachment`：`supplier_b` 用 A 的 ID 提交 → 403/404；供应商提交 PENDING 未 complete 的附件 → 409；不存在的附件 ID → 404；每种失败后投标版本和附件状态均不变。
  5. `idempotencyReplayWithDifferentAttachmentIsConflict`：A 已绑定后，再建一个 READY 附件 B，用同一 Idempotency-Key 和同一信封但 `attachmentId=B` 提交 → 409；无新版本、无新审计、B 仍 READY。
  6. `newVersionRequiresNewAttachmentAndKeepsOldBound`：v1 绑 A，上传并完成 B，换新 Idempotency-Key 提交 v2 绑 B → 200/version=2；A 仍绑在 v1、B 绑在 v2；`withdraw` 后投标为 WITHDRAWN，两条附件记录仍存在且都是 BOUND。

- [ ] **步骤 2：运行测试确认红灯**

  运行：`mvn -q -Dtest=BidAttachmentIntegrationTest test`
  预期：BID 上传意图被任务 1 拒绝、`SealedEnvelopeRequest` 无 `attachmentId` 导致断言失败或编译失败。

- [ ] **步骤 3：实现 BID 上传、complete 与提交绑定**

  按上面接口约定扩展服务、仓储、`BidService`、控制器与 DTO；保持无附件路径行为完全一致。`AttachmentService.complete` 按 kind 计算期望对象长度；BID complete 校验投标期。提交绑定使用条件更新，任何一步失败整个事务回滚。不要在此任务加入开标解密或下载密钥逻辑。

- [ ] **步骤 4：运行测试确认绿灯**

  运行：`mvn -q -Dtest=BidAttachmentIntegrationTest test`
  预期：PASS，0 failures；再跑 `mvn -q -Dtest=TenderAttachmentIntegrationTest,BidAttachmentIntegrationTest test` 确认两套都绿。

- [ ] **步骤 5：Commit**

  ```powershell
  git add src/main/java/com/jiaoyi/attachment src/main/java/com/jiaoyi/bid/BidService.java src/main/java/com/jiaoyi/web/LotController.java src/main/java/com/jiaoyi/web/ApiDtos.java src/main/java/com/jiaoyi/audit/AuditAction.java src/test/java/com/jiaoyi/attachment/BidAttachmentIntegrationTest.java
  git commit -m "feat: 投标附件上传并随投标版本绑定"
  ```

### 任务 3：密封信封附件描述、开标校验与授权下载

**文件：**
- 创建：`src/main/java/com/jiaoyi/bid/BidAttachmentDescriptor.java`
- 修改：`src/main/java/com/jiaoyi/bid/BidPayload.java`、`BidPayloadCodec.java`、`OpeningService.java`
- 修改：`src/main/java/com/jiaoyi/attachment/AttachmentService.java`、`AttachmentRepository.java`
- 修改：`src/main/java/com/jiaoyi/audit/AuditAction.java`（加 `BID_ATTACHMENT_OPENED`）
- 修改：`src/main/java/com/jiaoyi/archive/ArchiveService.java`
- 测试：`src/test/java/com/jiaoyi/bid/BidPayloadCodecTest.java`、`src/test/java/com/jiaoyi/attachment/BidAttachmentOpeningIntegrationTest.java`、`src/test/java/com/jiaoyi/supervision/SupervisionIntegrationTest.java`

**接口与类型约定：**
- 新增 `BidAttachmentDescriptor(long id, String key, String iv)`（带中文 Javadoc）；`BidPayload` 增加最后一个组件 `BidAttachmentDescriptor attachment`，无附件为 null。必须同步修正所有 `new BidPayload(...)` 调用点（含 `BidPayloadCodecTest`）。
- `BidPayloadCodec` 允许顶层字段 `attachment`：对象仅可含 `id`、`key`、`iv`；`id` 正整数；Base64 解码后 key 必须 32 字节、iv 必须 12 字节；用标准 Base64 重新编码规范化；数组、字符串、null 等非法形态全部拒绝。无附件时 `canonicalJson` 与原来逐字节一致。
- 开标在现有 try 块内（任何数据库写入附件状态之前）校验：
  - `attachments.findByBidRevisionId(revision.id())` 有 BOUND 行时，解密载荷必须有 `attachment` 且 `attachment.id()` 等于该行 id；
  - 无 BOUND 行时，载荷必须没有 `attachment`；
  - 任何不满足都抛 `InvalidBidPayloadException`（该投标按现有逻辑写 `INVALID`，附件保持 BOUND 不写 key/iv）。
  - 校验通过且 `openings.insert` 成功后调用 `markOpened(id, key, iv, now)`（条件 `BOUND → OPENED`，写 `file_key`、`file_iv`、`opened_at`），写 `BID_ATTACHMENT_OPENED` 审计；开标不调用 `AttachmentStorage`。
- `AttachmentService.download` 的 BID 分支按规格 §5.4 检查 `hasOpeningDisclosure()`、状态 `OPENED` 和角色（SUPERVISOR；项目采购人；`LotExtension` 的评分或复核专家；附件 owner 组织供应商）；成功返回密文 `url`、`expiresAt`、`fileKey`、`iv`、`encrypted=true`。列表只给在开标后有权的人 BID 元数据，供应商只看到自己组织的；列表 JSON 不得包含 `fileKey`、`iv`、`objectKey`。`myBidAttachment` 为当前供应商当前投标版本附件元数据（可无）。
- `ArchiveService`：`schemaVersion` 改为 `3`，`snapshot.put("attachments", ...)` 放该标段所有非 DELETED 附件的元数据（至少 id、kind、originalName、contentType、sizeBytes、sha256、status、bidRevisionId、createdAt、completedAt、openedAt；按 id 升序；**不要**序列化 `fileKey`/`fileIv`/`objectKey`）。`SupervisionIntegrationTest` 的 `schemaVersion` 断言改 `"3"` 并在该测试的归档用例中插入/验证至少一条附件元数据（可用 JDBC 插入简单 TENDER 行）。

- [ ] **步骤 1：先写失败的载荷、开标与下载测试**

  1. `BidPayloadCodecTest` 增加 `acceptsAttachmentDescriptorAndCanonicalizesBase64`：合法 `attachment.id=42`、32 字节 key、12 字节 iv 能解析，`parsed.payload().attachment().id()==42`，canonicalJson 含 `"attachment"`；`rejectsInvalidAttachmentDescriptor` 覆盖 key 31 字节/33 字节、iv 11 字节、id=0、未知子字段、字符串 attachment、数组 attachment 均抛 `InvalidBidPayloadException`。无附件规范化 JSON 断言保持原值。
  2. `BidAttachmentOpeningIntegrationTest` 的测试夹具：上传并完成 BID 附件；以 `objectMapper` 构造 `{"priceCents":800000,"remark":"","attachment":{"id":附件ID,"key":base64(32字节),"iv":base64(12字节)}}`，`sealCodec.encryptForClient(...)` 后带 `attachmentId` 提交；把 `clock` 拨过截止并调用 `openingService.openLot(lotId)`。
     - `openingMarksBoundAttachmentOpenedAndStoresFileKey`：开标成功后记录 `DECRYPTED`，附件 `status=OPENED`，DB `file_key`/`file_iv` 等于描述值，`opened_at` 非空，`BID_ATTACHMENT_OPENED` 审计 1 条且明细不含密钥/IV。
     - `openingRejectsAttachmentMismatchAndReleasesNothing`：三种提交分别采用（a）信封内 attachment.id 与外层 attachmentId 不同，（b）有 BOUND 附件但载荷不含 attachment，（c）载荷带 attachment 但外层未绑定；开标后该投标 `INVALID`，附件若非无则不进入 OPENED 且 `file_key` 为 NULL，其他正常投标仍可开标成功。
     - `downloadDescriptorBeforeOpeningIsRejected`：开标前采购人对 BID 附件调用下载返回 409；提前取不到 `fileKey`/`iv`。
     - `listNeverLeaksKeysOrObjectKeys`：开标前后各角色调用附件列表，响应字符串不含 `fileKey`、`fileIv`、`objectKey`；开标后只有授权角色能拿到 BID 元数据。
     - `bidDownloadAllowedOnlyForAuthorizedRolesAfterOpening`：开标后，buyer（本组织）、supervisor、被分配的 reviewer/评分专家、supplier_a 下载成功且 `encrypted=true`、`fileKey`/`iv` 与提交一致；supplier_b 与另一个采购人 403；未分配专家 403。本组织供应商能列出；其他供应商的 `bidAttachments` 为空或 403。TENDER 保持任务 1 行为。
     - `withdrawnRevisionAttachmentIsNeverOpened`：v1 绑 A 后撤回，再提交不带附件的 v2；开标只解 v2，A 仍是 BOUND 且 `file_key` 为 NULL，无法下载。
     - `archiveSnapshotV3ContainsAttachmentMetadata`：可用既有归档测试夹具或直接 seed 一条 READY TENDER 附件后归档，断言 `snapshot.schemaVersion == "3"`、`attachments` 含该记录且不含 `fileKey`/`fileIv`。

- [ ] **步骤 2：运行确认红灯**

  运行：`mvn -q -Dtest=BidPayloadCodecTest,BidAttachmentOpeningIntegrationTest,SupervisionIntegrationTest test`
  预期：载荷/开标拒绝逻辑缺失导致失败或编译失败。

- [ ] **步骤 3：实现载荷描述、开标校验、下载授权与归档**

  按上面接口约定实现。开标循环中只有解析、载荷校验、开标记录写入成功之后才能更新附件；不能因为附件校验错误回滚其他投标。注册表只返回元数据。归档快照不要直接序列化被排除的文件密钥字段。

- [ ] **步骤 4：运行确认绿灯**

  运行：`mvn -q -Dtest=BidPayloadCodecTest,BidAttachmentOpeningIntegrationTest,SupervisionIntegrationTest test`
  预期：PASS，0 failures；再跑 `mvn test` 确认原测试（更新受影响的 schemaVersion 断言后）全部通过。

- [ ] **步骤 5：Commit**

  ```powershell
  git add src/main/java/com/jiaoyi/bid src/main/java/com/jiaoyi/attachment src/main/java/com/jiaoyi/audit/AuditAction.java src/main/java/com/jiaoyi/archive/ArchiveService.java src/test/java/com/jiaoyi/bid/BidPayloadCodecTest.java src/test/java/com/jiaoyi/attachment/BidAttachmentOpeningIntegrationTest.java src/test/java/com/jiaoyi/supervision/SupervisionIntegrationTest.java
  git commit -m "feat: 开标校验并授权解密投标附件"
  ```

### 任务 4：SPA 附件上传、下载与回执展示

**文件：**
- 修改：`src/main/resources/static/app.js`
- 修改：`src/main/resources/static/styles.css`
- 修改：`src/test/java/com/jiaoyi/WebSurfaceIntegrationTest.java`

**接口与类型约定：**
- `state.context` 增加附件列表；`loadDetailContext` 用 `optionalApi('/api/lots/'+lotId+'/attachments', {tenderAttachments:[],bidAttachments:[],myBidAttachment:null})` 获取，失败不覆盖详情。
- `ACTION_LABELS` 补四个新动作的中文：招标文件上传/删除、投标文件上传、投标文件开标。
- 招标文件面板：所有有权限的登录用户看到列表与“下载”按钮；`lot.manage && lot.status==='DRAFT'` 时显示上传控件（`tender-upload-form`、文件输入）和每行“删除”按钮。上传使用 `sha256Hex(await file.arrayBuffer())` 计算摘要 → `POST /api/lots/{id}/attachments` → 用响应 `uploadUrl` 与 `headers` 做 `fetch(...,{method:'PUT',body:file,headers})` → `POST /api/attachments/{id}/complete` → 刷新详情并提示。删除调用 DELETE 后刷新。
- 投标表单增加可选 `<input type="file" id="bid-file" ...>` 与提示“可选，最大 100MB；提交前在本浏览器加密”。提交时若有文件：生成随机 AES-GCM 256 密钥 + 12 字节 IV → 加密 `arrayBuffer` → 从 WebCrypto 导出 key 并 Base64 → 上传意图（声明**明文**大小与明文 SHA-256、MIME 原类型，但 PUT 密文与 `application/octet-stream` 头）→ PUT → complete → 把 `{id,key,iv}` 放进 payload.attachment → `buildSealedEnvelope(payload)` → 提交信封并带上信封外 `attachmentId`。重试必须复用 `state.pendingSubmission` 中缓存的同一个附件、密钥、IV、信封和幂等键；只有表单或文件变化才重新执行上传/加密。
- 开标后页面显示投标文件列表（仅服务端返回的授权数据）：下载按钮调用 `/api/attachments/{id}/download`；对 `encrypted=true` 用 WebCrypto 解密返回的 byte array，校验 `SHA-256` 等于 `sha256`，不匹配提示“摘要校验失败”且不保存；通过后用原文件名、原 contentType 生成 Blob 并触发下载。TENDER 直接取 URL 保存。任何响应都不写入 console.log。
- 投标回执显示附件名/大小（用 `myBidAttachment`）。空 BID 附件列表不渲染空面板。页面文案注明“本地 MinIO 演示，文件在浏览器加密后上传”。
- `styles.css` 只加需要的类，保持现有风格，不加外部 CDN 或前端构建步骤。
- 更新 `WebSurfaceIntegrationTest` 的 app.js 源码断言至少包含 `tender-upload-form`、`bid-file`、`/attachments`、`crypto.subtle.decrypt`、`摘要校验失败`。

- [ ] **步骤 1：写源码断言并确认红灯**：先在 `WebSurfaceIntegrationTest` 加上述 `containsString` 断言；运行 `mvn -q -Dtest=WebSurfaceIntegrationTest test`，预期因 app.js 尚未包含而失败。
- [ ] **步骤 2：按上面约定修改 `app.js` 与样式**：挂载上传表单、按钮事件（含 `data-action` 分支）、下载/解密辅助函数、回执附件展示；保持现有 `esc()` 输出与确认对话框习惯，注意重名变量与 async 错误捕获；不得影响已有投标、担保、专家评分的流程。
- [ ] **步骤 3：静态检查**：`node --check src/main/resources/static/app.js`；并检查没有新增 `console.log` 输出密钥/文件内容。
- [ ] **步骤 4：运行测试并确认绿灯**：`mvn -q -Dtest=WebSurfaceIntegrationTest test`，期望 PASS。
- [ ] **步骤 5：Commit**

  ```powershell
  git add src/main/resources/static/app.js src/main/resources/static/styles.css src/test/java/com/jiaoyi/WebSurfaceIntegrationTest.java
  git commit -m "feat: 前端接入招标与投标附件上传下载"
  ```

### 任务 5：本地 MinIO 启动脚本、README、真实冒烟与全量验证

**文件：**
- 创建：`scripts/minio-demo.ps1`
- 创建：`scripts/attachments-smoke.mjs`（若采用脚本冒烟；也可按现有 `.local` 方式记录浏览器冒烟命令）
- 修改：`README.md`、`docs/主流程与数据表对应关系.md`

**约定：**
- `scripts/minio-demo.ps1` 至少支持 `start`/`stop`；只用 Docker 本地演示：固定 MinIO 镜像 tag（不要用浮动 latest）、容器名 `jiaoyi-minio`、端口 9000/9001、数据卷 `.local/minio-data`、演示 root 用户名/密码、CORS 允许 `http://127.0.0.1:8080` 与 `http://localhost:8080` 的 GET/PUT/HEAD。start 后创建私有桶 `jiaoyi-attachments`（`mc mb --ignore-existing`）；脚本幂等，重复 start 不报错；stop 不动数据卷。
- README 增补：启动脚本、环境变量、上传/下载的可复现 Demo 步骤、API 表、两类附件的权限与演示限制（无杀毒/对象锁/分片）、`V004__attachments.sql` 的执行说明；更新目录结构与测试计数。`docs/主流程与数据表对应关系.md` 补 `attachment` 表与流程入口反查。
- `scripts/attachments-smoke.mjs`（Node 18+ WebCrypto）可用现有 `smoke-live.mjs` 的触发方式：建草稿 → 上传招标文件（sha、POST、PUT、complete）→ 发布 → supplier 列招标文件并下载；上传加密投标文件（明文大小/sha、密文长度 +16、AES-GCM）→ 构造含 `attachment` 的信封 → 提交；等待/触发开标 → 采购人下载描述→取密文→解密→比对 sha。脚本输出最终 `ATTACHMENTS SMOKE OK`，密钥不写入文件或 stdout。如环境不便，使用浏览器手工走同一路径并在 `.local` 留下命令/输出。
- 实际启动 MinIO 与打包应用（可用 18080 端口；按 `server.port` 设置 CORS 和回调 base url 不需要改动业务配置）完成一次真实链路；记录命令、结果、是否需调整在最终答复里。

- [ ] **步骤 1：编写脚本与文档**
- [ ] **步骤 2：启动本地 MinIO 并执行真实冒烟**

  预期：容器 healthy；bucket 存在且为私有；脚本输出 `ATTACHMENTS SMOKE OK`；检查 MinIO 中只有密文 BID 对象（大小=明文+16），TENDER 对象为原文，未授权用户拿不到下载描述。另用错误密钥或篡改密文验证 AES-GCM 解密失败。

- [ ] **步骤 3：全量验证**

  运行：`mvn test`（所有测试通过，记录测试数）、`node --check src/main/resources/static/app.js`、`node --check scripts/attachments-smoke.mjs`、`git diff --check`。若新增画面/冒烟代码，按现有 `WebSurfaceIntegrationTest` 源码断言确保静态资源已包含。

- [ ] **步骤 4：Commit 并更新计划**

  ```powershell
  git add scripts/minio-demo.ps1 scripts/attachments-smoke.mjs README.md docs/主流程与数据表对应关系.md
  git commit -m "docs: 补充 MinIO 附件演示与真实冒烟脚本"
  ```

**完成定义：** 任务 1-5 的自动化测试全绿；真实 MinIO 冒烟通过；无附件旧流程（70 个原用例及更新的 schemaVersion 断言）仍通过；工作区只含本计划相关文件。
