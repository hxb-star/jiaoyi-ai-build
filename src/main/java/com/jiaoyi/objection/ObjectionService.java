package com.jiaoyi.objection;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.Role;
import com.jiaoyi.bid.Bid;
import com.jiaoyi.bid.BidRepository;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;
import com.jiaoyi.project.ProjectAccess;
import com.jiaoyi.project.ProjectRepository;
import com.jiaoyi.project.TenderProject;

/**
 * 公示期异议/投诉：提交与处理都先锁标段行，使案件与定标串行化；
 * OPEN 或 UPHELD 计入阻断，只有 REJECTED 解除阻断。
 */
@Service
public class ObjectionService {

    private final ObjectionRepository cases;
    private final LotRepository lots;
    private final ProjectRepository projects;
    private final BidRepository bids;
    private final AuditService audit;
    private final TimeSource timeSource;

    public ObjectionService(ObjectionRepository cases, LotRepository lots, ProjectRepository projects,
                            BidRepository bids, AuditService audit, TimeSource timeSource) {
        this.cases = cases;
        this.lots = lots;
        this.projects = projects;
        this.bids = bids;
        this.audit = audit;
        this.timeSource = timeSource;
    }

    @Transactional
    public ObjectionCase file(long lotId, CurrentUser actor, String rawType, String rawTitle,
                              String rawContent) {
        if (actor.role() != Role.SUPPLIER) {
            throw ApiException.forbidden("ROLE_FORBIDDEN", "只有供应商可以提交异议或投诉");
        }
        ObjectionCaseType type = parseType(rawType);
        String title = rawTitle == null ? "" : rawTitle.trim();
        String content = rawContent == null ? "" : rawContent.trim();
        if (title.length() < 2 || title.length() > 200) {
            throw ApiException.badRequest("VALIDATION_ERROR", "案件标题需为 2 到 200 个字符");
        }
        if (content.length() < 5 || content.length() > 2000) {
            throw ApiException.badRequest("VALIDATION_ERROR", "案件内容需为 5 到 2000 个字符");
        }
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        if (lot.status() != LotStatus.PUBLICITY || lot.publicityEndAt() == null
                || !now.isBefore(lot.publicityEndAt())) {
            throw ApiException.conflict("PUBLICITY_CLOSED", "只有中标候选人公示期内可以提交异议或投诉");
        }
        Bid bid = bids.findByLotAndSupplier(lotId, actor.orgId()).orElse(null);
        if (bid == null || bid.currentVersion() <= 0) {
            throw ApiException.forbidden("NOT_A_BIDDER", "只有参与本标段投标的供应商可以提交异议或投诉");
        }
        long caseId = cases.insert(lotId, actor.orgId(), actor.id(), type, title, content,
                ObjectionCaseStatus.OPEN, now);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("caseId", caseId);
        details.put("caseType", type.name());
        details.put("title", title);
        details.put("supplierOrgId", actor.orgId());
        details.put("filedAt", now.toString());
        audit.append(lotId, Actor.of(actor),
                type == ObjectionCaseType.OBJECTION
                        ? AuditAction.OBJECTION_FILED : AuditAction.COMPLAINT_FILED, details);
        return cases.findById(caseId).orElseThrow();
    }

    @Transactional
    public ObjectionCase decide(long caseId, CurrentUser actor, String rawDecision, String rawNote) {
        ObjectionCase snapshot = cases.findById(caseId)
                .orElseThrow(() -> ApiException.notFound("CASE_NOT_FOUND", "异议/投诉案件不存在"));
        // 全局锁顺序与 award/file 一致：先标段、再案件。
        TenderLot lot = lots.findByIdForUpdate(snapshot.lotId())
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        ObjectionCase current = cases.findByIdForUpdate(caseId)
                .orElseThrow(() -> ApiException.notFound("CASE_NOT_FOUND", "异议/投诉案件不存在"));
        if (current.status() != ObjectionCaseStatus.OPEN) {
            throw ApiException.conflict("CASE_NOT_OPEN", "案件已经处理，不能重复决定");
        }
        if (current.caseType() == ObjectionCaseType.OBJECTION) {
            TenderProject project = projects.findById(lot.projectId())
                    .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
            ProjectAccess.requirePurchaserOwner(actor, project);
        } else if (actor.role() != Role.SUPERVISOR) {
            throw ApiException.forbidden("CASE_DECISION_FORBIDDEN", "投诉只能由监管人员处理");
        }
        ObjectionCaseStatus decision;
        try {
            decision = ObjectionCaseStatus.valueOf(rawDecision == null ? "" : rawDecision.trim());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("INVALID_CASE_DECISION", "决定必须为 REJECTED 或 UPHELD");
        }
        if (decision != ObjectionCaseStatus.REJECTED && decision != ObjectionCaseStatus.UPHELD) {
            throw ApiException.badRequest("INVALID_CASE_DECISION", "决定必须为 REJECTED 或 UPHELD");
        }
        String note = rawNote == null ? "" : rawNote.trim();
        if (note.isBlank() || note.length() > 1000) {
            throw ApiException.badRequest("VALIDATION_ERROR", "处理意见不能为空且不能超过 1000 字");
        }
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        if (cases.decide(caseId, decision, note, actor.id(), now) != 1) {
            throw ApiException.conflict("CASE_NOT_OPEN", "案件状态已变化，请刷新后重试");
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("caseId", caseId);
        details.put("caseType", current.caseType().name());
        details.put("decision", decision.name());
        details.put("note", note);
        details.put("supplierOrgId", current.supplierOrgId());
        details.put("decidedAt", now.toString());
        audit.append(lot.id(), Actor.of(actor),
                current.caseType() == ObjectionCaseType.OBJECTION
                        ? AuditAction.OBJECTION_DECIDED : AuditAction.COMPLAINT_DECIDED, details);
        return cases.findById(caseId).orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<ObjectionCase> list(long lotId, CurrentUser actor) {
        TenderLot lot = lots.findById(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        if (actor.role() == Role.SUPERVISOR) {
            return cases.findByLot(lotId);
        }
        if (actor.role() == Role.PURCHASER) {
            TenderProject project = projects.findById(lot.projectId())
                    .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
            ProjectAccess.requirePurchaserOwner(actor, project);
            return cases.findByLot(lotId);
        }
        if (actor.role() == Role.SUPPLIER) {
            if (lot.status() == LotStatus.DRAFT) {
                throw ApiException.notFound("LOT_NOT_FOUND", "标段不存在");
            }
            return cases.findByLotAndSupplier(lotId, actor.orgId());
        }
        throw ApiException.forbidden("CASE_VIEW_FORBIDDEN", "当前账号无权查看异议/投诉案件");
    }

    @Transactional(readOnly = true)
    public long blockingCount(long lotId) {
        return cases.countBlocking(lotId);
    }

    @Transactional(readOnly = true)
    public boolean hasUpheld(long lotId) {
        return cases.countUpheld(lotId) > 0;
    }

    private static ObjectionCaseType parseType(String rawType) {
        try {
            return ObjectionCaseType.valueOf(rawType == null ? "" : rawType.trim());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("INVALID_CASE_TYPE", "案件类型必须为 OBJECTION 或 COMPLAINT");
        }
    }
}
