package com.jiaoyi.expert;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.Role;
import com.jiaoyi.auth.UserAccount;
import com.jiaoyi.auth.UserRepository;
import com.jiaoyi.bid.BidRepository;
import com.jiaoyi.bid.BidRevision;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.TimeSource;
import com.jiaoyi.evaluation.EvaluationDecision;
import com.jiaoyi.evaluation.EvaluationOutcome;
import com.jiaoyi.evaluation.EvaluationRepository;
import com.jiaoyi.evaluation.EvaluationRules;
import com.jiaoyi.evaluation.LowestPriceEvaluator;
import com.jiaoyi.evaluation.OpeningCandidate;
import com.jiaoyi.lot.LotExtension;
import com.jiaoyi.lot.LotExtensionRepository;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.lot.TenderLot;
import com.jiaoyi.opening.OpeningOutcome;
import com.jiaoyi.opening.OpeningRecord;
import com.jiaoyi.opening.OpeningRepository;
import com.jiaoyi.organization.OrganizationRepository;
import com.jiaoyi.project.ProjectAccess;
import com.jiaoyi.project.ProjectRepository;
import com.jiaoyi.project.TenderProject;

/**
 * 专家评审规则 EXPERT_SCORE_V1：开标后由三名独立评分专家分别对有效投标打 0–100 分，
 * 全部提交后独立复核人可确认或退回重评。任何评分专家都不能读取其他专家原始分值。
 */
@Service
public class ExpertReviewService {

    private final LotRepository lots;
    private final ProjectRepository projects;
    private final LotExtensionRepository extensions;
    private final UserRepository users;
    private final ExpertReviewRepository reviews;
    private final ExpertScoreRepository scores;
    private final OpeningRepository openings;
    private final BidRepository bids;
    private final EvaluationRepository evaluations;
    private final LowestPriceEvaluator evaluator;
    private final ExpertScoreRanker ranker;
    private final OrganizationRepository organizations;
    private final AuditService audit;
    private final TimeSource timeSource;

    public ExpertReviewService(LotRepository lots, ProjectRepository projects,
                               LotExtensionRepository extensions, UserRepository users,
                               ExpertReviewRepository reviews, ExpertScoreRepository scores,
                               OpeningRepository openings, BidRepository bids,
                               EvaluationRepository evaluations, LowestPriceEvaluator evaluator,
                               ExpertScoreRanker ranker, OrganizationRepository organizations,
                               AuditService audit, TimeSource timeSource) {
        this.lots = lots;
        this.projects = projects;
        this.extensions = extensions;
        this.users = users;
        this.reviews = reviews;
        this.scores = scores;
        this.openings = openings;
        this.bids = bids;
        this.evaluations = evaluations;
        this.evaluator = evaluator;
        this.ranker = ranker;
        this.organizations = organizations;
        this.audit = audit;
        this.timeSource = timeSource;
    }

    @Transactional(readOnly = true)
    public List<UserAccount> listExpertUsers(CurrentUser actor) {
        if (actor.role() != Role.PURCHASER && actor.role() != Role.SUPERVISOR) {
            throw ApiException.forbidden("EXPERT_USERS_FORBIDDEN", "只有采购人或监管人员可以查看专家库");
        }
        return users.findEnabledByRole(Role.EXPERT);
    }

