package com.jiaoyi.expert;

import java.time.Instant;
import java.util.List;

/** 专家评审查询/操作响应；allScores 按调用者角色与轮次状态决定是否为 null。 */
public record ExpertReviewView(
        long lotId,
        int roundNo,
        String reviewStatus,
        String lotStatus,
        String myAssignmentRole,
        Long reviewerUserId,
        int scorerCount,
        int submittedCount,
        boolean myScored,
        List<ValidBidView> validBids,
        List<ScoreView> myScores,
        List<ScoreView> allScores,
        String returnReason,
        Instant reviewedAt) {

    public record ValidBidView(long bidId, String supplierName, long priceCents) {
    }

    public record ScoreView(long expertUserId, String expertUsername, long bidId, int score) {
    }
}
