package com.jiaoyi.audit;

/**
 * 审计链完整性校验结果。
 *
 * @param valid 从首条记录到链头是否全部校验通过
 * @param totalEntries 本次实际读取并校验的审计记录条数
 * @param brokenAtSeq 首个校验失败的期望审计序号；校验通过时为 null
 * @param headHash 遍历校验累计得到的哈希；校验通过时为链头哈希，空链时为全零哈希
 */
public record AuditVerification(
        boolean valid,
        long totalEntries,
        Long brokenAtSeq,
        String headHash) {
}
