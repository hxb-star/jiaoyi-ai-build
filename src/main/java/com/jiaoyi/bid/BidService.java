package com.jiaoyi.bid;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.attachment.Attachment;
import com.jiaoyi.attachment.AttachmentKind;
import com.jiaoyi.attachment.AttachmentRepository;
import com.jiaoyi.attachment.AttachmentStatus;
import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.Role;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.Hashes;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.finance.Bond;
import com.jiaoyi.finance.BondStatus;
import com.jiaoyi.finance.FinanceRepository;
import com.jiaoyi.lot.LotExtensionRepository;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;

@Service
public class BidService {

    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");

    private final LotRepository lots;
    private final BidRepository bids;
    private final SealCodec sealCodec;
    private final AttachmentRepository attachments;
    private final LotExtensionRepository extensions;
    private final FinanceRepository finance;
    private final AuditService audit;
    private final TimeSource timeSource;

    public BidService(LotRepository lots, BidRepository bids, SealCodec sealCodec,
                      AttachmentRepository attachments,
                      LotExtensionRepository extensions, FinanceRepository finance,
                      AuditService audit, TimeSource timeSource) {
        this.lots = lots;
        this.bids = bids;
        this.sealCodec = sealCodec;
        this.attachments = attachments;
        this.extensions = extensions;
        this.finance = finance;
        this.audit = audit;
        this.timeSource = timeSource;
    }

    /**
     * 密封提交或替换投标。同一供应商的多次提交在投标记录行上串行化；
     * 标段共享锁允许各次提交并行执行，同时与截止边界处开标事务所取的
     * 排他锁互斥。
     *
     * 使用同一个 Idempotency-Key 重放完全相同的信封时，会返回原始回执，
     * 不会产生新版本或新事件，即使重放发生在截止时间之后也是如此。
     * 将同一幂等键用于不同信封或不同标段则属于冲突。
     */
    @Transactional
    public BidReceipt submit(long lotId, CurrentUser actor, String rawIdempotencyKey, SealedEnvelope rawEnvelope) {
        return submit(lotId, actor, rawIdempotencyKey, rawEnvelope, null);
    }

