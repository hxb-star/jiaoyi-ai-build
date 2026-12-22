package com.jiaoyi.lifecycle;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.announcement.AnnouncementService;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;

/**
 * 在自动评审后启动类似法定期限的中标候选人公示窗口。
 * 截止时间由服务器时间加上冻结的项目规则计算得出。
 */
@Service
public class PublicityService {

    private final LotRepository lots;
    private final AuditService audit;
    private final AnnouncementService announcements;
    private final TimeSource timeSource;

    public PublicityService(LotRepository lots, AuditService audit, AnnouncementService announcements,
                            TimeSource timeSource) {
        this.lots = lots;
        this.audit = audit;
        this.announcements = announcements;
        this.timeSource = timeSource;
    }

    @Transactional
    public PublicitySummary startPublicity(long lotId) {
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        if (lot.status() != LotStatus.EVALUATED) {
            if (lot.status() == LotStatus.PUBLICITY || lot.status() == LotStatus.AWARDED
                    || lot.status() == LotStatus.ARCHIVED) {
                return new PublicitySummary(lotId, lot.status().name(), false, lot.publicityEndAt());
            }
            if (lot.status() == LotStatus.FAILED) {
                return new PublicitySummary(lotId, lot.status().name(), false, null);
            }
            throw ApiException.conflict("PUBLICITY_NOT_ALLOWED", "当前状态不能开始公示：" + lot.status());
        }
        if (lot.candidateBidId() == null || lot.candidatePriceCents() == null) {
            throw ApiException.conflict("NO_CANDIDATE", "没有中标候选人，不能开始公示");
        }
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        Instant end = now.plusSeconds(lot.publicitySeconds());
        if (lots.startPublicity(lotId, now, end) != 1) {
            throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "标段状态已变化，请重试");
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("candidateBidId", lot.candidateBidId());
        details.put("candidateSupplierOrgId", lot.candidateSupplierOrgId());
        details.put("candidatePriceCents", lot.candidatePriceCents());
        details.put("publicityStartedAt", now.toString());
        details.put("publicityEndAt", end.toString());
        details.put("publicitySeconds", lot.publicitySeconds());
        audit.append(lotId, Actor.SYSTEM, AuditAction.CANDIDATE_PUBLICITY_STARTED, details);
        announcements.announceCandidate(lot, end, now);
        return new PublicitySummary(lotId, LotStatus.PUBLICITY.name(), true, end);
    }
}
