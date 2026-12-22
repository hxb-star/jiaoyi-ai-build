package com.jiaoyi.expert;

import java.time.Instant;
import java.util.List;

/**
 * 专家评审查询/操作响应；allScores 按调用者角色与轮次状态决定是否为 null。
 *
 * @param lotId 标段 ID
 * @param roundNo 当前评审轮次号
 * @param reviewStatus 当前轮次状态编码
 * @param lotStatus 标段状态编码
 * @param myAssignmentRole 当前调用者在评审中的角色编码：SCORER、REVIEWER、PURCHASER 或 SUPERVISOR
 * @param reviewerUserId 复核专家的用户 ID
 * @param scorerCount 评分专家人数
 * @param submittedCount 本轮已提交评分的评分专家人数
 * @param myScored 当前调用者是否已在本轮提交评分；仅评分专家可能为 true
 * @param validBids 通过基础有效性审查、需要评分的有效投标列表
 * @param myScores 当前评分专家在本轮已提交的评分；非评分专家时为空列表
 * @param allScores 本轮全部专家评分；仅监管人员或非 PENDING 轮次的复核专家可见，其余情况为 null
 * @param returnReason 复核退回原因；未被退回时为 null
 * @param reviewedAt 复核确认或退回时间（UTC）；尚未复核时为 null
 */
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

    /**
     * 专家评分界面展示的有效投标信息。
     *
     * @param bidId 投标记录 ID
     * @param supplierName 投标供应商名称
     * @param priceCents 投标报价（分）
     */
    public record ValidBidView(long bidId, String supplierName, long priceCents) {
    }

    /**
     * 专家评分明细，用于向有权限的调用方展示评分。
     *
     * @param expertUserId 评分专家用户 ID
     * @param expertUsername 评分专家用户名
     * @param bidId 被评分投标的记录 ID
     * @param score 该专家给出的评分（0～100 分）
     */
    public record ScoreView(long expertUserId, String expertUsername, long bidId, int score) {
    }
}
