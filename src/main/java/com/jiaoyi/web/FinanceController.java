package com.jiaoyi.web;

import java.time.Instant;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.CurrentUserService;
import com.jiaoyi.finance.BondDetails;
import com.jiaoyi.finance.BondType;
import com.jiaoyi.finance.FinanceCallbackResult;
import com.jiaoyi.finance.FinanceCallbackService;
import com.jiaoyi.finance.FinanceOrder;
import com.jiaoyi.finance.FinanceReconciliationService;
import com.jiaoyi.finance.FinanceService;
import com.jiaoyi.finance.FinanceSettlementService;
import com.jiaoyi.finance.ReconciliationBatch;
import com.jiaoyi.finance.ReconciliationRequest;
import com.jiaoyi.organization.OrganizationRepository;

/** 投标担保申请/查询与公开验签回调接口。 */
@RestController
@RequestMapping("/api")
public class FinanceController {

    private final FinanceService financeService;
    private final FinanceSettlementService settlementService;
    private final FinanceReconciliationService reconciliationService;
    private final FinanceCallbackService callbackService;
    private final CurrentUserService currentUser;
    private final OrganizationRepository organizations;

    public FinanceController(FinanceService financeService, FinanceSettlementService settlementService,
                             FinanceReconciliationService reconciliationService,
                             FinanceCallbackService callbackService, CurrentUserService currentUser,
                             OrganizationRepository organizations) {
        this.financeService = financeService;
        this.settlementService = settlementService;
        this.reconciliationService = reconciliationService;
        this.callbackService = callbackService;
        this.currentUser = currentUser;
        this.organizations = organizations;
    }

    @PostMapping("/lots/{lotId}/bonds")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('SUPPLIER')")
    public BondView apply(@PathVariable long lotId, @RequestBody BondApplyRequest request) {
        CurrentUser me = currentUser.require();
        BondDetails details = financeService.applyBond(lotId, me, request.bondType(), request.validUntil());
        return view(details);
    }

    @GetMapping("/lots/{lotId}/bonds")
    public List<BondView> list(@PathVariable long lotId) {
        return financeService.listBonds(lotId, currentUser.require()).stream().map(this::view).toList();
    }

    @PostMapping("/lots/{lotId}/bonds/{bondId}/forfeit")
    @PreAuthorize("hasRole('PURCHASER')")
    public BondView forfeit(@PathVariable long lotId, @PathVariable long bondId) {
        return view(settlementService.requestForfeit(lotId, bondId, currentUser.require()));
    }

    @PostMapping("/finance/reconciliations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ReconciliationBatch reconcile(@RequestBody ReconciliationRequest request) {
        return reconciliationService.reconcile(currentUser.require(), request);
    }

    @GetMapping("/finance/reconciliations/{batchId}")
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ReconciliationBatch reconciliation(@PathVariable long batchId) {
        return reconciliationService.find(currentUser.require(), batchId);
    }

    @PostMapping("/finance/callbacks/{channel}")
    public ResponseEntity<String> callback(@PathVariable String channel,
                                           @RequestHeader(value = "X-Finance-Event-Id", required = false) String eventId,
                                           @RequestHeader(value = "X-Finance-Timestamp", required = false) String timestamp,
                                           @RequestHeader(value = "X-Finance-Signature", required = false) String signature,
                                           @RequestBody(required = false) String rawBody) {
        FinanceCallbackResult result = callbackService.handle(channel, eventId, timestamp, signature, rawBody);
        return ResponseEntity.status(result.status())
                .contentType(MediaType.APPLICATION_JSON)
                .body(result.body());
    }

    private BondView view(BondDetails details) {
        return new BondView(
                details.bond().id(),
                details.bond().bondNo(),
                details.bond().lotId(),
                details.bond().supplierOrgId(),
                organizations.nameOf(details.bond().supplierOrgId()),
                details.bond().bondType().name(),
                details.bond().amountCents(),
                details.bond().status().name(),
                details.bond().channel().name(),
                details.bond().validUntil(),
                details.bond().createdAt(),
                details.bond().activatedAt(),
                details.bond().closedAt(),
                details.bond().settlementReason(),
                details.orders().stream().map(FinanceController::orderView).toList());
    }

    private static FinanceOrderView orderView(FinanceOrder order) {
        return new FinanceOrderView(order.id(), order.orderNo(), order.purpose().name(),
                order.channel().name(), order.amountCents(), order.status().name(),
                order.createdAt(), order.completedAt(), order.externalTradeNo(), order.failureReason());
    }

    public record BondApplyRequest(BondType bondType, Instant validUntil) {
    }

    public record FinanceOrderView(
            long id, String orderNo, String purpose, String channel, long amountCents, String status,
            Instant createdAt, Instant completedAt, String externalTradeNo, String failureReason) {
    }

    public record BondView(
            long id, String bondNo, long lotId, long supplierOrgId, String supplierName,
            String bondType, long amountCents, String status, String channel, Instant validUntil,
            Instant createdAt, Instant activatedAt, Instant closedAt, String settlementReason,
            List<FinanceOrderView> orders) {
    }
}
