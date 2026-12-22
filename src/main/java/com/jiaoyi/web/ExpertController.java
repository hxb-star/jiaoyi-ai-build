package com.jiaoyi.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.jiaoyi.auth.CurrentUserService;
import com.jiaoyi.auth.UserAccount;
import com.jiaoyi.expert.ExpertPanel;
import com.jiaoyi.expert.ExpertReviewService;
import com.jiaoyi.expert.ExpertReviewView;
import com.jiaoyi.expert.ScoreInput;

/** 专家面板配置、独立评分提交与复核确认接口。 */
@RestController
@RequestMapping("/api")
public class ExpertController {

    private final ExpertReviewService service;
    private final CurrentUserService currentUser;

    public ExpertController(ExpertReviewService service, CurrentUserService currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @GetMapping("/expert-users")
    public List<ExpertUserView> expertUsers() {
        return service.listExpertUsers(currentUser.require()).stream()
                .map(ExpertController::userView).toList();
    }

    @PutMapping("/lots/{lotId}/expert-panel")
    public ExpertPanelView configurePanel(@PathVariable long lotId, @RequestBody ExpertPanelRequest request) {
        ExpertPanel panel = service.configurePanel(lotId, currentUser.require(),
                request.scorerUserIds(), request.reviewerUserId());
        return new ExpertPanelView(panel.lotId(), panel.reviewerUserId(), panel.scorerUserIds());
    }

    @GetMapping("/lots/{lotId}/expert-review")
    public ExpertReviewView review(@PathVariable long lotId,
                                   @RequestParam(required = false) Integer roundNo) {
        return service.getReview(lotId, currentUser.require(), roundNo);
    }

    @PostMapping("/lots/{lotId}/expert-scores")
    public ExpertReviewView submitScores(@PathVariable long lotId, @RequestBody SubmitScoresRequest request) {
        return service.submitScores(lotId, currentUser.require(), request.roundNo(), request.scores());
    }

    @PostMapping("/lots/{lotId}/expert-review/{roundNo}/return")
    public ExpertReviewView returnForRescore(@PathVariable long lotId, @PathVariable int roundNo,
                                             @RequestBody ReturnRequest request) {
        return service.returnForRescore(lotId, currentUser.require(), roundNo, request.reason());
    }

    @PostMapping("/lots/{lotId}/expert-review/confirm")
    public ExpertReviewView confirm(@PathVariable long lotId, @RequestBody ConfirmRequest request) {
        return service.confirm(lotId, currentUser.require(), request.roundNo());
    }

    private static ExpertUserView userView(UserAccount user) {
        return new ExpertUserView(user.id(), user.username(), user.displayName());
    }

    /**
     * 可供采购人选择的启用专家账号视图。
     *
     * @param id 用户 ID
     * @param username 登录用户名
     * @param displayName 用户显示名称
     */
    public record ExpertUserView(long id, String username, String displayName) {
    }

    /**
     * 配置标段专家面板的请求体。
     *
     * @param scorerUserIds 3 名不同且启用的评分专家用户 ID 列表
     * @param reviewerUserId 与评分专家不同且启用的复核专家用户 ID
     */
    public record ExpertPanelRequest(List<Long> scorerUserIds, Long reviewerUserId) {
    }

    /**
     * 专家面板配置结果响应。
     *
     * @param lotId 标段 ID
     * @param reviewerUserId 复核专家用户 ID
     * @param scorerUserIds 评分专家用户 ID 列表
     */
    public record ExpertPanelView(long lotId, Long reviewerUserId, List<Long> scorerUserIds) {
    }

    /**
     * 评分专家提交本轮评分的请求体。
     *
     * @param roundNo 目标评审轮次号，必须等于当前活动轮次
     * @param scores 评分项列表，必须且只能覆盖本轮全部有效投标
     */
    public record SubmitScoresRequest(Integer roundNo, List<ScoreInput> scores) {
    }

    /**
     * 复核专家退回重评的请求体。
     *
     * @param reason 退回原因，去除首尾空白后不能为空且最多 500 个字符
     */
    public record ReturnRequest(String reason) {
    }

    /**
     * 复核专家确认评审结果的请求体。
     *
     * @param roundNo 要确认的评审轮次号，必须等于当前活动轮次
     */
    public record ConfirmRequest(Integer roundNo) {
    }
}
