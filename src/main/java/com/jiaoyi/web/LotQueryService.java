package com.jiaoyi.web;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.jiaoyi.archive.ArchiveRecord;
import com.jiaoyi.archive.ArchiveRepository;
import com.jiaoyi.audit.AuditEntry;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.audit.AuditVerification;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.Role;
import com.jiaoyi.bid.Bid;
import com.jiaoyi.bid.BidRepository;
import com.jiaoyi.bid.BidRevision;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.evaluation.EvaluationRepository;
import com.jiaoyi.evaluation.EvaluationResult;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotExtensionRepository;
import com.jiaoyi.lot.LotExtension;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;
import com.jiaoyi.objection.ObjectionRepository;
import com.jiaoyi.opening.OpeningRecord;
import com.jiaoyi.opening.OpeningRepository;
import com.jiaoyi.organization.OrganizationRepository;
import com.jiaoyi.project.ProjectAccess;
import com.jiaoyi.project.ProjectRepository;
import com.jiaoyi.project.TenderProject;
import com.jiaoyi.web.ApiDtos.ArchiveView;
import com.jiaoyi.web.ApiDtos.AuditEntryView;
import com.jiaoyi.web.ApiDtos.AuditVerifyResponse;
import com.jiaoyi.web.ApiDtos.BidView;
import com.jiaoyi.web.ApiDtos.EvaluationResultView;
import com.jiaoyi.web.ApiDtos.LotDetailResponse;
import com.jiaoyi.web.ApiDtos.LotInfo;
import com.jiaoyi.web.ApiDtos.LotSummaryResponse;
import com.jiaoyi.web.ApiDtos.MeResponse;
import com.jiaoyi.web.ApiDtos.OpeningResultView;
import com.jiaoyi.web.ApiDtos.ProjectInfo;
import com.jiaoyi.web.ApiDtos.WinnerView;

/**
 * 读取数据并按角色生成视图投影。任何响应都不会包含密封信封、wrappedKey 或
 * 开标前的价格：开标前只显示供应商自己的回执元数据，
 * 公开结果行只有在对应生命周期状态提交后才会出现。
 */
@Service
public class LotQueryService {

    private final LotRepository lots;
    private final ProjectRepository projects;
    private final OrganizationRepository organizations;
    private final BidRepository bids;
    private final OpeningRepository openings;
    private final EvaluationRepository evaluations;
    private final LotExtensionRepository extensions;
    private final ObjectionRepository objections;
    private final ArchiveRepository archives;
    private final AuditService audit;
    private final TimeSource timeSource;

    public LotQueryService(LotRepository lots, ProjectRepository projects, OrganizationRepository organizations,
                           BidRepository bids, OpeningRepository openings, EvaluationRepository evaluations,
                           LotExtensionRepository extensions, ObjectionRepository objections,
                           ArchiveRepository archives, AuditService audit, TimeSource timeSource) {
        this.lots = lots;
        this.projects = projects;
        this.organizations = organizations;
        this.bids = bids;
        this.openings = openings;
        this.evaluations = evaluations;
        this.extensions = extensions;
        this.objections = objections;
        this.archives = archives;
        this.audit = audit;
        this.timeSource = timeSource;
    }

    public MeResponse me(CurrentUser user) {
        return new MeResponse(user.id(), user.username(), user.displayName(), user.role().name(),
                user.orgId(), organizations.nameOf(user.orgId()));
    }

