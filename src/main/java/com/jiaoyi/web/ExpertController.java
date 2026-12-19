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

    public record ExpertUserView(long id, String username, String displayName) {
    }

    public record ExpertPanelRequest(List<Long> scorerUserIds, Long reviewerUserId) {
    }

    public record ExpertPanelView(long lotId, Long reviewerUserId, List<Long> scorerUserIds) {
    }

    public record SubmitScoresRequest(Integer roundNo, List<ScoreInput> scores) {
    }

    public record ReturnRequest(String reason) {
    }

    public record ConfirmRequest(Integer roundNo) {
    }
}
