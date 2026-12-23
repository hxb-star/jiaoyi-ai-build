package com.jiaoyi.project;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.attachment.AttachmentRepository;
import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.Role;
import com.jiaoyi.auth.UserAccount;
import com.jiaoyi.auth.UserRepository;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.evaluation.EvaluationRules;
import com.jiaoyi.evaluation.LowestPriceEvaluator;
import com.jiaoyi.lot.LotExtension;
import com.jiaoyi.lot.LotExtensionRepository;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;

/**
 * 项目及其唯一标段的草稿生命周期。已发布的商务条款
 * （最高限价、投标截止时间、公示秒数、规则代码）会被冻结：
 * 只有 DRAFT 状态可以编辑。这是保障规则版本完整性的第一道防线。
 */
@Service
public class ProjectService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);

    private final ProjectRepository projects;
    private final LotRepository lots;
    private final LotExtensionRepository extensions;
    private final AttachmentRepository attachments;
    private final UserRepository users;
    private final AuditService audit;
    private final TimeSource timeSource;
    private final String regionCode;

    public ProjectService(ProjectRepository projects, LotRepository lots, LotExtensionRepository extensions,
                          AttachmentRepository attachments, UserRepository users, AuditService audit,
                          TimeSource timeSource, @Value("${app.region-code}") String regionCode) {
        this.projects = projects;
        this.lots = lots;
        this.extensions = extensions;
        this.attachments = attachments;
        this.users = users;
        this.audit = audit;
        this.timeSource = timeSource;
        this.regionCode = regionCode;
    }

    @Transactional
    public long createDraft(CurrentUser actor, ProjectDraftCommand command) {
        if (actor.role() != Role.PURCHASER) {
            throw ApiException.forbidden("ROLE_FORBIDDEN", "只有采购人可以创建项目");
        }
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        ValidDraft draft = validate(command, now);
        String projectNo = "CG-" + DAY.format(now) + "-"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
        long projectId = projects.insert(projectNo, regionCode, draft.name(), draft.description(),
                actor.orgId(), actor.id(), now);
        long lotId = lots.insert(projectId, "01", draft.name(), draft.maxPriceCents(), draft.bidDeadline(),
                draft.publicitySeconds(), draft.evaluationRule(), now);
        extensions.saveDraftBondCents(lotId, draft.bidBondCents(), now);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("projectId", projectId);
        details.put("projectNo", projectNo);
        details.put("regionCode", regionCode);
        details.put("name", draft.name());
        details.put("maxPriceCents", draft.maxPriceCents());
        details.put("bidDeadline", draft.bidDeadline().toString());
        details.put("publicitySeconds", draft.publicitySeconds());
        details.put("evaluationRule", draft.evaluationRule());
        details.put("bidBondCents", draft.bidBondCents());
        audit.append(lotId, Actor.of(actor), AuditAction.PROJECT_CREATED, details);
        return lotId;
    }

    @Transactional
    public void updateDraft(long lotId, CurrentUser actor, ProjectDraftCommand command) {
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        TenderProject project = projects.findById(lot.projectId())
                .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
        ProjectAccess.requirePurchaserOwner(actor, project);
        if (lot.status() != LotStatus.DRAFT) {
            throw ApiException.conflict("DRAFT_ONLY", "只有草稿标段可以修改；发布后商业条款和评审规则已冻结");
        }
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        ValidDraft draft = validate(command, now);
        if (projects.updateDraft(project.id(), draft.name(), draft.description(), now) != 1) {
            throw new IllegalStateException("更新项目草稿失败");
        }
        if (lots.updateDraft(lotId, draft.name(), draft.maxPriceCents(), draft.bidDeadline(),
                draft.publicitySeconds(), draft.evaluationRule(), now) != 1) {
            throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "标段状态已变化，请刷新后重试");
        }
        extensions.saveDraftBondCents(lotId, draft.bidBondCents(), now);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("name", draft.name());
        details.put("maxPriceCents", draft.maxPriceCents());
        details.put("bidDeadline", draft.bidDeadline().toString());
        details.put("publicitySeconds", draft.publicitySeconds());
        details.put("evaluationRule", draft.evaluationRule());
        details.put("bidBondCents", draft.bidBondCents());
        audit.append(lotId, Actor.of(actor), AuditAction.DRAFT_UPDATED, details);
    }

    @Transactional
    public void publish(long lotId, CurrentUser actor) {
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        TenderProject project = projects.findById(lot.projectId())
                .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
        ProjectAccess.requirePurchaserOwner(actor, project);
        if (lot.status() != LotStatus.DRAFT) {
            throw ApiException.conflict("ALREADY_PUBLISHED", "标段已发布或已关闭投标，不能重复发布");
        }
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        if (!lot.bidDeadline().isAfter(now)) {
            throw ApiException.conflict("DEADLINE_NOT_IN_FUTURE", "投标截止时间必须晚于当前时间，不能发布");
        }
        if (EvaluationRules.EXPERT_SCORE_V1.equals(lot.evaluationRule()) && !expertPanelReady(lotId)) {
            throw ApiException.conflict("EXPERT_PANEL_REQUIRED",
                    "专家评审标段发布前必须配置 3 名启用评分专家和 1 名启用复核专家");
        }
        if (attachments.countPendingTender(lotId) > 0) {
            throw ApiException.conflict("ATTACHMENT_UPLOAD_PENDING", "存在尚未上传完成的招标文件，不能发布");
        }
        if (lots.markPublished(lotId, now) != 1) {
            throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "标段状态已变化，请刷新后重试");
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("publishedAt", now.toString());
        details.put("bidDeadline", lot.bidDeadline().toString());
        details.put("maxPriceCents", lot.maxPriceCents());
        details.put("publicitySeconds", lot.publicitySeconds());
        details.put("evaluationRule", lot.evaluationRule());
        audit.append(lotId, Actor.of(actor), AuditAction.LOT_PUBLISHED, details);
    }

    private static ValidDraft validate(ProjectDraftCommand command, Instant now) {
        if (command == null) {
            throw ApiException.badRequest("VALIDATION_ERROR", "缺少项目草稿内容");
        }
        String name = command.name() == null ? "" : command.name().trim();
        if (name.isEmpty() || name.length() > 200) {
            throw ApiException.badRequest("VALIDATION_ERROR", "项目名称不能为空且不能超过 200 个字符");
        }
        String description = command.description() == null ? "" : command.description().trim();
        if (description.length() > 2000) {
            throw ApiException.badRequest("VALIDATION_ERROR", "项目概况不能超过 2000 个字符");
        }
        if (command.maxPriceCents() == null || command.maxPriceCents() <= 0) {
            throw ApiException.badRequest("VALIDATION_ERROR", "最高限价必须大于 0（单位：分）");
        }
        if (command.bidDeadline() == null) {
            throw ApiException.badRequest("VALIDATION_ERROR", "必须设置投标截止时间");
        }
        if (!command.bidDeadline().isAfter(now)) {
            throw ApiException.badRequest("DEADLINE_NOT_IN_FUTURE", "投标截止时间必须晚于当前时间");
        }
        if (command.publicitySeconds() == null || command.publicitySeconds() < 1
                || command.publicitySeconds() > 365L * 24 * 3600) {
            throw ApiException.badRequest("VALIDATION_ERROR", "公示期必须在 1 秒到 365 天之间");
        }
        String evaluationRule = command.evaluationRule() == null || command.evaluationRule().isBlank()
                ? LowestPriceEvaluator.RULE_CODE : command.evaluationRule().trim();
        if (!EvaluationRules.isSupported(evaluationRule)) {
            throw ApiException.badRequest("VALIDATION_ERROR", "不支持的评审规则：" + evaluationRule);
        }
        long bidBondCents = command.bidBondCents() == null ? 0L : command.bidBondCents();
        if (bidBondCents < 0 || bidBondCents > command.maxPriceCents()) {
            throw ApiException.badRequest("VALIDATION_ERROR", "投标担保金额必须在 0 到最高限价之间");
        }
        return new ValidDraft(name, description, command.maxPriceCents(), command.bidDeadline(),
                command.publicitySeconds(), evaluationRule, bidBondCents);
    }

    /** 发布时再次核验专家面板，防止草稿配置后账号被停用或角色变化。 */
    private boolean expertPanelReady(long lotId) {
        LotExtension panel = extensions.findByLot(lotId).orElse(null);
        if (panel == null || panel.expertReviewerUserId() == null
                || panel.expertScorerIds().size() != EvaluationRules.EXPERT_SCORER_COUNT
                || new HashSet<>(panel.expertScorerIds()).size() != EvaluationRules.EXPERT_SCORER_COUNT
                || panel.expertScorerIds().contains(panel.expertReviewerUserId())) {
            return false;
        }
        if (!isEnabledExpert(panel.expertReviewerUserId())) {
            return false;
        }
        for (Long scorerId : panel.expertScorerIds()) {
            if (!isEnabledExpert(scorerId)) {
                return false;
            }
        }
        return true;
    }

    private boolean isEnabledExpert(Long userId) {
        UserAccount account = userId == null ? null : users.findById(userId).orElse(null);
        return account != null && account.role() == Role.EXPERT && account.enabled();
    }

    /**
     * 校验并归一化后的项目草稿，用于持久化及写入审计明细。
     *
     * @param name 去除首尾空白后的项目名称
     * @param description 去除首尾空白后的项目概况，空值为空字符串
     * @param maxPriceCents 最高限价（分），已校验大于 0
     * @param bidDeadline 投标截止时间（UTC），已校验晚于当前时间
     * @param publicitySeconds 中标候选人公示时长（秒），已校验在 1 秒到 365 天之间
     * @param evaluationRule 归一化后的评审规则编码
     * @param bidBondCents 归一化后的投标担保金额（分），空值为 0，已校验不超过最高限价
     */
    private record ValidDraft(String name, String description, long maxPriceCents, Instant bidDeadline,
                              long publicitySeconds, String evaluationRule, long bidBondCents) {
    }
}
