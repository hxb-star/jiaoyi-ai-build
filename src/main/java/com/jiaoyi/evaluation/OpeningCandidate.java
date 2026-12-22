package com.jiaoyi.evaluation;

import java.time.Instant;

/**
 * 开标时捕获、提供给确定性评审器的业务事实。
 * payloadValid=false 表示该信封无法解密为合法的报价承诺。
 *
 * @param bidId 投标记录 ID
 * @param supplierOrgId 投标供应商组织 ID
 * @param priceCents 开标得到的报价（分）；解密或校验失败时可为 null
 * @param payloadValid 是否成功解密并解析为合法的报价载荷
 * @param invalidReason 载荷无效的原因；有效时为 null
 * @param submittedAt 对应投标版本的提交时间（UTC），用于同价时排序
 */
public record OpeningCandidate(
        long bidId,
        long supplierOrgId,
        Long priceCents,
        boolean payloadValid,
        String invalidReason,
        Instant submittedAt) {
}
