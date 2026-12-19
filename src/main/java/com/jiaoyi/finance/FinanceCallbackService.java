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
        if (Math.abs(now.getEpochSecond() - timestampSeconds) > windowSeconds) {
            return simpleError(400, "CALLBACK_TIMESTAMP_INVALID", "回调时间戳已超出允许时间窗");
        }
        if (finance.claimCallback(channel.name(), eventId, bodyHash, now) == 0) {
            FinanceCallbackEvent concurrent = finance.findCallback(channel.name(), eventId)
                    .orElseThrow(() -> new IllegalStateException("回调事件占用后不可读"));
            return replayOrConflict(concurrent, bodyHash);
        }

        FinanceCallbackPayload payload;
        try {
            payload = objectMapper.readValue(rawBody, FinanceCallbackPayload.class);
        } catch (Exception e) {
            return finish(channel, eventId, null, null, "REJECTED", 400,
                    errorJson("CALLBACK_BODY_INVALID", "回调请求体格式不正确"), now);
        }
        if (isBlank(payload.orderNo()) || isBlank(payload.eventType())) {
            return finish(channel, eventId, truncateNullable(payload.eventType(), 32),
                    truncateNullable(payload.orderNo(), 40), "REJECTED", 400,
                    errorJson("CALLBACK_BODY_INVALID", "回调订单号与事件类型不能为空"), now);
        }
        if (payload.orderNo().length() > 40 || payload.eventType().length() > 32
                || (payload.externalTradeNo() != null && payload.externalTradeNo().length() > 80)) {
            // 先校验列宽，避免 MySQL 严格模式抛错回滚，或 INSERT IGNORE 静默截断事件 ID 造成幂等失效。
            return finish(channel, eventId, truncate(payload.eventType(), 32),
                    truncate(payload.orderNo(), 40), "REJECTED", 400,
                    errorJson("CALLBACK_FIELD_TOO_LONG", "回调字段超过协议长度限制"), now);
        }
        Optional<FinanceOrder> snapshot = finance.findOrderByOrderNo(payload.orderNo());
        if (snapshot.isEmpty()) {
            return finish(channel, eventId, payload.eventType(), payload.orderNo(), "REJECTED", 404,
                    errorJson("ORDER_NOT_FOUND", "回调对应的担保订单不存在"), now);
        }

        // 先锁担保、再锁订单；结算创建订单时也先锁担保，避免相反锁顺序形成死锁。
        Optional<Bond> bondOpt = finance.findBondForUpdate(snapshot.get().bondId());
        Optional<FinanceOrder> orderOpt = finance.findOrderByOrderNoForUpdate(payload.orderNo());
        if (bondOpt.isEmpty() || orderOpt.isEmpty()) {
            return finish(channel, eventId, payload.eventType(), payload.orderNo(), "REJECTED", 404,
                    errorJson("ORDER_NOT_FOUND", "回调对应的担保订单不存在"), now);
        }
        Bond bond = bondOpt.get();
        FinanceOrder order = orderOpt.get();

        if (order.channel() != channel) {
            return finish(channel, eventId, payload.eventType(), payload.orderNo(), "REJECTED", 400,
                    responseJson(eventId, order, bond, false, false, false, "REJECTED",
                            "CALLBACK_CHANNEL_MISMATCH", "回调渠道与订单渠道不一致"), now);
        }
        if (payload.amountCents() == null || payload.amountCents() != order.amountCents()) {
            return finish(channel, eventId, payload.eventType(), payload.orderNo(), "REJECTED", 400,
                    responseJson(eventId, order, bond, false, false, false, "REJECTED",
                            "CALLBACK_AMOUNT_MISMATCH", "回调金额与订单金额不一致"), now);
        }
        if (!"ORDER_SUCCEEDED".equals(payload.eventType()) && !"ORDER_FAILED".equals(payload.eventType())) {
            return finish(channel, eventId, payload.eventType(), payload.orderNo(), "REJECTED", 400,
                    responseJson(eventId, order, bond, false, false, false, "REJECTED",
                            "CALLBACK_EVENT_TYPE_INVALID", "未知的回调事件类型"), now);
        }
        if (order.status() != FinanceOrderStatus.PENDING) {
            return finish(channel, eventId, payload.eventType(), payload.orderNo(), "IGNORED", 200,
                    responseJson(eventId, order, bond, true, false, false, "IGNORED", null,
                            "订单已终态，回调被忽略"), now);
        }

        if ("ORDER_FAILED".equals(payload.eventType())) {
            String reason = isBlank(payload.failureReason()) ? "渠道返回失败" : truncate(payload.failureReason(), 255);
            boolean activation = order.purpose() == FinanceOrderPurpose.ACTIVATE;
            if (activation && bond.status() == BondStatus.PENDING) {
                finance.failBond(bond.id(), now, reason);
            }
            if (finance.finishOrder(order.id(), FinanceOrderStatus.FAILED, now,
                    payload.externalTradeNo(), reason, now) != 1) {
                throw new IllegalStateException("回调失败迁移订单状态异常");
            }
            Bond updatedBond = finance.findBondById(bond.id()).orElseThrow();
            FinanceOrder updatedOrder = finance.findOrderByOrderNo(payload.orderNo()).orElseThrow();
            Map<String, Object> details = callbackDetails(eventId, updatedOrder, updatedBond);
            details.put("failureReason", reason);
            audit.append(bond.lotId(), Actor.SYSTEM,
                    activation ? "BOND_ACTIVATION_FAILED" : "BOND_SETTLEMENT_FAILED", details);
            return finish(channel, eventId, payload.eventType(), payload.orderNo(), "APPLIED", 200,
                    responseJson(eventId, updatedOrder, updatedBond, true, true, false, "APPLIED",
                            null, "回调已处理：订单失败"), now);
        }

        BondStatus target = switch (order.purpose()) {
            case ACTIVATE -> BondStatus.ACTIVE;
            case REFUND, RELEASE -> BondStatus.RELEASED;
            case FORFEIT -> BondStatus.FORFEITED;
        };
        BondStatus expected = order.purpose() == FinanceOrderPurpose.ACTIVATE
                ? BondStatus.PENDING : BondStatus.ACTIVE;
        if (bond.status() != expected) {
            // 订单与担保状态不一致属于通道/流程异常，写确定失败结果，等待补偿/人工核对而不是无限重试。
            if (finance.finishOrder(order.id(), FinanceOrderStatus.FAILED, now,
                    payload.externalTradeNo(), "担保状态不一致", now) != 1) {
                throw new IllegalStateException("回调异常订单状态迁移失败");
            }
            FinanceOrder failedOrder = finance.findOrderByOrderNo(payload.orderNo()).orElseThrow();
            return finish(channel, eventId, payload.eventType(), payload.orderNo(), "IGNORED", 200,
                    responseJson(eventId, failedOrder, bond, true, false, false, "IGNORED", null,
                            "订单与担保状态不一致，回调被忽略"), now);
        }

        int bondRows = order.purpose() == FinanceOrderPurpose.ACTIVATE
                ? finance.activateBond(bond.id(), now)
                : finance.closeActiveBond(bond.id(), target, now, "回调完成" + order.purpose().name());
        if (bondRows != 1) {
            throw new IllegalStateException("回调迁移担保状态失败: bondId=" + bond.id());
        }
        if (finance.finishOrder(order.id(), FinanceOrderStatus.SUCCEEDED, now,
                payload.externalTradeNo(), null, now) != 1) {
            throw new IllegalStateException("回调迁移订单状态失败: orderNo=" + order.orderNo());
        }
        Bond updatedBond = finance.findBondById(bond.id()).orElseThrow();
        FinanceOrder updatedOrder = finance.findOrderByOrderNo(payload.orderNo()).orElseThrow();
        String action = switch (order.purpose()) {
            case ACTIVATE -> "BID_BOND_ACTIVATED";
            case REFUND, RELEASE -> "BOND_RELEASED";
            case FORFEIT -> "BOND_FORFEITED";
        };
        audit.append(bond.lotId(), Actor.SYSTEM, action, callbackDetails(eventId, updatedOrder, updatedBond));
        return finish(channel, eventId, payload.eventType(), payload.orderNo(), "APPLIED", 200,
                responseJson(eventId, updatedOrder, updatedBond, true, true, false, "APPLIED",
                        null, "回调已处理并生效"), now);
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

    private FinanceCallbackResult finish(FinanceChannel channel, String eventId, String eventType,
                                         String orderNo, String outcome, int status, String body, Instant now) {
        int updated = finance.finishCallback(channel.name(), eventId, eventType, orderNo, outcome,
                status, body, now);
        if (updated != 1) {
            throw new IllegalStateException("回调事件结果保存失败: channel=" + channel + ", eventId=" + eventId);
        }
        return new FinanceCallbackResult(status, body, false);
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

    private String responseJson(String eventId, FinanceOrder order, Bond bond, boolean accepted,
                                boolean applied, boolean duplicate, String outcome, String errorCode,
                                String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", eventId);
        body.put("orderNo", order.orderNo());
        body.put("accepted", accepted);
        body.put("applied", applied);
        body.put("duplicate", duplicate);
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
