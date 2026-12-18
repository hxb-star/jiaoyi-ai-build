package com.jiaoyi.archive;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.Hashes;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.evaluation.EvaluationRepository;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;
import com.jiaoyi.opening.OpeningRepository;
import com.jiaoyi.project.ProjectAccess;
import com.jiaoyi.project.ProjectRepository;
import com.jiaoyi.project.TenderProject;

/**
 * Closes the archive with a deterministic-content snapshot (project, lot,
 * opening records, evaluation results and the audit chain point it was
 * taken at) and stores the SHA-256 of the exact JSON persisted.
 */
@Service
public class ArchiveService {

    private final LotRepository lots;
    private final ProjectRepository projects;
    private final OpeningRepository openings;
    private final EvaluationRepository evaluations;
    private final ArchiveRepository archives;
    private final AuditService audit;
    private final TimeSource timeSource;
    private final ObjectMapper objectMapper;

    public ArchiveService(LotRepository lots, ProjectRepository projects, OpeningRepository openings,
                          EvaluationRepository evaluations, ArchiveRepository archives, AuditService audit,
                          TimeSource timeSource, ObjectMapper objectMapper) {
        this.lots = lots;
        this.projects = projects;
        this.openings = openings;
        this.evaluations = evaluations;
        this.archives = archives;
        this.audit = audit;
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
        // Lock the chain head BEFORE snapshotting and hold it until this transaction
        // commits. The snapshot's audit head is therefore the immediate predecessor
        // of LOT_ARCHIVED, with no other lot's events interleaving between them.
        String auditHeadBeforeArchive = audit.lockHeadForCurrentTransaction();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion", "1");
        snapshot.put("generatedAt", now.toString());
        snapshot.put("regionCode", project.regionCode());
        snapshot.put("project", project);
        snapshot.put("lot", lot);
        snapshot.put("openingRecords", openings.findByLot(lotId));
        snapshot.put("evaluationResults", evaluations.findByLot(lotId));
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
        audit.append(lotId, Actor.of(actor), "LOT_ARCHIVED", details);
        return new ArchiveRecord(lotId, snapshotJson, snapshotSha256, auditHeadBeforeArchive, actor.id(), now);
    }
}
