package com.jiaoyi.finance;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jiaoyi.audit.Actor;
import com.jiaoyi.audit.AuditAction;
import com.jiaoyi.audit.AuditService;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.Hashes;
import com.jiaoyi.common.TimeSource;

/**
 * 担保通道回调处理：先验签，再按事件唯一键保证幂等。
 * 同一事件原文一致重放返回首次保存的响应（duplicate=true），不检查时间窗、不重复迁移；
 * 验签通过的新事件遇到金额不符或订单终态时也落确定结果，避免渠道无限重试。
 */
@Service
public class FinanceCallbackService {

    private final FinanceRepository finance;
    private final AuditService audit;
    private final TimeSource timeSource;
    private final ObjectMapper objectMapper;
    private final String secret;
    private final long windowSeconds;

    public FinanceCallbackService(FinanceRepository finance, AuditService audit, TimeSource timeSource,
                                  ObjectMapper objectMapper,
                                  @Value("${app.finance.callback-secret:local-demo-finance-secret}") String secret,
                                  @Value("${app.finance.callback-window-seconds:300}") long windowSeconds) {
        this.finance = finance;
        this.audit = audit;
        this.timeSource = timeSource;
        this.objectMapper = objectMapper;
        this.secret = secret;
        this.windowSeconds = windowSeconds;
    }

    @Transactional
    public FinanceCallbackResult handle(String rawChannel, String eventId, String timestamp,
                                        String signature, String rawBody) {
        String channelName = rawChannel == null ? "" : rawChannel.trim();
        FinanceChannel channel;
        try {
            channel = FinanceChannel.valueOf(channelName);
        } catch (IllegalArgumentException e) {
            return simpleError(400, "CALLBACK_CHANNEL_INVALID", "未知的担保回调通道");
        }
        if (isBlank(eventId) || isBlank(timestamp) || isBlank(signature) || rawBody == null) {
            return simpleError(400, "CALLBACK_HEADERS_INVALID", "回调头或请求体缺失");
        }
        if (!FinanceSignature.verify(secret, timestamp, channel.name(), eventId, rawBody, signature)) {
            return simpleError(401, "CALLBACK_SIGNATURE_INVALID", "回调签名校验失败");
        }
        if (eventId.length() > 100 || !eventId.matches("[A-Za-z0-9._:-]+")) {
            return simpleError(400, "CALLBACK_EVENT_ID_INVALID",
                    "回调事件 ID 必须为 1 到 100 位字母、数字、点、下划线、冒号或连字符");
        }
        String bodyHash = Hashes.sha256Hex(rawBody);
        Optional<FinanceCallbackEvent> existing = finance.findCallback(channel.name(), eventId);
        if (existing.isPresent()) {
            return replayOrConflict(existing.get(), bodyHash);
        }

        long timestampSeconds;
        try {
            timestampSeconds = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            return simpleError(400, "CALLBACK_TIMESTAMP_INVALID", "回调时间戳格式不正确");
        }
        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        /**
         * 防重放攻击：把回调头里的 timestamp（秒级 Unix 时间戳）和当前时间比较，
         * 绝对差超过 windowSeconds（默认 300 秒，配置项 app.finance.callback-window-seconds）
         * 就直接拒绝。这样截获的旧签名回调只能在有限时间内被利用，不能无限期重放
         */
        if (Math.abs(now.getEpochSecond() - timestampSeconds) > windowSeconds) {
            return simpleError(400, "CALLBACK_TIMESTAMP_INVALID", "回调时间戳已超出允许时间窗");
        }
        if (finance.claimCallback(channel.name(), eventId, bodyHash, now) == 0) {
            FinanceCallbackEvent concurrent = finance.findCallback(channel.name(), eventId)
                    .orElseThrow(() -> new IllegalStateException("回调事件占用后不可读"));
            return replayOrConflict(concurrent, bodyHash);
        }
        return applyPayload(new CallbackContext(channel, eventId, now), rawBody);
    }

