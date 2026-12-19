package com.jiaoyi.supervision;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.audit.AuditEntry;
import com.jiaoyi.audit.AuditRepository;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.evaluation.EvaluationRules;
import com.jiaoyi.expert.ExpertReview;
import com.jiaoyi.expert.ExpertReviewRepository;
import com.jiaoyi.expert.ExpertReviewStatus;
import com.jiaoyi.finance.Bond;
import com.jiaoyi.finance.BondStatus;
import com.jiaoyi.finance.FinanceRepository;
import com.jiaoyi.lot.LotExtensionRepository;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;
import com.jiaoyi.objection.ObjectionRepository;
import com.jiaoyi.organization.OrganizationRepository;
import com.jiaoyi.project.ProjectRepository;
import com.jiaoyi.project.TenderProject;

/** 监管只读查询、总览与 CSV 导出；筛选在服务端执行，导出不分页。 */
@Service
public class SupervisionQueryService {

    private final LotRepository lots;
    private final ProjectRepository projects;
    private final OrganizationRepository organizations;
    private final LotExtensionRepository extensions;
    private final ObjectionRepository objections;
    private final FinanceRepository finance;
    private final ExpertReviewRepository expertReviews;
    private final AuditRepository audit;

    public SupervisionQueryService(LotRepository lots, ProjectRepository projects,
                                   OrganizationRepository organizations, LotExtensionRepository extensions,
                                   ObjectionRepository objections, FinanceRepository finance,
                                   ExpertReviewRepository expertReviews, AuditRepository audit) {
        this.lots = lots;
        this.projects = projects;
        this.organizations = organizations;
        this.extensions = extensions;
        this.objections = objections;
        this.finance = finance;
        this.expertReviews = expertReviews;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public SupervisionSummary summary() {
        List<TenderLot> all = lots.findAll();
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (LotStatus status : LotStatus.values()) {
            byStatus.put(status.name(), 0L);
        }
        long maxPriceTotal = 0L;
        long blocking = 0L;
        long awarded = 0L;
        for (TenderLot lot : all) {
            byStatus.merge(lot.status().name(), 1L, Long::sum);
            maxPriceTotal += lot.maxPriceCents();
            blocking += objections.countBlocking(lot.id());
            if (lot.awardedAt() != null) {
                awarded++;
            }
        }
        List<Bond> active = finance.findBondsByStatus(BondStatus.ACTIVE);
        long activeAmount = active.stream().mapToLong(Bond::amountCents).sum();
        return new SupervisionSummary(all.size(), byStatus, maxPriceTotal, active.size(), activeAmount,
                blocking, expertReviews.countByStatus(ExpertReviewStatus.READY), awarded);
    }

    @Transactional(readOnly = true)
    public SupervisionPage<SupervisionLotView> query(String status, String keyword, Instant from, Instant to,
                                                     int page, int size) {
        List<SupervisionLotView> all = filter(status, keyword, from, to);
        int safePage = Math.max(page, 0);
        int safeSize = size <= 0 ? 20 : Math.min(size, 100);
        int total = all.size();
        long startLong = (long) safePage * safeSize;
        int start = (int) Math.min(startLong, total);
        int end = Math.min(start + safeSize, total);
        return new SupervisionPage<>(all.subList(start, end), total, safePage, safeSize);
    }

    @Transactional(readOnly = true)
    public String exportLotsCsv(String status, String keyword, Instant from, Instant to) {
        List<SupervisionLotView> rows = filter(status, keyword, from, to);
        List<String> header = List.of("项目编号", "项目名称", "标段", "采购人", "状态", "评审规则",
                "最高限价(分)", "投标担保金额(分)", "投标截止", "创建时间", "公示截止", "定标时间",
                "归档时间", "中标供应商", "中标价(分)", "有效担保数", "有效担保金额(分)",
                "阻断案件数", "专家评审状态", "专家评审轮次");
        List<List<Object>> csvRows = new ArrayList<>();
        for (SupervisionLotView row : rows) {
            csvRows.add(List.of(
                    row.projectNo(), row.projectName(), row.lotName(), row.purchaserOrgName(),
                    row.status(), row.evaluationRule(), row.maxPriceCents(), row.bidBondCents(),
                    instant(row.bidDeadline()), instant(row.createdAt()), instant(row.publicityEndAt()),
                    instant(row.awardedAt()), instant(row.archivedAt()),
                    row.awardedSupplierName() == null ? "" : row.awardedSupplierName(),
                    row.awardPriceCents() == null ? "" : row.awardPriceCents(),
                    row.activeBondCount(), row.activeBondAmountCents(), row.blockingCaseCount(),
                    row.expertReviewStatus() == null ? "" : row.expertReviewStatus(),
                    row.expertReviewRound() == null ? "" : row.expertReviewRound()));
        }
        return CsvWriter.document(header, csvRows);
    }

    @Transactional(readOnly = true)
    public String exportAuditCsv() {
        List<String> header = List.of("seq", "occurred_at", "actor_username", "action", "entity_type",
                "entity_id", "details_json", "prev_hash", "entry_hash");
        List<List<Object>> rows = new ArrayList<>();
        for (AuditEntry entry : audit.findAllOrdered()) {
            rows.add(List.of(entry.seq(), entry.occurredAt().toString(), entry.actorUsername(),
                    entry.action(), entry.entityType(), entry.entityId(), entry.detailsJson(),
                    entry.prevHash(), entry.entryHash()));
        }
        return CsvWriter.document(header, rows);
    }

    private List<SupervisionLotView> filter(String rawStatus, String rawKeyword, Instant from, Instant to) {
        String statusFilter = null;
        if (rawStatus != null && !rawStatus.isBlank()) {
            statusFilter = rawStatus.trim();
            try {
                LotStatus.valueOf(statusFilter);
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("INVALID_STATUS_FILTER", "未知的标段状态筛选值：" + statusFilter);
            }
        }
        String keyword = rawKeyword == null ? "" : rawKeyword.trim().toLowerCase(Locale.ROOT);
        Map<Long, TenderProject> projectById = new HashMap<>();
        for (TenderProject project : projects.findAll()) {
            projectById.put(project.id(), project);
        }
        List<SupervisionLotView> result = new ArrayList<>();
        for (TenderLot lot : lots.findAll()) {
            TenderProject project = projectById.get(lot.projectId());
            if (project == null) {
                continue;
            }
            if (statusFilter != null && !statusFilter.equals(lot.status().name())) {
                continue;
            }
            String purchaser = organizations.nameOf(project.purchaserOrgId());
            if (!keyword.isEmpty() && !contains(project.projectNo(), keyword)
                    && !contains(project.name(), keyword) && !contains(lot.name(), keyword)
                    && !contains(purchaser, keyword)) {
                continue;
            }
            if (from != null && lot.createdAt().isBefore(from)) {
                continue;
            }
            if (to != null && lot.createdAt().isAfter(to)) {
                continue;
            }
            result.add(toView(lot, project, purchaser));
        }
        return result;
    }

    private SupervisionLotView toView(TenderLot lot, TenderProject project, String purchaserName) {
        long bidBondCents = extensions.bidBondCents(lot.id());
        int activeCount = 0;
        long activeAmount = 0L;
        for (Bond bond : finance.findBondsByLot(lot.id())) {
            if (bond.status() == BondStatus.ACTIVE) {
                activeCount++;
                activeAmount += bond.amountCents();
            }
        }
        String expertStatus = null;
        Integer expertRound = null;
        if (EvaluationRules.EXPERT_SCORE_V1.equals(lot.evaluationRule())) {
            Optional<ExpertReview> review = expertReviews.findActive(lot.id())
                    .or(() -> expertReviews.findLatest(lot.id()));
            if (review.isPresent()) {
                expertStatus = review.get().status().name();
                expertRound = review.get().roundNo();
            }
        }
        return new SupervisionLotView(
                lot.id(),
                project.id(),
                project.projectNo(),
                project.name(),
                lot.name(),
                purchaserName,
                project.regionCode(),
                lot.status().name(),
                lot.evaluationRule(),
                lot.maxPriceCents(),
                bidBondCents,
                lot.bidDeadline(),
                lot.createdAt(),
                lot.publicityEndAt(),
                lot.awardedAt(),
                lot.archivedAt(),
                lot.awardedSupplierOrgId() == null ? null : organizations.nameOf(lot.awardedSupplierOrgId()),
                lot.awardPriceCents(),
                activeCount,
                activeAmount,
                (int) objections.countBlocking(lot.id()),
                expertStatus,
                expertRound);
    }

    private static boolean contains(String value, String lowerKeyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerKeyword);
    }

    private static String instant(Instant value) {
        return value == null ? "" : value.toString();
    }
}