    /**
     * 提交密封投标并可绑定一个尚未使用的投标附件；幂等指纹同时覆盖信封和附件 ID。
     *
     * @param lotId 标段 ID
     * @param actor 当前登录供应商
     * @param rawIdempotencyKey 客户端幂等键
     * @param rawEnvelope 原始密封信封
     * @param attachmentId 可选的 READY 投标附件 ID
     * @return 密封投标回执
     */
    @Transactional
    public BidReceipt submit(long lotId, CurrentUser actor, String rawIdempotencyKey, SealedEnvelope rawEnvelope,
                             Long attachmentId) {
        requireSupplier(actor);
        String idempotencyKey = rawIdempotencyKey == null ? "" : rawIdempotencyKey.trim();
        if (!IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw ApiException.badRequest("INVALID_IDEMPOTENCY_KEY", "Idempotency-Key 需为 8 到 64 位字母、数字、下划线或连字符");
        }
        SealedEnvelope envelope;
        try {
            envelope = sealCodec.normalizeAndValidate(rawEnvelope);
        } catch (InvalidSealedEnvelopeException e) {
            throw ApiException.badRequest("INVALID_SEALED_ENVELOPE", e.getMessage());
        }
        String ciphertextSha256 = sealCodec.ciphertextSha256(envelope);
        String fingerprint = requestFingerprint(lotId, envelope, attachmentId);

        TenderLot lot = lots.findByIdForShare(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);

        // 在检查幂等性之前，先创建（如需要）并锁定投标记录行。
        // （供应商，幂等键）唯一约束同样能处理并发的首次提交。
        /**
         * findForUpdate 的目的是拿到行数据。 后续逻辑需要 bid.id()、bid.status()、bid.currentVersion()，
         * 还得确认行确实存在，因此必须再查一次。MySQL 的 INSERT ... ON DUPLICATE KEY UPDATE 没有 RETURNING，
         * 只能靠一次 SELECT 取回实体。
         *
         * 第二次 FOR UPDATE 在同一事务里不会产生额外锁开销。 此时该行的排他锁已经被本事务持有，
         * 再执行 SELECT ... FOR UPDATE 只是读自己已锁住的行，不会升级锁，也不会增加等待；
         * 相比普通 SELECT，它只是把“这里依赖已持有排他锁”这个前提显式写出来，防止以后有人
         * 改掉 ensureBidRow 的实现后悄无声息地丢掉串行化保证
         */
        bids.ensureBidRow(lotId, actor.orgId(), now);
        Bid bid = bids.findForUpdate(lotId, actor.orgId())
                .orElseThrow(() -> new IllegalStateException("投标记录未能创建"));
        Optional<BidRevision> existing = bids.findRevisionByIdempotencyKeyForUpdate(actor.orgId(), idempotencyKey);
        if (existing.isPresent()) {
            BidRevision revision = existing.get();
            if (!fingerprint.equals(revision.requestFingerprint())) {
                throw ApiException.conflict("IDEMPOTENCY_KEY_REUSED", "同一个 Idempotency-Key 被用于不同的投标请求");
            }
            return receipt(revision);
        }

        if (lot.status() != LotStatus.PUBLISHED || !now.isBefore(lot.bidDeadline())) {
            throw ApiException.conflict("BIDDING_CLOSED", "投标已截止或标段不在投标期，不能提交或修改投标文件");
        }
        if (bid.status() != BidStatus.PENDING && bid.status() != BidStatus.SEALED
                && bid.status() != BidStatus.WITHDRAWN) {
            throw ApiException.conflict("BID_STATE_CONFLICT", "当前投标状态不允许提交");
        }
        // 担保只约束准备新写入版本的请求；既有幂等回执已在前面返回，不受之后担保状态影响。
        long requiredBondCents = extensions.bidBondCents(lotId);
        if (requiredBondCents > 0) {
            Bond bond = finance.findBondByLotAndSupplier(lotId, actor.orgId()).orElse(null);
            if (bond == null || bond.status() != BondStatus.ACTIVE) {
                throw ApiException.conflict("BOND_REQUIRED", "本标段要求有效投标担保，请先完成担保申请并等待生效");
            }
            if (bond.validUntil() != null && !now.isBefore(bond.validUntil())) {
                throw ApiException.conflict("BOND_EXPIRED", "投标保函已过期，不能用于新的投标提交");
            }
        }

        Attachment attachment = null;
        if (attachmentId != null) {
            attachment = attachments.findByIdForUpdate(attachmentId)
                    .orElseThrow(() -> ApiException.notFound("ATTACHMENT_NOT_FOUND", "附件不存在"));
            if (attachment.kind() != AttachmentKind.BID || attachment.lotId() != lotId) {
                throw ApiException.badRequest("ATTACHMENT_FORBIDDEN", "附件不属于当前标段的投标文件");
            }
            if (attachment.ownerOrgId() != actor.orgId()) {
                throw ApiException.forbidden("ATTACHMENT_FORBIDDEN", "只能使用本组织的投标附件");
            }
            if (attachment.status() != AttachmentStatus.READY || attachment.bidRevisionId() != null) {
                throw ApiException.conflict("ATTACHMENT_NOT_READY", "投标附件尚未就绪或已被其他投标版本使用");
            }
        }

        int nextVersion = bid.currentVersion() + 1;
        long revisionId = bids.insertRevision(bid.id(), lotId, actor.orgId(), nextVersion, idempotencyKey,
                fingerprint, envelope, ciphertextSha256, now);
        bids.updateAfterRevision(bid.id(), nextVersion, now);
        if (attachment != null && attachments.bindToRevision(attachment.id(), revisionId) != 1) {
            throw ApiException.conflict("ATTACHMENT_STATE_CONFLICT", "投标附件状态已变化，请刷新后重试");
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("bidId", bid.id());
        details.put("revisionId", revisionId);
        details.put("supplierOrgId", actor.orgId());
        details.put("versionNo", nextVersion);
        details.put("previousVersion", bid.currentVersion());
        details.put("ciphertextSha256", ciphertextSha256);
        details.put("submittedAt", now.toString());
        if (attachment != null) {
            details.put("attachmentId", attachment.id());
        }
        audit.append(lotId, Actor.of(actor), AuditAction.BID_SEALED, details);

        return new BidReceipt(bid.id(), lotId, nextVersion, ciphertextSha256, now);
    }

    @Transactional
    public void withdraw(long lotId, CurrentUser actor) {
        requireSupplier(actor);
        TenderLot lot = lots.findByIdForShare(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        Bid bid = bids.findForUpdate(lotId, actor.orgId())
                .orElseThrow(() -> ApiException.notFound("BID_NOT_FOUND", "尚未提交投标，无法撤回"));
        if (lot.status() != LotStatus.PUBLISHED || !now.isBefore(lot.bidDeadline())) {
            throw ApiException.conflict("BIDDING_CLOSED", "投标已截止或标段不在投标期，不能撤回");
        }
        if (bid.status() == BidStatus.WITHDRAWN) {
            // 只有在投标窗口仍开放时，重复撤回才是无害的。
            return;
        }
        if (bid.status() != BidStatus.SEALED) {
            throw ApiException.conflict("BID_STATE_CONFLICT", "当前投标状态不允许撤回");
        }
        if (bids.markWithdrawn(bid.id(), now) != 1) {
            throw ApiException.conflict("BID_STATE_CONFLICT", "撤回未生效，请刷新后重试");
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("bidId", bid.id());
        details.put("supplierOrgId", actor.orgId());
        details.put("withdrawnVersion", bid.currentVersion());
        details.put("withdrawnAt", now.toString());
        audit.append(lotId, Actor.of(actor), AuditAction.BID_WITHDRAWN, details);
    }

    private static void requireSupplier(CurrentUser actor) {
        if (actor.role() != Role.SUPPLIER) {
            throw ApiException.forbidden("ROLE_FORBIDDEN", "只有供应商可以提交或撤回投标");
        }
    }

    private static String requestFingerprint(long lotId, SealedEnvelope envelope, Long attachmentId) {
        String base = String.join("\n",
                "SEALED_ENVELOPE_V1", Long.toString(lotId), envelope.keyId(), envelope.wrappedKey(),
                envelope.iv(), envelope.ciphertext());
        // 无附件时保留原指纹算法，兼容已存在的幂等回执。
        if (attachmentId != null) {
            base = base + "\nATTACHMENT\n" + attachmentId;
        }
        return Hashes.sha256Hex(base);
    }

    private static BidReceipt receipt(BidRevision revision) {
        return new BidReceipt(revision.bidId(), revision.lotId(), revision.versionNo(),
                revision.ciphertextSha256(), revision.submittedAt());
    }
}
