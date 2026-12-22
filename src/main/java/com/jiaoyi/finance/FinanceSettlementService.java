package com.jiaoyi.finance;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;
import com.jiaoyi.project.ProjectAccess;
import com.jiaoyi.project.ProjectRepository;
import com.jiaoyi.project.TenderProject;

/**
 * 担保结算与补偿：定标退还落标人、归档退还剩余有效担保、成立异议终止时退还全部，
 * 以及中标人在归档前被没收。所有订单创建都锁定担保行，并与数据库唯一索引一起防止重复待处理单。
 */
@Service
public class FinanceSettlementService {

    private final LotRepository lots;
    private final ProjectRepository projects;
    private final FinanceRepository finance;
    private final AuditService audit;
    private final TimeSource timeSource;

    public FinanceSettlementService(LotRepository lots, ProjectRepository projects,
                                    FinanceRepository finance, AuditService audit,
                                    TimeSource timeSource) {
        this.lots = lots;
        this.projects = projects;
        this.finance = finance;
        this.audit = audit;
        this.timeSource = timeSource;
    }

    /** 定标后：为未中标且仍 ACTIVE 的担保创建退款/解除订单。调用方事务已持有标段行锁。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int requestAwardSettlements(long lotId, Instant now, Actor actor, long createdByUserId) {
        TenderLot lot = lots.findById(lotId)
                .orElseThrow(() -> new IllegalStateException("结算时标段不可读: " + lotId));
        if (lot.awardedSupplierOrgId() == null) {
            return 0;
        }
        int created = 0;
        for (Bond bond : finance.findBondsByLot(lotId)) {
            if (bond.status() != BondStatus.ACTIVE
                    || bond.supplierOrgId() == lot.awardedSupplierOrgId()) {
                continue;
            }
            if (ensureSettlementOrder(bond.id(), settlementPurpose(bond), actor, createdByUserId,
                    now, "AWARD_LOSER") != null) {
                created++;
            }
        }
        return created;
    }

    /** 归档前（或补偿时）：为仍有 ACTIVE 担保的标段创建退还/解除单，待处理没收单除外。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int requestArchiveSettlements(long lotId, Instant now, Actor actor, long createdByUserId) {
        return requestAllActiveSettlements(lotId, now, actor, createdByUserId, "ARCHIVE");
    }

    /** 异议成立终止采购：立即为所有 ACTIVE 担保创建退还/解除订单，不等归档。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int requestTerminationSettlements(long lotId, Instant now, Actor actor, long createdByUserId) {
        return requestAllActiveSettlements(lotId, now, actor, createdByUserId, "TERMINATION");
    }

    private int requestAllActiveSettlements(long lotId, Instant now, Actor actor,
                                            long createdByUserId, String reason) {
        int created = 0;
        for (Bond bond : finance.findBondsByLot(lotId)) {
            if (bond.status() != BondStatus.ACTIVE) {
                continue;
            }
            if (ensureSettlementOrder(bond.id(), settlementPurpose(bond), actor, createdByUserId,
                    now, reason) != null) {
                created++;
            }
        }
        return created;
    }

    /** 采购人在 AWARDED 后、归档前对中标担保发起没收。 */
    @Transactional
    public BondDetails requestForfeit(long lotId, long bondId, CurrentUser actor) {
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        TenderProject project = projects.findById(lot.projectId())
                .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
        ProjectAccess.requirePurchaserOwner(actor, project);
        if (lot.status() != LotStatus.AWARDED) {
            throw ApiException.conflict("FORFEIT_NOT_ALLOWED", "只有已定标且尚未归档的标段可以发起担保没收");
        }
        Bond bond = finance.findBondForUpdate(bondId)
                .orElseThrow(() -> ApiException.notFound("BOND_NOT_FOUND", "担保不存在"));
        if (bond.lotId() != lotId || lot.awardedSupplierOrgId() == null
                || bond.supplierOrgId() != lot.awardedSupplierOrgId()) {
            throw ApiException.conflict("FORFEIT_NOT_ALLOWED", "只能没收本项目中标供应商的担保");
        }
        if (bond.status() != BondStatus.ACTIVE) {
            throw ApiException.conflict("BOND_STATE_CONFLICT", "只有已生效的担保可以发起没收，当前状态：" + bond.status());
        }
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        FinanceOrder order = ensureSettlementOrder(bond.id(), FinanceOrderPurpose.FORFEIT,
                Actor.of(actor), actor.id(), now, "FORFEIT");
        if (order == null) {
            throw ApiException.conflict("SETTLEMENT_ALREADY_PENDING", "该担保已有待处理的结算订单");
        }
        Bond updated = finance.findBondById(bondId).orElseThrow();
        return new BondDetails(updated, finance.findOrdersByBond(bondId));
    }

