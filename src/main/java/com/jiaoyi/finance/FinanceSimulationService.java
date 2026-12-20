package com.jiaoyi.finance;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.Role;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.common.TimeSource;

/**
 * 本地模拟担保通道成功回调：金额、渠道与订单号只取数据库订单，
 * 按真实渠道的签名规范生成 ORDER_SUCCEEDED 报文，再交给现有回调入口验签处理。
 * 该能力不等同于真实收款确认，所有环境可用是明确的演示取舍。
 */
@Service
public class FinanceSimulationService {

    private final FinanceRepository finance;
    private final TimeSource timeSource;
    private final ObjectMapper objectMapper;
    private final FinanceCallbackSender sender;
    private final String secret;

    public FinanceSimulationService(FinanceRepository finance, TimeSource timeSource, ObjectMapper objectMapper,
                                    FinanceCallbackSender sender,
                                    @Value("${app.finance.callback-secret:local-demo-finance-secret}") String secret) {
        this.finance = finance;
        this.timeSource = timeSource;
        this.objectMapper = objectMapper;
        this.sender = sender;
        this.secret = secret;
    }

    /**
     * 为订单所属供应商模拟一次“渠道成功”回调；不在此方法开启事务，回发请求的回调在独立事务中落库。
     *
     * @param orderNo 担保订单编号
     * @param actor 当前登录用户，仅订单所属组织的供应商可以调用
     * @return 现有回调接口返回的状态码与响应体
     */
    public FinanceCallbackResult simulateActivationSuccess(String orderNo, CurrentUser actor) {
        FinanceOrder order = finance.findOrderByOrderNo(orderNo)
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "担保订单不存在"));
        Bond bond = finance.findBondById(order.bondId())
                .orElseThrow(() -> new IllegalStateException("担保订单对应的担保不存在: bondId=" + order.bondId()));
        if (actor == null || actor.role() != Role.SUPPLIER) {
            throw ApiException.forbidden("ROLE_FORBIDDEN", "只有供应商可以模拟担保成功回调");
        }
        if (bond.supplierOrgId() != actor.orgId()) {
            throw ApiException.forbidden("ORDER_FORBIDDEN", "只能模拟本组织担保订单的成功回调");
        }
        if (order.purpose() != FinanceOrderPurpose.ACTIVATE) {
            throw ApiException.conflict("ORDER_NOT_ACTIVATABLE", "只有待激活的担保订单可以模拟成功回调");
        }

        Instant now = timeSource.now().truncatedTo(ChronoUnit.MILLIS);
        UUID uuid = UUID.randomUUID();
        String eventId = "sim-" + uuid;
        String externalTradeNo = "SIM-" + uuid.toString().replace("-", "")
                .substring(0, 24).toUpperCase(Locale.ROOT);
        String timestamp = Long.toString(now.getEpochSecond());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", "ORDER_SUCCEEDED");
        payload.put("orderNo", order.orderNo());
        payload.put("amountCents", order.amountCents());
        payload.put("externalTradeNo", externalTradeNo);
        payload.put("occurredAt", now.toString());
        String rawBody;
        try {
            rawBody = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("模拟回调报文序列化失败", e);
        }
        String channel = order.channel().name();
        String signature = FinanceSignature.sign(secret, timestamp, channel, eventId, rawBody);
        return sender.send(channel, eventId, timestamp, signature, rawBody);
    }
}
