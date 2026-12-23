package com.jiaoyi.opening;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.attachment.Attachment;
import com.jiaoyi.attachment.AttachmentKind;
import com.jiaoyi.attachment.AttachmentRepository;
import com.jiaoyi.attachment.AttachmentStatus;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.bid.Bid;
import com.jiaoyi.bid.BidAttachmentDescriptor;
import com.jiaoyi.bid.BidDecryptionException;
import com.jiaoyi.bid.BidPayloadCodec;
import com.jiaoyi.bid.BidRepository;
import com.jiaoyi.bid.BidRevision;
import com.jiaoyi.bid.InvalidBidPayloadException;
import com.jiaoyi.bid.ParsedBidPayload;
import com.jiaoyi.bid.SealCodec;
import com.jiaoyi.bid.SealKeyUnavailableException;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;

/**
 * 自动开标。标段行就是互斥锁：开标从读取投标之前起持有 FOR UPDATE，
 * 直到事务提交。结合 BidService 所取的共享锁，每份密封投标要么在开标读取前
 * 已提交并被纳入，要么在状态变更后才到达并按逾期提交被拒绝。
 *
 * 所有写入和审计记录都在同一个事务中。进程崩溃会回滚全部操作，
 * 重试从 PUBLISHED 状态重新开始。一旦提交，status != PUBLISHED，
 * 后续重试都是无害的空操作。
 */
@Service
public class OpeningService {

    private static final int MAX_REASON_LENGTH = 255;

    private final LotRepository lots;
    private final BidRepository bids;
    private final AttachmentRepository attachments;
    private final OpeningRepository openings;
    private final SealCodec sealCodec;
    private final BidPayloadCodec payloadCodec;
    private final AuditService audit;
    private final TimeSource timeSource;

    public OpeningService(LotRepository lots, BidRepository bids, AttachmentRepository attachments,
                          OpeningRepository openings,
                          SealCodec sealCodec, BidPayloadCodec payloadCodec, AuditService audit,
                          TimeSource timeSource) {
        this.lots = lots;
        this.bids = bids;
        this.attachments = attachments;
        this.openings = openings;
        this.sealCodec = sealCodec;
        this.payloadCodec = payloadCodec;
        this.audit = audit;
        this.timeSource = timeSource;
    }