    /**
     * 到期补偿：处理渠道延迟激活、退款失败重试与定标/归档遗漏。
     * 每轮重新锁标段与担保行；补偿本身幂等，重复/并发调用只会有一笔 PENDING 订单。
     */
    @Transactional
    public int settleTerminalLots() {
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        int created = 0;
        for (LotStatus status : new LotStatus[] {LotStatus.AWARDED, LotStatus.ARCHIVED, LotStatus.FAILED}) {
            for (Long lotId : lots.findIdsByStatus(status)) {
                TenderLot locked = lots.findByIdForUpdate(lotId).orElse(null);
                if (locked == null || locked.status() != status) {
                    continue;
                }
                TenderProject project = projects.findById(locked.projectId()).orElse(null);
                if (project == null) {
                    continue;
                }
                for (Bond bond : finance.findBondsByLot(lotId)) {
                    if (bond.status() != BondStatus.ACTIVE) {
                        continue;
                    }
                    if (status == LotStatus.AWARDED
                            && bond.supplierOrgId() == locked.awardedSupplierOrgId()) {
                        // 中标担保在定标后等待采购人决定是否没收，归档时再结算。
                        continue;
                    }
                    String reason = switch (status) {
                        case AWARDED -> "AWARD_LOSER_COMPENSATION";
                        case ARCHIVED -> "ARCHIVE_COMPENSATION";
                        default -> "FAILED_COMPENSATION";
                    };
                    if (ensureSettlementOrder(bond.id(), settlementPurpose(bond), Actor.SYSTEM,
                            project.createdBy(), now, reason) != null) {
                        created++;
                    }
                }
            }
        }
        return created;
    }

    /**
     * 创建结算订单的唯一入口：锁担保行后检查 ACTIVE、无任何待处理结算单，
     * 若为退还/解除还需排除待处理的没收单（避免与中标还没收冲突）。
     */
    private FinanceOrder ensureSettlementOrder(long bondId, FinanceOrderPurpose purpose, Actor actor,
                                               long createdByUserId, Instant now, String reason) {
        Bond bond = finance.findBondForUpdate(bondId).orElse(null);
        if (bond == null || bond.status() != BondStatus.ACTIVE) {
            return null;
        }
        if (finance.hasPendingSettlementOrder(bondId)) {
            return null;
        }
        if (purpose != FinanceOrderPurpose.FORFEIT
                && finance.hasPendingOrderOfPurpose(bondId, FinanceOrderPurpose.FORFEIT)) {
            return null;
        }
        String orderNo = "FO-" + UUID.randomUUID().toString().replace("-", "")
                .substring(0, 24).toUpperCase(Locale.ROOT);
        finance.insertOrder(orderNo, bondId, purpose, bond.channel(), bond.amountCents(),
                FinanceOrderStatus.PENDING, createdByUserId, now);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("bondId", bond.id());
        details.put("bondNo", bond.bondNo());
        details.put("orderNo", orderNo);
        details.put("purpose", purpose.name());
        details.put("amountCents", bond.amountCents());
        details.put("reason", reason);
        details.put("requestedAt", now.toString());
        audit.append(bond.lotId(), actor, AuditAction.BOND_SETTLEMENT_REQUESTED, details);
        return finance.findOrderByOrderNo(orderNo).orElseThrow();
    }

    private static FinanceOrderPurpose settlementPurpose(Bond bond) {
        return bond.bondType() == BondType.CASH
                ? FinanceOrderPurpose.REFUND : FinanceOrderPurpose.RELEASE;
    }
}
