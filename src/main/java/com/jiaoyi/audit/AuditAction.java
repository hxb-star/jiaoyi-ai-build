package com.jiaoyi.audit;

/**
 * 全局审计动作枚举。
 * 枚举名即持久化到 audit_log.action 与参与哈希链计算的编码，重命名会影响历史审计校验。
 */
public enum AuditAction {

    /** 创建项目草稿 */
    PROJECT_CREATED,
    /** 修改项目草稿 */
    DRAFT_UPDATED,
    /** 发布标段并冻结招标条款 */
    LOT_PUBLISHED,
    /** 提交密封投标 */
    BID_SEALED,
    /** 截止前撤回投标 */
    BID_WITHDRAWN,
    /** 到达截止时间并完成开标 */
    LOT_OPENED,
    /** 开启单个密封投标信封 */
    BID_OPENED,
    /** 自动评审完成 */
    LOT_EVALUATED,
    /** 自动评审判定流标 */
    LOT_FAILED,
    /** 开始中标候选人公示 */
    CANDIDATE_PUBLICITY_STARTED,
    /** 公示期满确认定标 */
    LOT_AWARDED,
    /** 归档标段并生成快照 */
    LOT_ARCHIVED,
    /** 终止采购并流标 */
    LOT_TERMINATED,
    /** 发布公告 */
    ANNOUNCEMENT_PUBLISHED,
    /** 提交异议 */
    OBJECTION_FILED,
    /** 提交投诉 */
    COMPLAINT_FILED,
    /** 处理异议并作出决定 */
    OBJECTION_DECIDED,
    /** 处理投诉并作出决定 */
    COMPLAINT_DECIDED,
    /** 申请投标担保，创建激活订单 */
    BID_BOND_CREATED,
    /** 担保激活成功 */
    BID_BOND_ACTIVATED,
    /** 担保激活失败 */
    BOND_ACTIVATION_FAILED,
    /** 创建担保结算订单（退还/解除/没收） */
    BOND_SETTLEMENT_REQUESTED,
    /** 担保已退还或解除 */
    BOND_RELEASED,
    /** 担保已没收 */
    BOND_FORFEITED,
    /** 担保结算失败 */
    BOND_SETTLEMENT_FAILED,
    /** 配置专家评审面板 */
    EXPERT_PANEL_CONFIGURED,
    /** 开始专家评审 */
    EXPERT_REVIEW_STARTED,
    /** 专家提交评分 */
    EXPERT_SCORES_SUBMITTED,
    /** 专家评分齐备，可复核 */
    EXPERT_REVIEW_READY,
    /** 复核退回专家重新评分 */
    EXPERT_REVIEW_RETURNED,
    /** 复核确认专家评分并产生结果 */
    EXPERT_REVIEW_CONFIRMED,
    /** 上传并确认招标文件附件 */
    TENDER_ATTACHMENT_ADDED,
    /** 删除草稿期的招标文件附件 */
    TENDER_ATTACHMENT_REMOVED,
    /** 上传并确认投标文件附件 */
    BID_ATTACHMENT_UPLOADED,
    /** 开标时成功校验并开放投标文件附件 */
    BID_ATTACHMENT_OPENED,
    /** 完成通道对账批次 */
    RECONCILIATION_COMPLETED;

    /** 返回持久化与哈希计算使用的动作编码，与枚举名一致。 */
    public String code() {
        return name();
    }
}
