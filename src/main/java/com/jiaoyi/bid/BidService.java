package com.jiaoyi.bid;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.Role;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.Hashes;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;

@Service
public class BidService {

    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");

    private final LotRepository lots;
    private final BidRepository bids;
    private final SealCodec sealCodec;
    private final AuditService audit;
    private final TimeSource timeSource;

    public BidService(LotRepository lots, BidRepository bids, SealCodec sealCodec,
                      AuditService audit, TimeSource timeSource) {
        this.lots = lots;
        this.bids = bids;
        this.sealCodec = sealCodec;
        this.audit = audit;
        this.timeSource = timeSource;
    }

    /**
     * Seal or replace a bid. Per-supplier submissions serialize on the bid row;
     * the lot shared lock lets submissions proceed in parallel while excluding
     * the opening transaction's exclusive lock at the deadline boundary.
     *
     * Replaying the same Idempotency-Key with the identical envelope returns the
     * original receipt without a new version or event, even if done after the
     * deadline. Reusing the key for a different envelope/lot is a conflict.
     */
    @Transactional
    public BidReceipt submit(long lotId, CurrentUser actor, String rawIdempotencyKey, SealedEnvelope rawEnvelope) {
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
        String fingerprint = Hashes.sha256Hex(String.join("\n",
                "SEALED_ENVELOPE_V1", Long.toString(lotId), envelope.keyId(), envelope.wrappedKey(),
                envelope.iv(), envelope.ciphertext()));

        TenderLot lot = lots.findByIdForShare(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);

        // Row is created (if needed) and locked before checking idempotency. The
        // unique (supplier, key) constraint also covers concurrent first attempts.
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

        int nextVersion = bid.currentVersion() + 1;
        long revisionId = bids.insertRevision(bid.id(), lotId, actor.orgId(), nextVersion, idempotencyKey,
                fingerprint, envelope, ciphertextSha256, now);
        bids.updateAfterRevision(bid.id(), nextVersion, now);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("bidId", bid.id());
        details.put("revisionId", revisionId);
        details.put("supplierOrgId", actor.orgId());
        details.put("versionNo", nextVersion);
        details.put("previousVersion", bid.currentVersion());
        details.put("ciphertextSha256", ciphertextSha256);
        details.put("submittedAt", now.toString());
        audit.append(lotId, Actor.of(actor), "BID_SEALED", details);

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
            // Repeating a withdrawal is harmless only while the bidding window is still open.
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
        audit.append(lotId, Actor.of(actor), "BID_WITHDRAWN", details);
    }

    private static void requireSupplier(CurrentUser actor) {
        if (actor.role() != Role.SUPPLIER) {
            throw ApiException.forbidden("ROLE_FORBIDDEN", "只有供应商可以提交或撤回投标");
        }
    }

    private static BidReceipt receipt(BidRevision revision) {
        return new BidReceipt(revision.bidId(), revision.lotId(), revision.versionNo(),
                revision.ciphertextSha256(), revision.submittedAt());
    }
}
