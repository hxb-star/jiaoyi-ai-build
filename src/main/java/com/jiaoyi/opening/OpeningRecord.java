package com.jiaoyi.opening;

import java.time.Instant;

/**
 * 标段开标时为单个投标生成的公开结果快照。
 *
 * @param id 开标记录主键
 * @param lotId 所属标段 ID
 * @param bidId 投标记录 ID
 * @param revisionNo 参与开标的投标版本号
 * @param supplierOrgId 投标供应商组织 ID
 * @param outcome 开标结果：DECRYPTED 或 INVALID
 * @param priceCents 解密并校验通过的报价（分）；无效时为 null
 * @param payloadJson 规范化后的投标正文 JSON；无效时为 null
 * @param reason 开标失败原因；成功解密时为 null
 * @param openedAt 开标时间（UTC）
 */
public record OpeningRecord(
        long id,
        long lotId,
        long bidId,
        int revisionNo,
        long supplierOrgId,
        OpeningOutcome outcome,
        Long priceCents,
        String payloadJson,
        String reason,
        Instant openedAt) {
}
