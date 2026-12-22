package com.jiaoyi.announcement;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.lot.TenderLot;
import com.jiaoyi.organization.OrganizationRepository;
import com.jiaoyi.project.ProjectRepository;
import com.jiaoyi.project.TenderProject;

/** 在候选人公示开始与定标成功时生成公开公告快照，正文只使用可公开字段。 */
@Service
public class AnnouncementService {

    public static final String CANDIDATE_PUBLICITY = "CANDIDATE_PUBLICITY";
    public static final String AWARD_RESULT = "AWARD_RESULT";

    private final AnnouncementRepository announcements;
    private final ProjectRepository projects;
    private final OrganizationRepository organizations;
    private final AuditService audit;

    public AnnouncementService(AnnouncementRepository announcements, ProjectRepository projects,
                               OrganizationRepository organizations, AuditService audit) {
        this.announcements = announcements;
        this.projects = projects;
        this.organizations = organizations;
        this.audit = audit;
    }

    @Transactional
    public Announcement announceCandidate(TenderLot lot, Instant periodEndAt, Instant now) {
        TenderProject project = project(lot);
        String supplierName = organizations.nameOf(lot.candidateSupplierOrgId());
        String content = String.join("\n",
                "项目编号：" + project.projectNo(),
                "项目名称：" + project.name(),
                "标段：" + lot.lotNo() + " · " + lot.name(),
                "采购人：" + organizations.nameOf(project.purchaserOrgId()),
                "第一中标候选人：" + supplierName,
                "候选人报价：¥ " + yuan(lot.candidatePriceCents()) + " 元",
                "公示期至：" + periodEndAt,
                "说明：本公告为中标候选人公示；异议或投诉请在公示期内按系统流程提交。");
        return publish(lot.id(), CANDIDATE_PUBLICITY, project.name() + " 中标候选人公示",
                content, now, periodEndAt, now);
    }

    @Transactional
    public Announcement announceAward(TenderLot awardedLot, Instant now) {
        TenderProject project = project(awardedLot);
        String supplierName = organizations.nameOf(awardedLot.awardedSupplierOrgId());
        String content = String.join("\n",
                "项目编号：" + project.projectNo(),
                "项目名称：" + project.name(),
                "标段：" + awardedLot.lotNo() + " · " + awardedLot.name(),
                "采购人：" + organizations.nameOf(project.purchaserOrgId()),
                "中标人：" + supplierName,
                "中标价：¥ " + yuan(awardedLot.awardPriceCents()) + " 元",
                "定标时间：" + now,
                "说明：本公告为中标结果公告，中标结果已生效。");
        return publish(awardedLot.id(), AWARD_RESULT, project.name() + " 中标结果公告",
                content, now, null, now);
    }

    private Announcement publish(long lotId, String type, String title, String content,
                                 Instant publishedAt, Instant periodEndAt, Instant now) {
        long id = announcements.insert(lotId, type, title, content, publishedAt, periodEndAt, now);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("announcementId", id);
        details.put("announcementType", type);
        details.put("title", title);
        details.put("publishedAt", publishedAt.toString());
        if (periodEndAt != null) {
            details.put("periodEndAt", periodEndAt.toString());
        }
        audit.append(lotId, Actor.SYSTEM, AuditAction.ANNOUNCEMENT_PUBLISHED, details);
        return announcements.findById(id).orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<Announcement> listPublic() {
        return announcements.findAllPublic();
    }

    @Transactional(readOnly = true)
    public Announcement getPublic(long id) {
        return announcements.findById(id)
                .orElseThrow(() -> ApiException.notFound("ANNOUNCEMENT_NOT_FOUND", "公告不存在"));
    }

    @Transactional(readOnly = true)
    public List<Announcement> findByLot(long lotId) {
        return announcements.findByLot(lotId);
    }

    private TenderProject project(TenderLot lot) {
        return projects.findById(lot.projectId())
                .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
    }

    private static String yuan(Long cents) {
        return cents == null ? "0.00" : BigDecimal.valueOf(cents, 2).toPlainString();
    }
}