    /**
     * 事件占位成功后解析并校验请求体，再加载订单进入状态迁移。
     * 此阶段的所有拒绝结果都会持久化，保证同一事件重放返回稳定响应。
     */
    private FinanceCallbackResult applyPayload(CallbackContext ctx, String rawBody) {
        FinanceCallbackPayload payload;
        try {
            payload = objectMapper.readValue(rawBody, FinanceCallbackPayload.class);
        } catch (Exception e) {
            return ctx.reject(null, null, 400, "CALLBACK_BODY_INVALID", "回调请求体格式不正确");
        }
        if (isBlank(payload.orderNo()) || isBlank(payload.eventType())) {
            return ctx.reject(truncateNullable(payload.eventType(), 32),
                    truncateNullable(payload.orderNo(), 40), 400, "CALLBACK_BODY_INVALID",
                    "回调订单号与事件类型不能为空");
        }
        if (payload.orderNo().length() > 40 || payload.eventType().length() > 32
                || (payload.externalTradeNo() != null && payload.externalTradeNo().length() > 80)) {
            // 先校验列宽，避免 MySQL 严格模式抛错回滚，或 INSERT IGNORE 静默截断事件 ID 造成幂等失效。
            return ctx.reject(truncate(payload.eventType(), 32), truncate(payload.orderNo(), 40),
                    400, "CALLBACK_FIELD_TOO_LONG", "回调字段超过协议长度限制");
        }
        Optional<FinanceOrder> snapshot = finance.findOrderByOrderNo(payload.orderNo());
        if (snapshot.isEmpty()) {
            return ctx.reject(payload.eventType(), payload.orderNo(), 404, "ORDER_NOT_FOUND",
                    "回调对应的担保订单不存在");
        }

        // 先锁担保、再锁订单；结算创建订单时也先锁担保，避免相反锁顺序形成死锁。
        Optional<Bond> bondOpt = finance.findBondForUpdate(snapshot.get().bondId());
        Optional<FinanceOrder> orderOpt = finance.findOrderByOrderNoForUpdate(payload.orderNo());
        if (bondOpt.isEmpty() || orderOpt.isEmpty()) {
            return ctx.reject(payload.eventType(), payload.orderNo(), 404, "ORDER_NOT_FOUND",
                    "回调对应的担保订单不存在");
        }
        return applyLockedOrder(ctx, payload, bondOpt.get(), orderOpt.get());
    }

    /**
     * 在已加锁的订单与担保上做业务校验并执行状态迁移。
     */
    private FinanceCallbackResult applyLockedOrder(CallbackContext ctx, FinanceCallbackPayload payload,
                                                   Bond bond, FinanceOrder order) {
        if (order.channel() != ctx.channel) {
            return ctx.settle(payload, order, bond, "REJECTED", 400, "CALLBACK_CHANNEL_MISMATCH",
                    "回调渠道与订单渠道不一致");
        }
        if (payload.amountCents() == null || payload.amountCents() != order.amountCents()) {
            return ctx.settle(payload, order, bond, "REJECTED", 400, "CALLBACK_AMOUNT_MISMATCH",
                    "回调金额与订单金额不一致");
        }
        if (!"ORDER_SUCCEEDED".equals(payload.eventType()) && !"ORDER_FAILED".equals(payload.eventType())) {
            return ctx.settle(payload, order, bond, "REJECTED", 400, "CALLBACK_EVENT_TYPE_INVALID",
                    "未知的回调事件类型");
        }
        if (order.status() != FinanceOrderStatus.PENDING) {
            return ctx.settle(payload, order, bond, "IGNORED", 200, null, "订单已终态，回调被忽略");
        }
        if ("ORDER_FAILED".equals(payload.eventType())) {
            return applyFailed(ctx, payload, order, bond);
        }
        return applySucceeded(ctx, payload, order, bond);
    }

