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
import com.jiaoyi.finance.FinanceSimulationService;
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
    private final FinanceSimulationService simulationService;
    private final CurrentUserService currentUser;
    private final OrganizationRepository organizations;

    public FinanceController(FinanceService financeService, FinanceSettlementService settlementService,
                             FinanceReconciliationService reconciliationService,
                             FinanceCallbackService callbackService, FinanceSimulationService simulationService,
                             CurrentUserService currentUser,
                             OrganizationRepository organizations) {
        this.financeService = financeService;
        this.settlementService = settlementService;
        this.reconciliationService = reconciliationService;
        this.callbackService = callbackService;
        this.simulationService = simulationService;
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

    /**
     *
     * @param channel
     * @param eventId 渠道侧为单条回调通知分配的唯一事件标识, 同一条通知被重复投递（渠道重试）时，eventId 和请求原文都保持不变
     * @param timestamp
     * @param signature
     * @param rawBody
     * @return
     */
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

    /**
     * 模拟担保通道发送 ORDER_SUCCEEDED 回调：服务端按订单生成签名报文，再发到现有回调入口验签处理。
     *
     * @param orderNo 担保订单编号
     * @return 现有回调接口返回的 HTTP 状态码与响应体
     */
    @PostMapping("/finance/orders/{orderNo}/simulate-success")
    @PreAuthorize("hasRole('SUPPLIER')")
    public ResponseEntity<String> simulateSuccess(@PathVariable String orderNo) {
        CurrentUser me = currentUser.require();
        FinanceCallbackResult result = simulationService.simulateActivationSuccess(orderNo, me);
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

    /**
     * 申请投标担保的请求体。
     *
     * @param bondType 担保类型：CASH（现金保证金）或 GUARANTEE（银行保函），不能为空
     * @param validUntil 银行保函有效期（UTC），保函申请必填且须晚于投标截止时间；现金保证金忽略
     */
    public record BondApplyRequest(BondType bondType, Instant validUntil) {
    }

    /**
     * 担保订单展示视图。
     *
     * @param id 担保订单 ID
     * @param orderNo 担保订单编号
     * @param purpose 订单用途编码：ACTIVATE、REFUND、RELEASE 或 FORFEIT
     * @param channel 处理通道编码：PAY 或 BANK
     * @param amountCents 订单金额（分）
     * @param status 订单状态编码：PENDING、SUCCEEDED 或 FAILED
     * @param createdAt 创建时间（UTC）
     * @param completedAt 完成时间（UTC）；待处理时为 null
     * @param externalTradeNo 外部通道交易流水号；未返回时为 null
     * @param failureReason 失败原因；成功或待处理时为 null
     */
    public record FinanceOrderView(
            long id, String orderNo, String purpose, String channel, long amountCents, String status,
            Instant createdAt, Instant completedAt, String externalTradeNo, String failureReason) {
    }

    /**
     * 投标担保聚合视图，包含担保及关联订单。
     *
     * @param id 担保记录 ID
     * @param bondNo 担保业务编号
     * @param lotId 标段 ID
     * @param supplierOrgId 供应商组织 ID
     * @param supplierName 供应商名称
     * @param bondType 担保类型编码：CASH 或 GUARANTEE
     * @param amountCents 担保金额（分）
     * @param status 担保状态编码：PENDING、ACTIVE、RELEASED、FORFEITED 或 FAILED
     * @param channel 处理通道编码：PAY 或 BANK
     * @param validUntil 保函有效期（UTC）；现金保证金时为 null
     * @param createdAt 创建时间（UTC）
     * @param activatedAt 生效时间（UTC）；尚未生效时为 null
     * @param closedAt 关闭时间（UTC）；未关闭时为 null
     * @param settlementReason 结算或关闭原因；未关闭时为 null
     * @param orders 该担保的订单列表，最新在前
     */
    public record BondView(
            long id, String bondNo, long lotId, long supplierOrgId, String supplierName,
            String bondType, long amountCents, String status, String channel, Instant validUntil,
            Instant createdAt, Instant activatedAt, Instant closedAt, String settlementReason,
            List<FinanceOrderView> orders) {
    }
}
