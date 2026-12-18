package com.jiaoyi.opening;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.audit.AuditService;
import com.jiaoyi.bid.Bid;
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
 * Automatic opening. The lot row is the mutex: opening holds FOR UPDATE from
 * before reading bids until commit. Together with the shared lock taken by
 * BidService, every sealed bid is either committed before opening reads it and
 * is included, or arrives after the state change and is rejected as late.
 *
 * All writes and audit entries are one transaction. A crash rolls everything
 * back; a retry starts from PUBLISHED. Once committed, status != PUBLISHED and
 * retries are harmless no-ops.
 */
@Service
public class OpeningService {

    private static final int MAX_REASON_LENGTH = 255;

    private final LotRepository lots;
    private final BidRepository bids;
    private final OpeningRepository openings;
    private final SealCodec sealCodec;
    private final BidPayloadCodec payloadCodec;
    private final AuditService audit;
    private final TimeSource timeSource;

    public OpeningService(LotRepository lots, BidRepository bids, OpeningRepository openings,
                          SealCodec sealCodec, BidPayloadCodec payloadCodec, AuditService audit,
                          TimeSource timeSource) {
        this.lots = lots;
        this.bids = bids;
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
                openings.insert(lotId, bid.id(), revision.versionNo(), bid.supplierOrgId(),
                        OpeningOutcome.DECRYPTED, parsed.payload().priceCents(), parsed.canonicalJson(), null, now);
                decrypted++;
                event.put("outcome", "DECRYPTED");
                event.put("priceCents", parsed.payload().priceCents());
            } catch (SealKeyUnavailableException e) {
                // Custody/key-rotation fault: fail and roll back the whole opening for later retry.
                // Never misclassify every bid as invalid because of an operational key problem.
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
        audit.append(lotId, com.jiaoyi.audit.Actor.SYSTEM, "LOT_OPENED", details);
        for (Map<String, Object> event : perBidEvents) {
            audit.append(lotId, com.jiaoyi.audit.Actor.SYSTEM, "BID_OPENED", event);
        }

        return new OpeningSummary(lotId, LotStatus.OPENED.name(), true, now, sealed.size(), decrypted, invalid);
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
