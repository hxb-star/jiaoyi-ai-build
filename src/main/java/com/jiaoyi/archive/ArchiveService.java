package com.jiaoyi.archive;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.announcement.AnnouncementRepository;
import com.jiaoyi.attachment.Attachment;
import com.jiaoyi.attachment.AttachmentRepository;
import com.jiaoyi.attachment.AttachmentStatus;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.Hashes;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.evaluation.EvaluationRepository;
import com.jiaoyi.expert.ExpertReviewRepository;
import com.jiaoyi.expert.ExpertScoreRepository;
import com.jiaoyi.finance.Bond;
import com.jiaoyi.finance.FinanceOrder;
import com.jiaoyi.finance.FinanceRepository;
import com.jiaoyi.finance.FinanceSettlementService;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;
import com.jiaoyi.objection.ObjectionRepository;
import com.jiaoyi.opening.OpeningRepository;
import com.jiaoyi.project.ProjectAccess;
import com.jiaoyi.project.ProjectRepository;
import com.jiaoyi.project.TenderProject;

/**
 * 以内容确定的快照完成归档（快照包含项目、标段、开标记录、评审结果，
 * 以及生成快照时的审计链位置），并保存实际持久化 JSON 的 SHA-256 摘要。
 */
@Service
public class ArchiveService {

    private final LotRepository lots;
    private final ProjectRepository projects;
    private final AttachmentRepository attachments;
    private final OpeningRepository openings;
    private final EvaluationRepository evaluations;
    private final ArchiveRepository archives;
    private final AuditService audit;
    private final FinanceSettlementService financeSettlement;
    private final FinanceRepository finance;
    private final AnnouncementRepository announcements;
    private final ObjectionRepository objections;
    private final ExpertReviewRepository expertReviews;
    private final ExpertScoreRepository expertScores;
    private final TimeSource timeSource;
    private final ObjectMapper objectMapper;

    public ArchiveService(LotRepository lots, ProjectRepository projects, AttachmentRepository attachments,
                          OpeningRepository openings,
                          EvaluationRepository evaluations, ArchiveRepository archives, AuditService audit,
                          FinanceSettlementService financeSettlement, FinanceRepository finance,
                          AnnouncementRepository announcements, ObjectionRepository objections,
                          ExpertReviewRepository expertReviews, ExpertScoreRepository expertScores,
                          TimeSource timeSource, ObjectMapper objectMapper) {
        this.lots = lots;
        this.projects = projects;
        this.attachments = attachments;
        this.openings = openings;
        this.evaluations = evaluations;
        this.archives = archives;
        this.audit = audit;
        this.financeSettlement = financeSettlement;
        this.finance = finance;
        this.announcements = announcements;
        this.objections = objections;
        this.expertReviews = expertReviews;
        this.expertScores = expertScores;
        this.timeSource = timeSource;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public ArchiveRecord archive(long lotId, CurrentUser actor) {
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        TenderProject project = projects.findById(lot.projectId())
                .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
        ProjectAccess.requirePurchaserOwner(actor, project);
        if (lot.status() == LotStatus.ARCHIVED) {
            return archives.findById(lotId)
                    .orElseThrow(() -> new IllegalStateException("已归档标段缺少归档快照: " + lotId));
        }
        if (lot.status() != LotStatus.AWARDED && lot.status() != LotStatus.FAILED) {
            throw ApiException.conflict("ARCHIVE_NOT_ALLOWED", "只有已定标或已流标的标段可以归档，当前状态：" + lot.status());
        }

        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        // 归档快照生成前先补齐应退/应解除担保订单；这些订单的审计在锁定链头之前完成。
        financeSettlement.requestArchiveSettlements(lotId, now, Actor.of(actor), actor.id());
        // 必须在生成快照之前锁定链头，并一直持有到本事务提交。
        // 因此，快照中的审计链头正是 LOT_ARCHIVED 事件的直接前驱，
        // 中间不会穿插其他标段的事件。
        String auditHeadBeforeArchive = audit.lockHeadForCurrentTransaction();
        List<Bond> bonds = finance.findBondsByLot(lotId);
        List<FinanceOrder> orders = new ArrayList<>();
        for (Bond bond : bonds) {
            orders.addAll(finance.findOrdersByBond(bond.id()));
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion", "3");
        snapshot.put("generatedAt", now.toString());
        snapshot.put("regionCode", project.regionCode());
        snapshot.put("project", project);
        snapshot.put("lot", lot);
        snapshot.put("openingRecords", openings.findByLot(lotId));
        snapshot.put("evaluationResults", evaluations.findByLot(lotId));
        snapshot.put("announcements", announcements.findByLot(lotId));
        snapshot.put("financeBonds", bonds);
        snapshot.put("financeOrders", orders);
        snapshot.put("objectionCases", objections.findByLot(lotId));
        snapshot.put("expertReviews", expertReviews.findByLot(lotId));
        snapshot.put("expertScores", expertScores.findByLot(lotId));
        List<Map<String, Object>> attachmentViews = new ArrayList<>();
        for (Attachment attachment : attachments.findByLot(lotId)) {
            if (attachment.status() == AttachmentStatus.DELETED) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", attachment.id());
            item.put("lotId", attachment.lotId());
            item.put("kind", attachment.kind().name());
            item.put("ownerOrgId", attachment.ownerOrgId());
            item.put("uploadedBy", attachment.uploadedBy());
            item.put("originalName", attachment.originalName());
            item.put("contentType", attachment.contentType());
            item.put("sizeBytes", attachment.sizeBytes());
            item.put("sha256", attachment.sha256());
            item.put("status", attachment.status().name());
            item.put("bidRevisionId", attachment.bidRevisionId());
            item.put("createdAt", attachment.createdAt());
            item.put("completedAt", attachment.completedAt());
            item.put("openedAt", attachment.openedAt());
            attachmentViews.add(item);
        }
        snapshot.put("attachments", attachmentViews);
        snapshot.put("auditHeadHashBeforeArchive", auditHeadBeforeArchive);

        String snapshotJson;
        try {
            snapshotJson = objectMapper.writeValueAsString(snapshot);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("归档快照序列化失败", e);
        }
        String snapshotSha256 = Hashes.sha256Hex(snapshotJson);
        archives.insert(lotId, snapshotJson, snapshotSha256, auditHeadBeforeArchive, actor.id(), now);
        if (lots.markArchived(lotId, lot.status(), now) != 1) {
            throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "标段状态已变化，请刷新后重试");
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("archivedAt", now.toString());
        details.put("previousStatus", lot.status().name());
        details.put("snapshotSha256", snapshotSha256);
        details.put("auditHeadHashBeforeArchive", auditHeadBeforeArchive);
        audit.append(lotId, Actor.of(actor), AuditAction.LOT_ARCHIVED, details);
        return new ArchiveRecord(lotId, snapshotJson, snapshotSha256, auditHeadBeforeArchive, actor.id(), now);
    }
}