    private FinanceCallbackResult applyFailed(CallbackContext ctx, FinanceCallbackPayload payload,
                                              FinanceOrder order, Bond bond) {
        String reason = isBlank(payload.failureReason()) ? "渠道返回失败" : truncate(payload.failureReason(), 255);
        boolean activation = order.purpose() == FinanceOrderPurpose.ACTIVATE;
        if (activation && bond.status() == BondStatus.PENDING) {
            finance.failBond(bond.id(), ctx.now, reason);
        }
        if (finance.finishOrder(order.id(), FinanceOrderStatus.FAILED, ctx.now,
                payload.externalTradeNo(), reason, ctx.now) != 1) {
            throw new IllegalStateException("回调失败迁移订单状态异常");
        }
        Bond updatedBond = finance.findBondById(bond.id()).orElseThrow();
        FinanceOrder updatedOrder = finance.findOrderByOrderNo(payload.orderNo()).orElseThrow();
        Map<String, Object> details = callbackDetails(ctx.eventId, updatedOrder, updatedBond);
        details.put("failureReason", reason);
        audit.append(bond.lotId(), Actor.SYSTEM,
                activation ? AuditAction.BOND_ACTIVATION_FAILED : AuditAction.BOND_SETTLEMENT_FAILED, details);
        return ctx.settle(payload, updatedOrder, updatedBond, "APPLIED", 200, null, "回调已处理：订单失败");
    }

    private FinanceCallbackResult applySucceeded(CallbackContext ctx, FinanceCallbackPayload payload,
                                                 FinanceOrder order, Bond bond) {
        Transition transition = transitionFor(order.purpose());
        // 订单order.purpose()等于ACTIVATE时, 担保应处于 PENDING
        if (bond.status() != transition.expected()) {
            // 订单与担保状态不一致属于通道/流程异常，写确定失败结果，等待补偿/人工核对而不是无限重试。
            if (finance.finishOrder(order.id(), FinanceOrderStatus.FAILED, ctx.now,
                    payload.externalTradeNo(), "担保状态不一致", ctx.now) != 1) {
                throw new IllegalStateException("回调异常订单状态迁移失败");
            }
            FinanceOrder failedOrder = finance.findOrderByOrderNo(payload.orderNo()).orElseThrow();
            return ctx.settle(payload, failedOrder, bond, "IGNORED", 200, null,
                    "订单与担保状态不一致，回调被忽略");
        }

        int bondRows = order.purpose() == FinanceOrderPurpose.ACTIVATE
                ? finance.activateBond(bond.id(), ctx.now)
                : finance.closeActiveBond(bond.id(), transition.target(), ctx.now,
                        "回调完成" + order.purpose().name());
        if (bondRows != 1) {
            throw new IllegalStateException("回调迁移担保状态失败: bondId=" + bond.id());
        }
        if (finance.finishOrder(order.id(), FinanceOrderStatus.SUCCEEDED, ctx.now,
                payload.externalTradeNo(), null, ctx.now) != 1) {
            throw new IllegalStateException("回调迁移订单状态失败: orderNo=" + order.orderNo());
        }
        Bond updatedBond = finance.findBondById(bond.id()).orElseThrow();
        FinanceOrder updatedOrder = finance.findOrderByOrderNo(payload.orderNo()).orElseThrow();
        audit.append(bond.lotId(), Actor.SYSTEM, transition.auditAction(),
                callbackDetails(ctx.eventId, updatedOrder, updatedBond));
        return ctx.settle(payload, updatedOrder, updatedBond, "APPLIED", 200, null, "回调已处理并生效");
    }

    /**
     * 订单用途对应的担保状态迁移方案：目标状态、期望前置状态和审计动作。
     */
    private Transition transitionFor(FinanceOrderPurpose purpose) {
        return switch (purpose) {
            case ACTIVATE -> new Transition(BondStatus.ACTIVE, BondStatus.PENDING, AuditAction.BID_BOND_ACTIVATED);
            case REFUND, RELEASE -> new Transition(BondStatus.RELEASED, BondStatus.ACTIVE, AuditAction.BOND_RELEASED);
            case FORFEIT -> new Transition(BondStatus.FORFEITED, BondStatus.ACTIVE, AuditAction.BOND_FORFEITED);
        };
    }

    private record Transition(BondStatus target, BondStatus expected, AuditAction auditAction) {
    }

