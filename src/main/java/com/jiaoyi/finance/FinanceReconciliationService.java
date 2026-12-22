package com.jiaoyi.finance;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.Role;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.TimeSource;

/**
 * 监管对账：按订单号匹配内部担保订单与外部对账单，金额不一致优先于状态不一致。
 * 整批结果作为时点快照持久化，重复订单号直接拒绝整批，不污染已保存批次。
 */
@Service
public class FinanceReconciliationService {

    private static final Set<String> EXTERNAL_STATUSES = Set.of("PENDING", "SUCCEEDED", "FAILED");
    private static final int MAX_LINES = 5000;

    private final FinanceRepository finance;
    private final AuditService audit;
    private final TimeSource timeSource;
    private final ObjectMapper objectMapper;

    public FinanceReconciliationService(FinanceRepository finance, AuditService audit,
                                        TimeSource timeSource, ObjectMapper objectMapper) {
        this.finance = finance;
        this.audit = audit;
        this.timeSource = timeSource;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public ReconciliationBatch reconcile(CurrentUser actor, ReconciliationRequest request) {
        requireSupervisor(actor);
        if (request == null) {
            throw ApiException.badRequest("RECONCILIATION_BODY_REQUIRED", "缺少对账请求体");
        }
        FinanceChannel channel;
        try {
            channel = FinanceChannel.valueOf(request.channel());
        } catch (Exception e) {
            throw ApiException.badRequest("RECONCILIATION_CHANNEL_INVALID", "对账通道必须为 PAY 或 BANK");
        }
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        Instant asOf = request.asOf() == null ? now : request.asOf();
        List<ReconciliationLine> lines = request.lines() == null ? List.of() : request.lines();
        if (lines.size() > MAX_LINES) {
            throw ApiException.badRequest("RECONCILIATION_TOO_LARGE", "单次对账明细不能超过 " + MAX_LINES + " 行");
        }
        Map<String, ReconciliationLine> externalByOrder = new LinkedHashMap<>();
        for (ReconciliationLine line : lines) {
            if (line == null || line.orderNo() == null || line.orderNo().isBlank()) {
                throw ApiException.badRequest("STATEMENT_LINE_INVALID", "对账明细缺少订单号");
            }
            if (line.amountCents() == null || line.amountCents() < 0) {
                throw ApiException.badRequest("STATEMENT_AMOUNT_INVALID", "对账明细金额必须为非负整数分");
            }
            if (line.status() == null || !EXTERNAL_STATUSES.contains(line.status())) {
                throw ApiException.badRequest("STATEMENT_STATUS_INVALID", "对账明细状态必须为 PENDING/SUCCEEDED/FAILED");
            }
            if (externalByOrder.put(line.orderNo(), line) != null) {
                throw ApiException.badRequest("DUPLICATE_STATEMENT_ORDER",
                        "对账单订单号重复：" + line.orderNo());
            }
        }

        List<FinanceOrder> internalOrders = finance.findOrdersByChannelCreatedAtOrBefore(channel, asOf);
        Map<String, FinanceOrder> internalByOrder = new LinkedHashMap<>();
        for (FinanceOrder order : internalOrders) {
            internalByOrder.put(order.orderNo(), order);
        }
        List<ReconciliationItem> items = new ArrayList<>();
        int matched = 0;
        for (FinanceOrder order : internalOrders) {
            ReconciliationLine ext = externalByOrder.get(order.orderNo());
            if (ext == null) {
                items.add(new ReconciliationItem(order.orderNo(), "INTERNAL_ONLY",
                        order.status().name(), null, order.amountCents(), null, null,
                        "内部有订单，对账单未包含"));
                continue;
            }
            if (!ext.amountCents().equals(order.amountCents())) {
                items.add(new ReconciliationItem(order.orderNo(), "AMOUNT_MISMATCH",
                        order.status().name(), ext.status(), order.amountCents(), ext.amountCents(),
                        ext.externalTradeNo(), "金额不一致：内部 " + order.amountCents()
                                + " 分，外部 " + ext.amountCents() + " 分"));
                continue;
            }
            if (!ext.status().equals(order.status().name())) {
                items.add(new ReconciliationItem(order.orderNo(), "STATUS_MISMATCH",
                        order.status().name(), ext.status(), order.amountCents(), ext.amountCents(),
                        ext.externalTradeNo(), "状态不一致：内部 " + order.status()
                                + "，外部 " + ext.status()));
                continue;
            }
            items.add(new ReconciliationItem(order.orderNo(), "MATCHED",
                    order.status().name(), ext.status(), order.amountCents(), ext.amountCents(),
                    ext.externalTradeNo(), "与对账单一致"));
            matched++;
        }
        for (ReconciliationLine line : lines) {
            if (internalByOrder.containsKey(line.orderNo())) {
                continue;
            }
            items.add(new ReconciliationItem(line.orderNo(), "EXTERNAL_ONLY",
                    null, line.status(), null, line.amountCents(), line.externalTradeNo(),
                    "对账单有记录，内部无对应订单"));
        }

        String itemsJson;
        try {
            itemsJson = objectMapper.writeValueAsString(items);
        } catch (Exception e) {
            throw new IllegalStateException("对账结果序列化失败", e);
        }
        int diff = items.size() - matched;
        long batchId = finance.insertReconciliationBatch(channel.name(), asOf, actor.id(), now,
                internalOrders.size(), lines.size(), matched, diff, itemsJson);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("batchId", batchId);
        details.put("channel", channel.name());
        details.put("asOf", asOf.toString());
        details.put("totalInternal", internalOrders.size());
        details.put("totalExternal", lines.size());
        details.put("matchedCount", matched);
        details.put("diffCount", diff);
        audit.appendEntity("RECONCILIATION", batchId, Actor.of(actor),
                AuditAction.RECONCILIATION_COMPLETED, details);
        return new ReconciliationBatch(batchId, channel.name(), asOf, actor.id(), now,
                internalOrders.size(), lines.size(), matched, diff, List.copyOf(items));
    }

    @Transactional(readOnly = true)
    public ReconciliationBatch find(CurrentUser actor, long batchId) {
        requireSupervisor(actor);
        ReconciliationBatchRow row = finance.findReconciliationBatch(batchId)
                .orElseThrow(() -> ApiException.notFound("RECONCILIATION_NOT_FOUND", "对账批次不存在"));
        try {
            List<ReconciliationItem> items = objectMapper.readValue(row.itemsJson(),
                    new TypeReference<List<ReconciliationItem>>() { });
            return new ReconciliationBatch(row.id(), row.channel(), row.asOf(), row.createdBy(),
                    row.createdAt(), row.totalInternal(), row.totalExternal(), row.matchedCount(),
                    row.diffCount(), items);
        } catch (Exception e) {
            throw new IllegalStateException("已保存的对账明细无法解析: batchId=" + batchId, e);
        }
    }

    private static void requireSupervisor(CurrentUser actor) {
        if (actor.role() != Role.SUPERVISOR) {
            throw ApiException.forbidden("RECONCILIATION_FORBIDDEN", "只有监管人员可以进行对账");
        }
    }
}