    @Transactional
    public OpeningSummary openLot(long lotId) {
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        if (lot.status() != LotStatus.PUBLISHED) {
            if (lot.status().hasOpeningDisclosure()) {
                return existingSummary(lot);
            }
            throw ApiException.conflict("OPEN_NOT_ALLOWED", "当前状态不允许开标：" + lot.status());
        }
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        if (now.isBefore(lot.bidDeadline())) {
            throw ApiException.conflict("OPEN_NOT_DUE", "未到投标截止时间，不能提前开标");
        }

        List<Bid> sealed = bids.findSealedForUpdate(lotId);
        int decrypted = 0;
        int invalid = 0;
        List<Map<String, Object>> perBidEvents = new ArrayList<>();
        List<Map<String, Object>> attachmentEvents = new ArrayList<>();

        for (Bid bid : sealed) {
            BidRevision revision = bids.findRevision(bid.id(), bid.currentVersion())
                    .orElseThrow(() -> new IllegalStateException("密封投标缺少当前版本: bidId=" + bid.id()));
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("bidId", bid.id());
            event.put("supplierOrgId", bid.supplierOrgId());
            event.put("revisionNo", revision.versionNo());
            event.put("submittedAt", revision.submittedAt().toString());
            try {
                byte[] plaintext = sealCodec.unseal(revision.envelope());
                ParsedBidPayload parsed = payloadCodec.parseAndCanonicalize(plaintext);
                Attachment boundAttachment = validateAttachment(lotId, bid, revision,
                        parsed.payload().attachment());
                openings.insert(lotId, bid.id(), revision.versionNo(), bid.supplierOrgId(),
                        OpeningOutcome.DECRYPTED, parsed.payload().priceCents(), parsed.canonicalJson(), null, now);
                if (boundAttachment != null) {
                    BidAttachmentDescriptor descriptor = parsed.payload().attachment();
                    if (attachments.markOpened(boundAttachment.id(), descriptor.key(), descriptor.iv(), now) != 1) {
                        throw new IllegalStateException("投标附件状态在开标时发生变化: attachmentId=" + boundAttachment.id());
                    }
                    event.put("attachmentId", boundAttachment.id());
                    Map<String, Object> attachmentEvent = new LinkedHashMap<>();
                    attachmentEvent.put("attachmentId", boundAttachment.id());
                    attachmentEvent.put("bidId", bid.id());
                    attachmentEvent.put("revisionNo", revision.versionNo());
                    attachmentEvent.put("fileName", boundAttachment.originalName());
                    attachmentEvent.put("sizeBytes", boundAttachment.sizeBytes());
                    attachmentEvent.put("sha256", boundAttachment.sha256());
                    attachmentEvents.add(attachmentEvent);
                }
                decrypted++;
                event.put("outcome", "DECRYPTED");
                event.put("priceCents", parsed.payload().priceCents());
            } catch (SealKeyUnavailableException e) {
                // 密钥托管或密钥轮换故障：应让整个开标失败并回滚，以便稍后重试。
                // 绝不能因为运维层面的密钥问题，就把全部投标误判为无效。
                throw e;
            } catch (BidDecryptionException | InvalidBidPayloadException e) {
                String reason = truncate(e.getMessage());
                openings.insert(lotId, bid.id(), revision.versionNo(), bid.supplierOrgId(),
                        OpeningOutcome.INVALID, null, null, reason, now);
                invalid++;
                event.put("outcome", "INVALID");
                event.put("reason", reason);
            }
            if (bids.markOpened(bid.id(), now) != 1) {
                throw new IllegalStateException("投标状态在开标时发生变化: bidId=" + bid.id());
            }
            perBidEvents.add(event);
        }

        if (lots.markOpened(lotId, now) != 1) {
            throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "标段状态已变化，请重试");
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("bidDeadline", lot.bidDeadline().toString());
        details.put("openedAt", now.toString());
        details.put("overdueMillis", Math.max(0L, now.toEpochMilli() - lot.bidDeadline().toEpochMilli()));
        details.put("sealedBids", sealed.size());
        details.put("decrypted", decrypted);
        details.put("invalid", invalid);
        audit.append(lotId, com.jiaoyi.audit.Actor.SYSTEM, AuditAction.LOT_OPENED, details);
        for (Map<String, Object> event : perBidEvents) {
            audit.append(lotId, com.jiaoyi.audit.Actor.SYSTEM, AuditAction.BID_OPENED, event);
        }
        for (Map<String, Object> event : attachmentEvents) {
            audit.append(lotId, com.jiaoyi.audit.Actor.SYSTEM, AuditAction.BID_ATTACHMENT_OPENED, event);
        }

        return new OpeningSummary(lotId, LotStatus.OPENED.name(), true, now, sealed.size(), decrypted, invalid);
    }

    private Attachment validateAttachment(long lotId, Bid bid, BidRevision revision,
                                          BidAttachmentDescriptor descriptor) {
        Attachment bound = attachments.findByBidRevisionId(revision.id()).orElse(null);
        if (bound == null) {
            if (descriptor != null) {
                throw new InvalidBidPayloadException("投标附件与密封信封不一致");
            }
            return null;
        }
        if (descriptor == null || descriptor.id() != bound.id()
                || bound.kind() != AttachmentKind.BID
                || bound.lotId() != lotId
                || bound.ownerOrgId() != bid.supplierOrgId()
                || bound.status() != AttachmentStatus.BOUND) {
            throw new InvalidBidPayloadException("投标附件与密封信封不一致");
        }
        return bound;
    }

    private OpeningSummary existingSummary(TenderLot lot) {
        List<OpeningRecord> records = openings.findByLot(lot.id());
        int decrypted = (int) records.stream().filter(r -> r.outcome() == OpeningOutcome.DECRYPTED).count();
        return new OpeningSummary(lot.id(), lot.status().name(), false, lot.openedAt(),
                records.size(), decrypted, records.size() - decrypted);
    }

    private static String truncate(String value) {
        if (value == null || value.isBlank()) {
            return "密封投标文件无法解密或格式不合法";
        }
        return value.length() <= MAX_REASON_LENGTH ? value : value.substring(0, MAX_REASON_LENGTH);
    }
}