    /**
     * 单次已占位回调的上下文，统一封装事件维度字段与结果落库。
     */
    private final class CallbackContext {

        private final FinanceChannel channel;
        private final String eventId;
        private final Instant now;

        private CallbackContext(FinanceChannel channel, String eventId, Instant now) {
            this.channel = channel;
            this.eventId = eventId;
            this.now = now;
        }

        /** 订单尚未定位时的拒绝：响应体只含错误码和消息。 */
        private FinanceCallbackResult reject(String eventType, String orderNo, int status,
                                             String code, String message) {
            return finish(eventType, orderNo, "REJECTED", status, errorJson(code, message));
        }

        /** 订单已定位时的确定结果（拒绝/忽略/生效）：响应体包含完整订单与担保状态。 */
        private FinanceCallbackResult settle(FinanceCallbackPayload payload, FinanceOrder order, Bond bond,
                                             String outcome, int status, String errorCode, String message) {
            return finish(payload.eventType(), payload.orderNo(), outcome, status,
                    responseJson(eventId, order, bond, outcome, errorCode, message));
        }

        private FinanceCallbackResult finish(String eventType, String orderNo, String outcome,
                                             int status, String body) {
            int updated = finance.finishCallback(channel.name(), eventId, eventType, orderNo, outcome,
                    status, body, now);
            if (updated != 1) {
                throw new IllegalStateException("回调事件结果保存失败: channel=" + channel + ", eventId=" + eventId);
            }
            return new FinanceCallbackResult(status, body, false);
        }
    }

    private Map<String, Object> callbackDetails(String eventId, FinanceOrder order, Bond bond) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("eventId", eventId);
        details.put("orderNo", order.orderNo());
        details.put("bondId", bond.id());
        details.put("bondNo", bond.bondNo());
        details.put("purpose", order.purpose().name());
        details.put("amountCents", order.amountCents());
        if (order.externalTradeNo() != null) {
            details.put("externalTradeNo", order.externalTradeNo());
        }
        details.put("orderStatus", order.status().name());
        details.put("bondStatus", bond.status().name());
        details.put("processedAt", timeSource.now().truncatedTo(ChronoUnit.MILLIS).toString());
        return details;
    }

    private FinanceCallbackResult replayOrConflict(FinanceCallbackEvent existing, String bodyHash) {
        if (!existing.bodySha256().equals(bodyHash)) {
            return simpleError(409, "CALLBACK_EVENT_CONFLICT", "同一回调事件 ID 被用于不同请求原文");
        }
        try {
            JsonNode node = objectMapper.readTree(existing.responseBody());
            if (node instanceof ObjectNode object) {
                object.put("duplicate", true);
                return new FinanceCallbackResult(existing.responseStatus(),
                        objectMapper.writeValueAsString(object), true);
            }
        } catch (Exception ignored) {
            // 已保存的 JSON 异常时仍返回原文，保证同一事件重放结果稳定。
        }
        return new FinanceCallbackResult(existing.responseStatus(), existing.responseBody(), true);
    }

    private String responseJson(String eventId, FinanceOrder order, Bond bond, String outcome,
                                String errorCode, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", eventId);
        body.put("orderNo", order.orderNo());
        // accepted/applied 由 outcome 推导，duplicate 恒为 false（重放时由 replayOrConflict 改为 true）
        body.put("accepted", !"REJECTED".equals(outcome));
        body.put("applied", "APPLIED".equals(outcome));
        body.put("duplicate", false);
        body.put("outcome", outcome);
        body.put("orderStatus", order.status().name());
        body.put("bondStatus", bond.status().name());
        if (errorCode != null) {
            body.put("code", errorCode);
        }
        body.put("message", message);
        return toJson(body);
    }

    private FinanceCallbackResult simpleError(int status, String code, String message) {
        return new FinanceCallbackResult(status, errorJson(code, message), false);
    }

    private String errorJson(String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        return toJson(body);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("回调响应序列化失败", e);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String truncateNullable(String value, int max) {
        return value == null ? null : truncate(value, max);
    }
}