    @Transactional
    public ExpertPanel configurePanel(long lotId, CurrentUser actor, List<Long> scorerUserIds,
                                      Long reviewerUserId) {
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        TenderProject project = projects.findById(lot.projectId())
                .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
        ProjectAccess.requirePurchaserOwner(actor, project);
        if (lot.status() != LotStatus.DRAFT) {
            throw ApiException.conflict("DRAFT_ONLY", "只有草稿标段可以修改专家面板");
        }
        if (scorerUserIds == null || scorerUserIds.size() != EvaluationRules.EXPERT_SCORER_COUNT
                || scorerUserIds.stream().anyMatch(java.util.Objects::isNull)
                || new HashSet<>(scorerUserIds).size() != EvaluationRules.EXPERT_SCORER_COUNT
                || reviewerUserId == null || scorerUserIds.contains(reviewerUserId)) {
            throw ApiException.badRequest("EXPERT_PANEL_INVALID",
                    "专家面板必须包含 3 名不同评分专家和 1 名与评分人不同的复核专家");
        }
        requireEnabledExpert(reviewerUserId, "复核人");
        for (Long scorerId : scorerUserIds) {
            requireEnabledExpert(scorerId, "评分专家");
        }
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        extensions.saveExpertPanel(lotId, reviewerUserId, scorerUserIds, now);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reviewerUserId", reviewerUserId);
        details.put("scorerUserIds", scorerUserIds);
        details.put("configuredAt", now.toString());
        audit.append(lotId, Actor.of(actor), AuditAction.EXPERT_PANEL_CONFIGURED, details);
        return new ExpertPanel(lotId, reviewerUserId, List.copyOf(scorerUserIds));
    }