    public List<LotSummaryResponse> list(CurrentUser me) {
        Map<Long, TenderProject> projectById = new HashMap<>();
        for (TenderProject project : projects.findAll()) {
            projectById.put(project.id(), project);
        }
        List<LotSummaryResponse> result = new ArrayList<>();
        for (TenderLot lot : lots.findAll()) {
            TenderProject project = projectById.get(lot.projectId());
            if (project == null) {
                continue;
            }
            if (me.role() == Role.SUPPLIER && lot.status() == LotStatus.DRAFT) {
                continue;
            }
            if (me.role() == Role.PURCHASER && project.purchaserOrgId() != me.orgId()) {
                continue;
            }
            Long publicPrice = lot.status().hasCandidateDisclosure()
                    ? (lot.awardPriceCents() != null ? lot.awardPriceCents() : lot.candidatePriceCents())
                    : null;
            result.add(new LotSummaryResponse(
                    lot.id(), project.id(), project.projectNo(), project.name(), project.description(),
                    lot.status().name(), lot.maxPriceCents(), lot.bidDeadline(), lot.openedAt(), lot.evaluatedAt(),
                    lot.publicityEndAt(), lot.awardedAt(), lot.archivedAt(),
                    organizations.nameOf(project.purchaserOrgId()), publicPrice,
                    ProjectAccess.canManage(me, project)));
        }
        return result;
    }

