package com.jiaoyi.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.jiaoyi.archive.ArchiveRecord;
import com.jiaoyi.archive.ArchiveService;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.CurrentUserService;
import com.jiaoyi.bid.BidReceipt;
import com.jiaoyi.bid.BidService;
import com.jiaoyi.bid.SealedEnvelope;
import com.jiaoyi.lifecycle.LotActionService;
import com.jiaoyi.project.ProjectDraftCommand;
import com.jiaoyi.project.ProjectService;
import com.jiaoyi.web.ApiDtos.AuditEntryView;
import com.jiaoyi.web.ApiDtos.BidReceiptResponse;
import com.jiaoyi.web.ApiDtos.LotDetailResponse;
import com.jiaoyi.web.ApiDtos.LotSummaryResponse;
import com.jiaoyi.web.ApiDtos.ProjectDraftRequest;
import com.jiaoyi.web.ApiDtos.SealedEnvelopeRequest;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/lots")
public class LotController {

    private final CurrentUserService currentUser;
    private final ProjectService projectService;
    private final BidService bidService;
    private final LotActionService actionService;
    private final ArchiveService archiveService;
    private final LotQueryService queries;

    public LotController(CurrentUserService currentUser, ProjectService projectService, BidService bidService,
                         LotActionService actionService, ArchiveService archiveService, LotQueryService queries) {
        this.currentUser = currentUser;
        this.projectService = projectService;
        this.bidService = bidService;
        this.actionService = actionService;
        this.archiveService = archiveService;
        this.queries = queries;
    }

    @GetMapping
    public List<LotSummaryResponse> list() {
        return queries.list(currentUser.require());
    }

    @GetMapping("/{lotId}")
    public LotDetailResponse detail(@PathVariable long lotId) {
        return queries.detail(lotId, currentUser.require());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('PURCHASER')")
    public LotDetailResponse create(@Valid @RequestBody ProjectDraftRequest request) {
        CurrentUser me = currentUser.require();
        long lotId = projectService.createDraft(me, command(request));
        return queries.detail(lotId, me);
    }

    @PutMapping("/{lotId}")
    @PreAuthorize("hasRole('PURCHASER')")
    public LotDetailResponse updateDraft(@PathVariable long lotId,
                                         @Valid @RequestBody ProjectDraftRequest request) {
        CurrentUser me = currentUser.require();
        projectService.updateDraft(lotId, me, command(request));
        return queries.detail(lotId, me);
    }

    @PostMapping("/{lotId}/publish")
    @PreAuthorize("hasRole('PURCHASER')")
    public LotDetailResponse publish(@PathVariable long lotId) {
        CurrentUser me = currentUser.require();
        projectService.publish(lotId, me);
        return queries.detail(lotId, me);
    }

    @PostMapping("/{lotId}/award")
    @PreAuthorize("hasRole('PURCHASER')")
    public LotDetailResponse award(@PathVariable long lotId) {
        CurrentUser me = currentUser.require();
        actionService.award(lotId, me);
        return queries.detail(lotId, me);
    }

    @PostMapping("/{lotId}/archive")
    @PreAuthorize("hasRole('PURCHASER')")
    public LotDetailResponse archive(@PathVariable long lotId) {
        CurrentUser me = currentUser.require();
        ArchiveRecord ignored = archiveService.archive(lotId, me);
        return queries.detail(lotId, me);
    }

    @GetMapping("/{lotId}/audit")
    public List<AuditEntryView> audit(@PathVariable long lotId) {
        return queries.auditForLot(lotId, currentUser.require());
    }

    /**
     * Idempotency-Key 是客户端生成的幂等键，用来保证投标提交 POST /api/lots/{lotId}/bids 在网络重试、用户重复点击或浏览器重复提交时，不会重复生成新版本。
     *
     * 解决什么问题
     *
     * 投标接口每次成功调用都会使版本号加 1（v1 → v2 → …），并写入一条审计事件。如果请求已经到达服务端并写入了数据库，但响应在网络上丢失，客户端重试时如果没有幂等键，
     * 就会产生一个多余的新版本，供应商也可能误以为自己重复投标了。因此这里要求客户端为一次“逻辑提交”生成一个 UUID 作为幂等键，并在重试时复用同一个键
     * @param lotId
     * @param idempotencyKey
     * @param body
     * @return
     */
    @PostMapping("/{lotId}/bids")
    @PreAuthorize("hasRole('SUPPLIER')")
    public BidReceiptResponse submitBid(@PathVariable long lotId,
                                        @RequestHeader("Idempotency-Key") String idempotencyKey,
                                        @RequestBody SealedEnvelopeRequest body) {
        CurrentUser me = currentUser.require();
        SealedEnvelope envelope = new SealedEnvelope(body.keyId(), body.wrappedKey(), body.iv(), body.ciphertext());
        BidReceipt receipt = bidService.submit(lotId, me, idempotencyKey, envelope, body.attachmentId());
        return new BidReceiptResponse(receipt.bidId(), receipt.lotId(), receipt.versionNo(),
                receipt.ciphertextSha256(), receipt.submittedAt());
    }

    @PostMapping("/{lotId}/bids/withdraw")
    @PreAuthorize("hasRole('SUPPLIER')")
    public LotDetailResponse withdrawBid(@PathVariable long lotId) {
        CurrentUser me = currentUser.require();
        bidService.withdraw(lotId, me);
        return queries.detail(lotId, me);
    }

    private static ProjectDraftCommand command(ProjectDraftRequest request) {
        return new ProjectDraftCommand(request.name(), request.description(), request.maxPriceCents(),
                request.bidDeadline(), request.publicitySeconds(), request.evaluationRule(),
                request.bidBondCents());
    }
}
