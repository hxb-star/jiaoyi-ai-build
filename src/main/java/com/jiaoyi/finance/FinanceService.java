package com.jiaoyi.finance;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.Role;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.lot.LotExtension;
import com.jiaoyi.lot.LotExtensionRepository;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;
import com.jiaoyi.project.ProjectAccess;
import com.jiaoyi.project.ProjectRepository;
import com.jiaoyi.project.TenderProject;

/**
 * 投标担保的申请与查询。金额只取标段冻结要求，客户端不能自行指定；
 * 担保生效与结算必须由验签回调驱动，业务事务与审计同提交。
 */
@Service
public class FinanceService {

    private final LotRepository lots;
    private final ProjectRepository projects;
    private final LotExtensionRepository extensions;
    private final FinanceRepository finance;
    private final AuditService audit;
    private final TimeSource timeSource;

    public FinanceService(LotRepository lots, ProjectRepository projects,
                          LotExtensionRepository extensions, FinanceRepository finance,
                          AuditService audit, TimeSource timeSource) {
        this.lots = lots;
        this.projects = projects;
        this.extensions = extensions;
        this.finance = finance;
        this.audit = audit;
        this.timeSource = timeSource;
    }

    @Transactional
    public BondDetails applyBond(long lotId, CurrentUser actor, BondType bondType, Instant validUntil) {
        if (actor.role() != Role.SUPPLIER) {
            throw ApiException.forbidden("ROLE_FORBIDDEN", "只有供应商可以申请投标担保");
        }
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        if (lot.status() != LotStatus.PUBLISHED || !now.isBefore(lot.bidDeadline())) {
            throw ApiException.conflict("BIDDING_CLOSED", "当前不在投标期，不能申请投标担保");
        }
        LotExtension extension = extensions.findByLot(lotId).orElse(null);
        long required = extension == null ? 0L : extension.bidBondCents();
        if (required <= 0) {
            throw ApiException.conflict("BOND_NOT_REQUIRED", "本标段未要求投标担保");
        }
        if (finance.findBondByLotAndSupplierForUpdate(lotId, actor.orgId()).isPresent()) {
            throw ApiException.conflict("BOND_ALREADY_EXISTS", "本标段已存在担保记录，不能重复申请");
        }
        if (bondType == null) {
            throw ApiException.badRequest("BOND_TYPE_REQUIRED", "请选择现金保证金或银行保函");
        }
        if (bondType == BondType.GUARANTEE
                && (validUntil == null || !validUntil.isAfter(lot.bidDeadline()))) {
            throw ApiException.badRequest("GUARANTEE_EXPIRED", "银行保函有效期必须晚于投标截止时间");
        }
        Instant effectiveValidUntil = bondType == BondType.GUARANTEE ? validUntil : null;
        String bondNo = newNo("BD");
        String orderNo = newNo("FO");
        FinanceChannel channel = bondType.channel();
        long bondId = finance.insertBond(bondNo, lotId, actor.orgId(), bondType, required,
                BondStatus.PENDING, channel, effectiveValidUntil, actor.id(), now);
        finance.insertOrder(orderNo, bondId, FinanceOrderPurpose.ACTIVATE, channel, required,
                FinanceOrderStatus.PENDING, actor.id(), now);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("bondId", bondId);
        details.put("bondNo", bondNo);
        details.put("supplierOrgId", actor.orgId());
        details.put("bondType", bondType.name());
        details.put("amountCents", required);
        details.put("channel", channel.name());
        if (effectiveValidUntil != null) {
            details.put("validUntil", effectiveValidUntil.toString());
        }
        details.put("orderNo", orderNo);
        details.put("purpose", FinanceOrderPurpose.ACTIVATE.name());
        details.put("createdAt", now.toString());
        audit.append(lotId, Actor.of(actor), AuditAction.BID_BOND_CREATED, details);
        return detailsOf(finance.findBondById(bondId)
                .orElseThrow(() -> new IllegalStateException("新建担保不可读")));
    }

    @Transactional(readOnly = true)
    public List<BondDetails> listBonds(long lotId, CurrentUser actor) {
        TenderLot lot = lots.findById(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        if (actor.role() == Role.SUPERVISOR) {
            return finance.findBondsByLot(lotId).stream().map(this::detailsOf).toList();
        }
        if (actor.role() == Role.PURCHASER) {
            TenderProject project = projects.findById(lot.projectId())
                    .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
            ProjectAccess.requirePurchaserOwner(actor, project);
            return finance.findBondsByLot(lotId).stream().map(this::detailsOf).toList();
        }
        if (actor.role() == Role.SUPPLIER) {
            if (lot.status() == LotStatus.DRAFT) {
                throw ApiException.notFound("LOT_NOT_FOUND", "标段不存在");
            }
            return finance.findBondByLotAndSupplier(lotId, actor.orgId())
                    .map(this::detailsOf).stream().toList();
        }
        throw ApiException.forbidden("BOND_VIEW_FORBIDDEN", "当前账号无权查看该标段担保");
    }

    private BondDetails detailsOf(Bond bond) {
        return new BondDetails(bond, finance.findOrdersByBond(bond.id()));
    }

    private static String newNo(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().replace("-", "")
                .substring(0, 24).toUpperCase(Locale.ROOT);
    }
}