    public LotDetailResponse detail(long lotId, CurrentUser me) {
        TenderLot lot = lots.findById(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        TenderProject project = projects.findById(lot.projectId())
                .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
        if (me.role() == Role.SUPPLIER && lot.status() == LotStatus.DRAFT) {
            throw ApiException.notFound("LOT_NOT_FOUND", "标段不存在");
        }
        if (me.role() == Role.PURCHASER && project.purchaserOrgId() != me.orgId()) {
            throw ApiException.forbidden("NOT_PROJECT_OWNER", "无权查看其他采购人的项目");
        }
        String purchaserName = organizations.nameOf(project.purchaserOrgId());
        ProjectInfo projectInfo = new ProjectInfo(project.id(), project.projectNo(), project.regionCode(),
                project.name(), project.description(), project.purchaserOrgId(), purchaserName,
                project.createdBy(), project.createdAt(), project.updatedAt());
        Instant serverNow = timeSource.now();
        boolean biddingOpen = lot.status() == LotStatus.PUBLISHED
                && serverNow.isBefore(lot.bidDeadline());
        // UI 按钮以服务端判定为准。浏览器时钟偏差
        // 绝不能决定定标按钮的启用或禁用；定标接口会在行锁下再次校验。
        int blockingCaseCount = (int) objections.countBlocking(lotId);
        boolean awardable = lot.status() == LotStatus.PUBLICITY
                && lot.publicityEndAt() != null && !serverNow.isBefore(lot.publicityEndAt())
                && blockingCaseCount == 0;
        // 候选人信息只有在公示状态提交后才会公开。
        // EVALUATED 是一个短暂的内部状态；在 CANDIDATE_PUBLICITY_STARTED
        // 实际发生之前，应隐藏候选人相关字段。
        boolean candidateVisible = lot.status().hasCandidateDisclosure();
        Long visibleCandidateBidId = candidateVisible ? lot.candidateBidId() : null;
        Long visibleCandidateSupplierOrgId = candidateVisible ? lot.candidateSupplierOrgId() : null;
        Long visibleCandidatePriceCents = candidateVisible ? lot.candidatePriceCents() : null;
        LotExtension extension = extensions.findByLot(lotId).orElse(null);
        long bidBondCents = extension == null ? 0L : extension.bidBondCents();
        boolean canViewExpertPanel = me.role() == Role.SUPERVISOR
                || (me.role() == Role.PURCHASER && ProjectAccess.canManage(me, project));
        List<Long> expertScorerIds = canViewExpertPanel && extension != null
                ? extension.expertScorerIds() : List.of();
        Long expertReviewerUserId = canViewExpertPanel && extension != null
                ? extension.expertReviewerUserId() : null;
        LotInfo lotInfo = new LotInfo(lot.id(), lot.projectId(), lot.lotNo(), lot.name(), lot.maxPriceCents(),
                lot.bidDeadline(), lot.publicitySeconds(), lot.evaluationRule(), lot.status().name(),
                lot.publishedAt(), lot.openedAt(), lot.evaluatedAt(), lot.publicityEndAt(),
                lot.awardedAt(), lot.archivedAt(), visibleCandidateBidId, visibleCandidateSupplierOrgId,
                visibleCandidatePriceCents, lot.awardedBidId(), lot.awardedSupplierOrgId(),
                lot.awardPriceCents(), lot.failureReason(), lot.createdAt(), lot.updatedAt(),
                ProjectAccess.canManage(me, project), biddingOpen, awardable, bidBondCents,
                blockingCaseCount, expertScorerIds, expertReviewerUserId);

        List<OpeningResultView> openingViews = new ArrayList<>();
        if (lot.status().hasOpeningDisclosure()) {
            for (OpeningRecord record : openings.findByLot(lotId)) {
                openingViews.add(new OpeningResultView(record.bidId(),
                        organizations.nameOf(record.supplierOrgId()), record.priceCents(),
                        record.outcome().name(), record.reason(), record.openedAt()));
            }
        }
        List<EvaluationResultView> evaluationViews = new ArrayList<>();
        if (lot.status().hasEvaluationDisclosure()) {
            for (EvaluationResult result : evaluations.findByLot(lotId)) {
                evaluationViews.add(new EvaluationResultView(result.bidId(),
                        organizations.nameOf(result.supplierOrgId()), result.outcome(), result.priceCents(),
                        result.reason(), result.rankNo(), result.evaluatedAt()));
            }
        }
        BidView myBid = null;
        if (me.role() == Role.SUPPLIER) {
            Bid bid = bids.findByLotAndSupplier(lotId, me.orgId()).orElse(null);
            if (bid != null) {
                BidRevision revision = bids.findCurrentRevision(bid.id()).orElse(null);
                if (revision != null) {
                    myBid = new BidView(bid.id(), bid.status().name(), bid.currentVersion(),
                            revision.ciphertextSha256(), revision.submittedAt());
                }
            }
        }
        WinnerView winner = null;
        if (lot.status().hasCandidateDisclosure() && lot.candidateBidId() != null
                && lot.candidateSupplierOrgId() != null && lot.candidatePriceCents() != null) {
            winner = new WinnerView(lot.candidateBidId(), lot.candidateSupplierOrgId(),
                    organizations.nameOf(lot.candidateSupplierOrgId()), lot.candidatePriceCents());
        }
        ArchiveView archive = null;
        if (lot.status() == LotStatus.ARCHIVED) {
            ArchiveRecord record = archives.findById(lotId).orElse(null);
            if (record != null) {
                archive = new ArchiveView(record.lotId(), record.snapshotSha256(), record.auditHeadHash(),
                        record.createdAt());
            }
        }
        return new LotDetailResponse(projectInfo, lotInfo, openingViews, evaluationViews, myBid, winner, archive);
    }

    public List<AuditEntryView> auditForLot(long lotId, CurrentUser me) {
        TenderLot lot = lots.findById(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        TenderProject project = projects.findById(lot.projectId())
                .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
        boolean allowed = me.role() == Role.SUPERVISOR
                || (me.role() == Role.PURCHASER && me.orgId() == project.purchaserOrgId());
        if (!allowed) {
            throw ApiException.forbidden("AUDIT_FORBIDDEN", "只有本项目采购人或监管人员可以查看审计记录");
        }
        List<AuditEntryView> views = new ArrayList<>();
        for (AuditEntry entry : audit.findForLot(lotId)) {
            views.add(new AuditEntryView(entry.seq(), entry.occurredAt(), entry.actorUsername(), entry.action(),
                    entry.entityType(), entry.entityId(), entry.detailsJson(), entry.prevHash(), entry.entryHash()));
        }
        return views;
    }

    public AuditVerifyResponse verifyAudit(CurrentUser me) {
        if (me.role() != Role.PURCHASER && me.role() != Role.SUPERVISOR) {
            throw ApiException.forbidden("AUDIT_FORBIDDEN", "只有采购人或监管人员可以校验审计链");
        }
        AuditVerification verification = audit.verify();
        return new AuditVerifyResponse(verification.valid(), verification.totalEntries(),
                verification.brokenAtSeq(), verification.headHash());
    }
}
