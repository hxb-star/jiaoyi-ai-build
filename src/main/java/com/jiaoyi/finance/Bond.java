package com.jiaoyi.finance;

import java.time.Instant;

/**
 * 投标担保领域对象；同一标段同一供应商仅允许存在一笔，金额由标段要求决定。
 *
 * @param id 担保记录主键
 * @param bondNo 担保业务编号，以 BD- 开头且唯一
 * @param lotId 所属标段 ID
 * @param supplierOrgId 投标供应商组织 ID
 * @param bondType 担保类型：CASH 现金保证金或 GUARANTEE 银行保函
 * @param amountCents 担保金额（分）
 * @param status 当前担保状态
 * @param channel 处理该担保的外部通道：现金走 PAY，银行保函走 BANK
 * @param validUntil 保函有效期（UTC），仅银行保函有值，其余情况为 null
 * @param createdBy 申请担保的供应商用户 ID
 * @param createdAt 创建时间（UTC）
 * @param updatedAt 最后更新时间（UTC）
 * @param activatedAt 激活生效时间（UTC）；尚未生效时为 null
 * @param closedAt 关闭时间（UTC）；失败、解除或没收结算后写入，未关闭时为 null
 * @param settlementReason 结算或关闭原因；未关闭时可为 null
 */
public record Bond(
        long id,
        String bondNo,
        long lotId,
        long supplierOrgId,
        BondType bondType,
        long amountCents,
        BondStatus status,
        FinanceChannel channel,
        Instant validUntil,
        long createdBy,
        Instant createdAt,
        Instant updatedAt,
        Instant activatedAt,
        Instant closedAt,
        String settlementReason) {
}
