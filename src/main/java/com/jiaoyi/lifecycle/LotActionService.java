package com.jiaoyi.lifecycle;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.finance.FinanceSettlementService;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;
import com.jiaoyi.project.ProjectAccess;
import com.jiaoyi.project.ProjectRepository;
import com.jiaoyi.project.TenderProject;

/**
 * 自动评审和公示之后的人工决策。只有所属采购人组织在公示期届满后才能定标；
 * 并且只能授予按冻结规则计算出的中标候选人，绝不能临时指定价格。
 */
@Service
public class LotActionService {

    private final LotRepository lots;
    private final ProjectRepository projects;
    private final AuditService audit;
    private final FinanceSettlementService financeSettlement;
    private final TimeSource timeSource;

    public LotActionService(LotRepository lots, ProjectRepository projects, AuditService audit,
                            FinanceSettlementService financeSettlement, TimeSource timeSource) {
        this.lots = lots;
        this.projects = projects;
        this.audit = audit;
        this.financeSettlement = financeSettlement;
        this.timeSource = timeSource;
    }

    @Transactional
    public void award(long lotId, CurrentUser actor) {
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        TenderProject project = projects.findById(lot.projectId())
                .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
        ProjectAccess.requirePurchaserOwner(actor, project);
        if (lot.status() != LotStatus.PUBLICITY) {
            throw ApiException.conflict("AWARD_NOT_ALLOWED", "只有公示中的标段可以定标，当前状态：" + lot.status());
        }
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        if (lot.publicityEndAt() == null || now.isBefore(lot.publicityEndAt())) {
            throw ApiException.conflict("PUBLICITY_NOT_ENDED", "公示期尚未届满，不能定标");
        }
        if (lot.candidateBidId() == null || lot.candidateSupplierOrgId() == null
                || lot.candidatePriceCents() == null) {
            throw ApiException.conflict("NO_CANDIDATE", "没有中标候选人，不能定标");
        }
        if (lots.markAwarded(lotId, now) != 1) {
            throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "标段状态已变化，请刷新后重试");
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("awardedBidId", lot.candidateBidId());
        details.put("awardedSupplierOrgId", lot.candidateSupplierOrgId());
        details.put("awardPriceCents", lot.candidatePriceCents());
        details.put("awardedAt", now.toString());
        details.put("publicityEndAt", lot.publicityEndAt().toString());
        audit.append(lotId, Actor.of(actor), "LOT_AWARDED", details);
        financeSettlement.requestAwardSettlements(lotId, now, Actor.of(actor), actor.id());
    }
}
