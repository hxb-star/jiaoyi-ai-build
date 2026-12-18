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
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;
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
 * Reads and role-scoped projections. No sealed envelope, wrapped key or
 * pre-opening price is ever included in a response: only a supplier's own
 * receipt metadata is shown before opening, and public result rows appear
 * only after the corresponding lifecycle state has been committed.
 */
@Service
public class LotQueryService {

    private final LotRepository lots;
    private final ProjectRepository projects;
    private final OrganizationRepository organizations;
    private final BidRepository bids;
    private final OpeningRepository openings;
    private final EvaluationRepository evaluations;
    private final ArchiveRepository archives;
    private final AuditService audit;
    private final TimeSource timeSource;

    public LotQueryService(LotRepository lots, ProjectRepository projects, OrganizationRepository organizations,
                           BidRepository bids, OpeningRepository openings, EvaluationRepository evaluations,
                           ArchiveRepository archives, AuditService audit, TimeSource timeSource) {
        this.lots = lots;
        this.projects = projects;
        this.organizations = organizations;
        this.bids = bids;
        this.openings = openings;
        this.evaluations = evaluations;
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
        // Server-authoritative gate for the UI button. A browser clock skew must
        // never enable/disable award; the award endpoint re-checks under a row lock.
        boolean awardable = lot.status() == LotStatus.PUBLICITY
                && lot.publicityEndAt() != null && !serverNow.isBefore(lot.publicityEndAt());
        // Candidate information is only published once the publicity state has
        // committed. EVALUATED is a short internal state; hide its candidate
        // columns until CANDIDATE_PUBLICITY_STARTED actually happens.
        boolean candidateVisible = lot.status().hasCandidateDisclosure();
        Long visibleCandidateBidId = candidateVisible ? lot.candidateBidId() : null;
        Long visibleCandidateSupplierOrgId = candidateVisible ? lot.candidateSupplierOrgId() : null;
        Long visibleCandidatePriceCents = candidateVisible ? lot.candidatePriceCents() : null;
        LotInfo lotInfo = new LotInfo(lot.id(), lot.projectId(), lot.lotNo(), lot.name(), lot.maxPriceCents(),
                lot.bidDeadline(), lot.publicitySeconds(), lot.evaluationRule(), lot.status().name(),
                lot.publishedAt(), lot.openedAt(), lot.evaluatedAt(), lot.publicityEndAt(),
                lot.awardedAt(), lot.archivedAt(), visibleCandidateBidId, visibleCandidateSupplierOrgId,
                visibleCandidatePriceCents, lot.awardedBidId(), lot.awardedSupplierOrgId(),
                lot.awardPriceCents(), lot.failureReason(), lot.createdAt(), lot.updatedAt(),
                ProjectAccess.canManage(me, project), biddingOpen, awardable);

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