    /**
     * worker 在 OPENED 后分流调用：无有效投标直接流标；有有效投标则进入 EXPERT_REVIEW。
     * 返回 true 表示本次调用确实推进了标段状态。
     */
    @Transactional
    public boolean startReview(long lotId) {
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        if (lot.status() != LotStatus.OPENED
                || !EvaluationRules.EXPERT_SCORE_V1.equals(lot.evaluationRule())) {
            return false;
        }
        LotExtension panel = requiredPanel(lotId);
        assertPanelUsersValid(panel);
        EvaluationOutcome base = evaluateBase(lot);
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        if (base.winnerBidId() == null) {
            // 与最低价规则保持同一可追溯语义：即使直接流标，也要固化每条无效结论和投标状态。
            for (EvaluationDecision decision : base.decisions()) {
                evaluations.insert(lotId, decision.bidId(), decision.supplierOrgId(), "INVALID",
                        decision.priceCents(), decision.reason(), null, now);
                if (bids.markEvaluated(decision.bidId(), false, now) != 1) {
                    throw new IllegalStateException("专家评审流标更新投标状态失败: bidId=" + decision.bidId());
                }
            }
            if (lots.markFailed(lotId, now, base.failureReason()) != 1) {
                throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "标段状态已变化，请重试");
            }
            audit.append(lotId, Actor.SYSTEM, AuditAction.LOT_FAILED, failureDetails(lot, base, now));
            return true;
        }
        if (lots.markExpertReview(lotId, now) != 1) {
            return false;
        }
        reviews.insert(lotId, 1, ExpertReviewStatus.PENDING, now);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("roundNo", 1);
        details.put("scorerUserIds", panel.expertScorerIds());
        details.put("reviewerUserId", panel.expertReviewerUserId());
        details.put("validBidIds", validBidIds(base));
        details.put("startedAt", now.toString());
        audit.append(lotId, Actor.SYSTEM, AuditAction.EXPERT_REVIEW_STARTED, details);
        return true;
    }

    @Transactional(readOnly = true)
    public ExpertReviewView getReview(long lotId, CurrentUser actor, Integer roundNo) {
        TenderLot lot = lots.findById(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        if (!EvaluationRules.EXPERT_SCORE_V1.equals(lot.evaluationRule())) {
            throw ApiException.conflict("EXPERT_REVIEW_NOT_FOUND", "本标段不采用专家评审规则");
        }
        LotExtension panel = requiredPanel(lotId);
        ExpertAssignmentRole assignmentRole = assignmentRole(lot, panel, actor);
        ExpertReview review;
        if (roundNo == null) {
            review = reviews.findActive(lotId).or(() -> reviews.findLatest(lotId))
                    .orElseThrow(() -> ApiException.notFound("EXPERT_REVIEW_NOT_FOUND", "尚未启动专家评审"));
        } else {
            review = reviews.findByLotAndRound(lotId, roundNo)
                    .orElseThrow(() -> ApiException.notFound("EXPERT_REVIEW_NOT_FOUND", "专家评审轮次不存在"));
        }
        return buildView(lot, panel, actor, assignmentRole, review);
    }

    /**
     * “轮次”（roundNo）指同一个标段专家评审的一次完整评分周期。
     *
     * 业务流程
     * 开始评审：startReview 创建第 1 轮，状态为 PENDING（ExpertReviewService.java:168）。
     * 评分专家提交：3 名评分专家各自提交本轮全部有效投标的分数，分数按 (lotId, roundNo, expertId, bidId) 存储。
     * 全部提交：本轮状态变为 READY，复核专家可以确认或退回。
     * 退回重评：returnForRescore 把当前轮标记为 RETURNED，同时插入下一轮 roundNo + 1，状态为 PENDING（ExpertReviewService.java:294-295）。上一轮的分数保留在库里，但不再作为当前评审依据。
     * 确认：confirm 只使用 active.roundNo() 的分数计算结果并推进标段状态。
     * 所以，轮次是“一轮打分 + 复核”的编号，退回一次就加 1。
     * @param lotId
     * @param actor
     * @param roundNo
     * @param scoreInputs
     * @return
     */
    @Transactional
    public ExpertReviewView submitScores(long lotId, CurrentUser actor, Integer roundNo,
                                         List<ScoreInput> scoreInputs) {
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        if (lot.status() != LotStatus.EXPERT_REVIEW) {
            throw ApiException.conflict("EXPERT_REVIEW_STATE_CONFLICT", "当前状态不接受专家评分");
        }
        LotExtension panel = requiredPanel(lotId);
        if (actor.role() != Role.EXPERT || !panel.expertScorerIds().contains(actor.id())) {
            throw ApiException.forbidden("EXPERT_NOT_ASSIGNED", "当前账号不是本标段分配的评分专家");
        }
        ExpertReview active = reviews.findActive(lotId)
                .orElseThrow(() -> ApiException.conflict("EXPERT_REVIEW_STATE_CONFLICT", "没有活动评审轮次"));
        if (roundNo == null || roundNo != active.roundNo()) {
            throw ApiException.conflict("EXPERT_ROUND_CHANGED", "评审已进入其他轮次，请刷新后重新评分");
        }
        if (active.status() != ExpertReviewStatus.PENDING) {
            throw ApiException.conflict("EXPERT_REVIEW_STATE_CONFLICT", "本轮评分已齐或已结束，不能再次提交");
        }
        if (scores.hasSubmitted(lotId, roundNo, actor.id())) {
            throw ApiException.conflict("EXPERT_ALREADY_SCORED", "本轮评分已经提交，不能修改或重复提交");
        }
        EvaluationOutcome base = evaluateBase(lot);
        Set<Long> validIds = new LinkedHashSet<>(validBidIds(base));
        Map<Long, Integer> given = new LinkedHashMap<>();
        if (scoreInputs != null) {
            for (ScoreInput item : scoreInputs) {
                if (item == null || item.bidId() == null) {
                    throw ApiException.badRequest("EXPERT_SCORE_COVERAGE", "评分明细缺少投标 ID");
                }
                if (item.score() == null || item.score() < 0 || item.score() > 100) {
                    throw ApiException.badRequest("EXPERT_SCORE_INVALID", "专家评分必须为 0 到 100 的整数");
                }
                // 如果已经评分,会返回旧值，否则返回 null
                if (given.put(item.bidId(), item.score()) != null) {
                    throw ApiException.badRequest("EXPERT_SCORE_COVERAGE", "同一投标不能重复评分");
                }
            }
        }
        if (!given.keySet().equals(validIds)) {
            throw ApiException.badRequest("EXPERT_SCORE_COVERAGE", "必须且只能对本轮全部有效投标评分");
        }
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        for (Map.Entry<Long, Integer> entry : given.entrySet()) {
            scores.insert(lotId, roundNo, actor.id(), entry.getKey(), entry.getValue(), now);
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("roundNo", roundNo);
        details.put("expertUserId", actor.id());
        details.put("bidCount", given.size());
        details.put("submittedAt", now.toString());
        audit.append(lotId, Actor.of(actor), AuditAction.EXPERT_SCORES_SUBMITTED, details);

        int submittedExperts = scores.countDistinctExperts(lotId, roundNo);
        if (submittedExperts >= panel.expertScorerIds().size()) {
            if (reviews.markReady(active.id(), now) != 1) {
                throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "专家评审状态已变化，请重试");
            }
            Map<String, Object> ready = new LinkedHashMap<>();
            ready.put("roundNo", roundNo);
            ready.put("submittedExperts", submittedExperts);
            ready.put("readyAt", now.toString());
            audit.append(lotId, Actor.SYSTEM, AuditAction.EXPERT_REVIEW_READY, ready);
        }
        return buildView(lot, panel, actor, ExpertAssignmentRole.SCORER, reviews.findActive(lotId).orElse(active));
    }

    @Transactional
    public ExpertReviewView returnForRescore(long lotId, CurrentUser actor, Integer roundNo, String rawReason) {
        TenderLot lot = lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
        if (lot.status() != LotStatus.EXPERT_REVIEW) {
            throw ApiException.conflict("EXPERT_REVIEW_STATE_CONFLICT", "当前状态不能退回重评");
        }
        LotExtension panel = requiredPanel(lotId);
        if (actor.role() != Role.EXPERT || panel.expertReviewerUserId() == null
                || panel.expertReviewerUserId() != actor.id()) {
            throw ApiException.forbidden("EXPERT_NOT_ASSIGNED", "只有本标段复核专家可以退回或确认");
        }
        ExpertReview active = reviews.findActive(lotId)
                .orElseThrow(() -> ApiException.conflict("EXPERT_REVIEW_STATE_CONFLICT", "没有活动评审轮次"));
        if (roundNo == null || roundNo != active.roundNo()) {
            throw ApiException.conflict("EXPERT_ROUND_CHANGED", "评审轮次已变化，请刷新后重试");
        }
        if (active.status() != ExpertReviewStatus.READY) {
            throw ApiException.conflict("EXPERT_REVIEW_NOT_READY", "三名评分专家全部提交后才能复核");
        }
        String reason = rawReason == null ? "" : rawReason.trim();
        if (reason.isEmpty() || reason.length() > 500) {
            throw ApiException.badRequest("VALIDATION_ERROR", "退回原因不能为空且不能超过 500 字");
        }
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        if (reviews.markReturned(active.id(), actor.id(), reason, now) != 1) {
            throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "专家评审状态已变化，请重试");
        }
        int nextRound = active.roundNo() + 1;
        reviews.insert(lotId, nextRound, ExpertReviewStatus.PENDING, now);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("roundNo", active.roundNo());
        details.put("nextRoundNo", nextRound);
        details.put("reason", reason);
        details.put("returnedAt", now.toString());
        audit.append(lotId, Actor.of(actor), AuditAction.EXPERT_REVIEW_RETURNED, details);
        ExpertReview next = reviews.findByLotAndRound(lotId, nextRound).orElseThrow();
        return buildView(lot, panel, actor, ExpertAssignmentRole.REVIEWER, next);
    }

    /**
     * 复核专家确认当前轮评分：固化各投标的评审结论与排名，并推进标段进入已评审或流标状态。
     */
    @Transactional
    public ExpertReviewView confirm(long lotId, CurrentUser actor, Integer roundNo) {
        TenderLot lot = lockLot(lotId);
        if (lot.status() != LotStatus.EXPERT_REVIEW) {
            throw ApiException.conflict("EXPERT_REVIEW_STATE_CONFLICT", "当前状态不能复核确认");
        }
        LotExtension panel = requiredPanel(lotId);
        ExpertReview active = requireConfirmableReview(lot.id(), panel, actor, roundNo);

        EvaluationOutcome base = evaluateBase(lot);
        Set<Long> scorerIds = new HashSet<>(panel.expertScorerIds());
        // 获取每个有效投标的评分总和
        Map<Long, Long> scoreSums = loadCompleteScoreSums(lot.id(), base, active.roundNo(), scorerIds);
        List<ExpertScoreRanker.Candidate> ranked = rankValidCandidates(lot.id(), base, scoreSums);
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);

        List<Map<String, Object>> trace = new ArrayList<>();
        int validBidCount = recordValidDecisions(lot.id(), ranked, scorerIds.size(), trace, now);
        int invalidBidCount = recordInvalidDecisions(lot.id(), base, trace, now);

        confirmReview(active, actor, now, trace);
        advanceLotAfterConfirm(lot, ranked, base, validBidCount, invalidBidCount, trace, now);

        TenderLot updatedLot = lots.findById(lotId).orElse(lot);
        ExpertReview updatedReview = reviews.findByLotAndRound(lotId, active.roundNo()).orElseThrow();
        return buildView(updatedLot, panel, actor, ExpertAssignmentRole.REVIEWER, updatedReview);
    }

    private TenderLot lockLot(long lotId) {
        return lots.findByIdForUpdate(lotId)
                .orElseThrow(() -> ApiException.notFound("LOT_NOT_FOUND", "标段不存在"));
    }

    /**
     * 校验复核权限、轮次一致性和评分完成状态，返回可确认的活动评审轮次。
     */
    private ExpertReview requireConfirmableReview(long lotId, LotExtension panel,
                                                  CurrentUser actor, Integer roundNo) {
        if (actor.role() != Role.EXPERT || panel.expertReviewerUserId() == null
                || panel.expertReviewerUserId() != actor.id()) {
            throw ApiException.forbidden("EXPERT_NOT_ASSIGNED", "只有本标段复核专家可以退回或确认");
        }
        ExpertReview active = reviews.findActive(lotId)
                .orElseThrow(() -> ApiException.conflict("EXPERT_REVIEW_STATE_CONFLICT", "没有活动评审轮次"));
        if (roundNo == null || roundNo != active.roundNo()) {
            throw ApiException.conflict("EXPERT_ROUND_CHANGED", "评审轮次已变化，请刷新后重试");
        }
        if (active.status() != ExpertReviewStatus.READY) {
            throw ApiException.conflict("EXPERT_REVIEW_NOT_READY", "三名评分专家全部提交后才能确认");
        }
        return active;
    }

    /**
     * 读取本轮评分并校验完整性：每个有效投标都必须由全部评分专家打分，且不包含非分配专家的评分。
     */
    private Map<Long, Long> loadCompleteScoreSums(long lotId, EvaluationOutcome base,
                                                  int roundNo, Set<Long> scorerIds) {
        List<ExpertScore> roundScores = scores.findByRound(lotId, roundNo);
        long validBidCount = base.decisions().stream().filter(EvaluationDecision::valid).count();
        if (roundScores.size() != validBidCount * scorerIds.size()) {
            throw ApiException.conflict("EXPERT_REVIEW_NOT_READY", "有效投标的专家评分不完整");
        }
        Set<Long> scoredExperts = new HashSet<>();
        Map<Long, Long> scoreSums = new HashMap<>();
        for (ExpertScore score : roundScores) {
            scoredExperts.add(score.expertUserId());
            scoreSums.merge(score.bidId(), (long) score.score(), Long::sum);
        }
        if (!scoredExperts.equals(scorerIds)) {
            throw ApiException.conflict("EXPERT_REVIEW_NOT_READY", "存在非分配专家评分或缺少评分专家");
        }
        return scoreSums;
    }

    /**
     * 将有效投标与评分总分组装成排序候选并排名。
     */
    private List<ExpertScoreRanker.Candidate> rankValidCandidates(long lotId, EvaluationOutcome base,
                                                                  Map<Long, Long> scoreSums) {
        Map<Long, OpeningCandidate> candidateByBid = new HashMap<>();
        for (OpeningCandidate candidate : loadCandidates(lotId)) {
            candidateByBid.put(candidate.bidId(), candidate);
        }
        List<ExpertScoreRanker.Candidate> scoreCandidates = new ArrayList<>();
        for (EvaluationDecision decision : base.decisions()) {
            if (!decision.valid()) {
                continue;
            }
            if (!scoreSums.containsKey(decision.bidId())) {
                throw ApiException.conflict("EXPERT_REVIEW_NOT_READY", "有效投标缺少完整评分");
            }
            OpeningCandidate candidate = candidateByBid.get(decision.bidId());
            scoreCandidates.add(new ExpertScoreRanker.Candidate(decision.bidId(), decision.supplierOrgId(),
                    decision.priceCents(), candidate.submittedAt(), scoreSums.get(decision.bidId())));
        }
        return ranker.rank(scoreCandidates);
    }

    /**
     * 记录有效投标的评审结论、排名与审计轨迹，返回有效投标数量。
     */
    private int recordValidDecisions(long lotId, List<ExpertScoreRanker.Candidate> ranked,
                                     int scorerCount, List<Map<String, Object>> trace, Instant now) {
        for (int i = 0; i < ranked.size(); i++) {
            ExpertScoreRanker.Candidate candidate = ranked.get(i);
            long total = candidate.scoreSum();
            String reason = validDecisionReason(total, scorerCount);
            evaluations.insert(lotId, candidate.bidId(), candidate.supplierOrgId(), "VALID",
                    candidate.priceCents(), reason, i + 1, now);
            if (bids.markEvaluated(candidate.bidId(), true, now) != 1) {
                throw new IllegalStateException("专家评审更新投标状态失败: bidId=" + candidate.bidId());
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("bidId", candidate.bidId());
            item.put("supplierOrgId", candidate.supplierOrgId());
            item.put("priceCents", candidate.priceCents());
            item.put("outcome", "VALID");
            item.put("scoreTotal", total);
            item.put("rankNo", i + 1);
            trace.add(item);
        }
        return ranked.size();
    }

    private String validDecisionReason(long total, int scorerCount) {
        String avg = BigDecimal.valueOf(total)
                .divide(BigDecimal.valueOf(scorerCount), 2, RoundingMode.HALF_UP)
                .toPlainString();
        return "专家评审总分：" + total + " 分（" + scorerCount + " 名专家合计，平均 " + avg + " 分）";
    }

    /**
     * 记录无效投标的评审结论与审计轨迹，返回无效投标数量。
     */
    private int recordInvalidDecisions(long lotId, EvaluationOutcome base,
                                       List<Map<String, Object>> trace, Instant now) {
        int invalidBidCount = 0;
        for (EvaluationDecision decision : base.decisions()) {
            if (decision.valid()) {
                continue;
            }
            evaluations.insert(lotId, decision.bidId(), decision.supplierOrgId(), "INVALID",
                    decision.priceCents(), decision.reason(), null, now);
            if (bids.markEvaluated(decision.bidId(), false, now) != 1) {
                throw new IllegalStateException("专家评审更新无效投标状态失败: bidId=" + decision.bidId());
            }
            invalidBidCount++;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("bidId", decision.bidId());
            item.put("supplierOrgId", decision.supplierOrgId());
            item.put("priceCents", decision.priceCents());
            item.put("outcome", "INVALID");
            item.put("reason", decision.reason());
            trace.add(item);
        }
        return invalidBidCount;
    }

    /**
     * 将当前轮标记为已确认并写入复核审计记录。
     */
    private void confirmReview(ExpertReview active, CurrentUser actor, Instant now,
                               List<Map<String, Object>> trace) {
        if (reviews.markConfirmed(active.id(), actor.id(), now) != 1) {
            throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "专家评审状态已变化，请重试");
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("roundNo", active.roundNo());
        details.put("evaluatedAt", now.toString());
        details.put("scoreTotals", trace);
        audit.append(active.lotId(), Actor.of(actor), AuditAction.EXPERT_REVIEW_CONFIRMED, details);
    }

    /**
     * 根据排名结果推进标段状态：有有效投标则定标，否则流标。
     */
    private void advanceLotAfterConfirm(TenderLot lot, List<ExpertScoreRanker.Candidate> ranked,
                                        EvaluationOutcome base, int validBidCount, int invalidBidCount,
                                        List<Map<String, Object>> trace, Instant now) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("ruleCode", EvaluationRules.EXPERT_SCORE_V1);
        details.put("maxPriceCents", lot.maxPriceCents());
        details.put("evaluatedAt", now.toString());
        details.put("validBids", validBidCount);
        details.put("invalidBids", invalidBidCount);
        details.put("decisions", trace);
        if (!ranked.isEmpty()) {
            ExpertScoreRanker.Candidate winner = ranked.get(0);
            if (lots.markEvaluatedFromExpert(lot.id(), now, winner.bidId(), winner.supplierOrgId(),
                    winner.priceCents()) != 1) {
                throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "标段状态已变化，请重试");
            }
            details.put("winnerBidId", winner.bidId());
            details.put("winnerSupplierOrgId", winner.supplierOrgId());
            details.put("winningPriceCents", winner.priceCents());
            audit.append(lot.id(), Actor.SYSTEM, AuditAction.LOT_EVALUATED, details);
        } else {
            String failureReason = base.failureReason() == null ? "无有效投标，项目流标" : base.failureReason();
            if (lots.markFailedFromExpert(lot.id(), now, failureReason) != 1) {
                throw ApiException.conflict("CONCURRENT_STATE_CHANGE", "标段状态已变化，请重试");
            }
            details.put("failureReason", failureReason);
            audit.append(lot.id(), Actor.SYSTEM, AuditAction.LOT_FAILED, details);
        }
    }

    private ExpertReviewView buildView(TenderLot lot, LotExtension panel, CurrentUser actor,
                                       ExpertAssignmentRole assignmentRole, ExpertReview review) {
        EvaluationOutcome base = evaluateBase(lot);
        Set<Long> validIds = new LinkedHashSet<>(validBidIds(base));
        List<ExpertReviewView.ValidBidView> validBids = new ArrayList<>();
        for (OpeningRecord opening : openings.findByLot(lot.id())) {
            if (validIds.contains(opening.bidId())) {
                validBids.add(new ExpertReviewView.ValidBidView(opening.bidId(),
                        organizations.nameOf(opening.supplierOrgId()), opening.priceCents()));
            }
        }
        List<ExpertReviewView.ScoreView> myScores = List.of();
        boolean myScored = false;
        if (assignmentRole == ExpertAssignmentRole.SCORER) {
            List<ExpertReviewView.ScoreView> own = scores.findByRoundAndExpert(lot.id(),
                            review.roundNo(), actor.id()).stream()
                    .map(s -> new ExpertReviewView.ScoreView(s.expertUserId(), actor.username(),
                            s.bidId(), s.score()))
                    .toList();
            myScores = own;
            myScored = !own.isEmpty();
        }
        List<ExpertReviewView.ScoreView> allScores = null;
        boolean revealAll = assignmentRole == ExpertAssignmentRole.SUPERVISOR
                || (assignmentRole == ExpertAssignmentRole.REVIEWER
                        && review.status() != ExpertReviewStatus.PENDING);
        if (revealAll) {
            List<ExpertReviewView.ScoreView> rows = new ArrayList<>();
            for (ExpertScore score : scores.findByRound(lot.id(), review.roundNo())) {
                rows.add(new ExpertReviewView.ScoreView(score.expertUserId(), usernameOf(score.expertUserId()),
                        score.bidId(), score.score()));
            }
            allScores = rows;
        }
        return new ExpertReviewView(
                lot.id(),
                review.roundNo(),
                review.status().name(),
                lot.status().name(),
                assignmentRole.name(),
                panel.expertReviewerUserId(),
                panel.expertScorerIds().size(),
                scores.countDistinctExperts(lot.id(), review.roundNo()),
                myScored,
                validBids,
                myScores,
                allScores,
                review.returnReason(),
                review.reviewedAt());
    }

    private String usernameOf(long userId) {
        return users.findById(userId).map(UserAccount::username).orElse("未知专家#" + userId);
    }

    private ExpertAssignmentRole assignmentRole(TenderLot lot, LotExtension panel, CurrentUser actor) {
        if (actor.role() == Role.SUPERVISOR) {
            return ExpertAssignmentRole.SUPERVISOR;
        }
        if (actor.role() == Role.PURCHASER) {
            TenderProject project = projects.findById(lot.projectId())
                    .orElseThrow(() -> new IllegalStateException("项目不存在: " + lot.projectId()));
            ProjectAccess.requirePurchaserOwner(actor, project);
            return ExpertAssignmentRole.PURCHASER;
        }
        if (actor.role() == Role.EXPERT) {
            if (panel.expertReviewerUserId() != null && panel.expertReviewerUserId() == actor.id()) {
                return ExpertAssignmentRole.REVIEWER;
            }
            if (panel.expertScorerIds().contains(actor.id())) {
                return ExpertAssignmentRole.SCORER;
            }
        }
        throw ApiException.forbidden("EXPERT_VIEW_FORBIDDEN", "当前账号未分配到本标段专家评审");
    }

    private List<OpeningCandidate> loadCandidates(long lotId) {
        List<OpeningCandidate> candidates = new ArrayList<>();
        for (OpeningRecord opening : openings.findByLot(lotId)) {
            BidRevision revision = bids.findRevision(opening.bidId(), opening.revisionNo())
                    .orElseThrow(() -> new IllegalStateException("开标记录缺少原始投标版本: bidId=" + opening.bidId()));
            boolean payloadValid = opening.outcome() == OpeningOutcome.DECRYPTED && opening.priceCents() != null;
            candidates.add(new OpeningCandidate(opening.bidId(), opening.supplierOrgId(),
                    opening.priceCents(), payloadValid, opening.reason(), revision.submittedAt()));
        }
        return candidates;
    }

    private EvaluationOutcome evaluateBase(TenderLot lot) {
        return evaluator.evaluate(lot.maxPriceCents(), loadCandidates(lot.id()));
    }

    private static List<Long> validBidIds(EvaluationOutcome outcome) {
        return outcome.decisions().stream().filter(EvaluationDecision::valid)
                .map(EvaluationDecision::bidId).toList();
    }

    private Map<String, Object> failureDetails(TenderLot lot, EvaluationOutcome outcome, Instant now) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("ruleCode", EvaluationRules.EXPERT_SCORE_V1);
        details.put("maxPriceCents", lot.maxPriceCents());
        details.put("evaluatedAt", now.toString());
        details.put("validBids", 0);
        details.put("invalidBids", outcome.decisions().size());
        details.put("failureReason", outcome.failureReason());
        return details;
    }

    private LotExtension requiredPanel(long lotId) {
        LotExtension panel = extensions.findByLot(lotId)
                .orElseThrow(() -> ApiException.conflict("EXPERT_PANEL_REQUIRED", "专家评审标段必须先配置专家面板"));
        if (panel.expertReviewerUserId() == null
                || panel.expertScorerIds().size() != EvaluationRules.EXPERT_SCORER_COUNT
                || new HashSet<>(panel.expertScorerIds()).size() != EvaluationRules.EXPERT_SCORER_COUNT
                || panel.expertScorerIds().contains(panel.expertReviewerUserId())) {
            throw ApiException.conflict("EXPERT_PANEL_REQUIRED", "专家评审标段必须先配置完整有效的专家面板");
        }
        return panel;
    }

    private void assertPanelUsersValid(LotExtension panel) {
        requireEnabledExpert(panel.expertReviewerUserId(), "复核人");
        for (Long scorerId : panel.expertScorerIds()) {
            requireEnabledExpert(scorerId, "评分专家");
        }
    }

    private UserAccount requireEnabledExpert(Long userId, String label) {
        UserAccount account = userId == null ? null : users.findById(userId).orElse(null);
        if (account == null || account.role() != Role.EXPERT || !account.enabled()) {
            throw ApiException.badRequest("EXPERT_PANEL_INVALID", label + "必须是启用状态的专家账号");
        }
        return account;
    }
}
