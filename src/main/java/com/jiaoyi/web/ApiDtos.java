package com.jiaoyi.web;

import java.time.Instant;
import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class ApiDtos {

    private ApiDtos() {
    }

    public record MeResponse(
            long id, String username, String displayName, String role, long orgId, String orgName) {
    }

    public record PublicKeyResponse(
            String keyId, String algorithm, String publicKey, String format, String envelopeVersion) {
    }

    public record ProjectDraftRequest(
            @NotBlank(message = "项目名称不能为空")
            @Size(max = 200, message = "项目名称不能超过 200 个字符")
            String name,
            @Size(max = 2000, message = "项目概况不能超过 2000 个字符")
            String description,
            @NotNull(message = "最高限价不能为空")
            @Positive(message = "最高限价必须大于 0（单位：分）")
            Long maxPriceCents,
            @NotNull(message = "投标截止时间不能为空")
            Instant bidDeadline,
            @NotNull(message = "公示期不能为空")
            @Min(value = 1, message = "公示期至少 1 秒")
            @Max(value = 31536000, message = "公示期不能超过 365 天")
            Long publicitySeconds,
            @Size(max = 40, message = "评审规则代码不能超过 40 个字符")
            String evaluationRule,
            @Min(value = 0, message = "投标担保金额不能为负数")
            Long bidBondCents) {
    }

    public record ProjectInfo(
            long id, String projectNo, String regionCode, String name, String description,
            long purchaserOrgId, String purchaserOrgName, long createdBy, Instant createdAt, Instant updatedAt) {
    }

    public record LotInfo(
            long id, long projectId, String lotNo, String name, long maxPriceCents, Instant bidDeadline,
            long publicitySeconds, String evaluationRule, String status,
            Instant publishedAt, Instant openedAt, Instant evaluatedAt, Instant publicityEndAt,
            Instant awardedAt, Instant archivedAt,
            Long candidateBidId, Long candidateSupplierOrgId, Long candidatePriceCents,
            Long awardedBidId, Long awardedSupplierOrgId, Long awardPriceCents,
            String failureReason, Instant createdAt, Instant updatedAt,
            boolean manage, boolean biddingOpen, boolean awardable, long bidBondCents,
            int blockingCaseCount, List<Long> expertScorerIds, Long expertReviewerUserId) {
    }

    public record OpeningResultView(
            long bidId, String supplierName, Long priceCents, String outcome, String reason, Instant openedAt) {
    }

    public record EvaluationResultView(
            long bidId, String supplierName, String outcome, Long priceCents, String reason,
            Integer rankNo, Instant evaluatedAt) {
    }

    public record BidView(
            long bidId, String status, int currentVersion, String ciphertextSha256, Instant submittedAt) {
    }

    public record WinnerView(long bidId, long supplierOrgId, String supplierName, long priceCents) {
    }

    public record ArchiveView(
            long lotId, String snapshotSha256, String auditHeadHash, Instant createdAt) {
    }

    public record LotDetailResponse(
            ProjectInfo project, LotInfo lot, List<OpeningResultView> openingResults,
            List<EvaluationResultView> evaluationResults, BidView myBid, WinnerView winner, ArchiveView archive) {
    }

    public record LotSummaryResponse(
            long lotId, long projectId, String projectNo, String name, String description, String status,
            long maxPriceCents, Instant bidDeadline, Instant openedAt, Instant evaluatedAt,
            Instant publicityEndAt, Instant awardedAt, Instant archivedAt,
            String purchaserOrgName, Long winningPriceCents, boolean manage) {
    }

    public record AuditEntryView(
            long seq, Instant occurredAt, String actor, String action, String entityType, long entityId,
            String detailsJson, String prevHash, String entryHash) {
    }

    public record AuditVerifyResponse(boolean valid, long totalEntries, Long brokenAtSeq, String headHash) {
    }

    public record SealedEnvelopeRequest(String keyId, String wrappedKey, String iv, String ciphertext) {
    }

    public record BidReceiptResponse(
            long bidId, long lotId, int versionNo, String ciphertextSha256, Instant submittedAt) {
    }
}
