package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 已验签担保回调事件表（finance_callback）实体。 */
@TableName("finance_callback")
public class FinanceCallbackEntity {

    /** 回调事件记录主键（自增）。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 回调来源通道编码：PAY 或 BANK。 */
    private String channel;
    /** 外部通道提供的事件唯一标识，与 channel 组合唯一。 */
    private String eventId;
    /** 回调原始请求体的 SHA-256 摘要，用于校验重放原文是否一致。 */
    private String bodySha256;
    /** 回调事件类型编码；报文无效时可为 null。 */
    private String eventType;
    /** 回调关联的担保订单编号；报文无效时可为 null。 */
    private String orderNo;
    /** 处理结果摘要编码：APPLIED、IGNORED 或 REJECTED。 */
    private String outcome;
    /** 首次处理时返回给通道的 HTTP 状态码。 */
    private Integer responseStatus;
    /** 首次处理时保存的响应体，用于原文一致重放。 */
    private String responseBody;
    /** 回调处理完成时间（UTC）。 */
    private Instant processedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getChannel() {
        return channel;
    }

    public void setChannel(String channel) {
        this.channel = channel;
    }

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public String getBodySha256() {
        return bodySha256;
    }

    public void setBodySha256(String bodySha256) {
        this.bodySha256 = bodySha256;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public void setOrderNo(String orderNo) {
        this.orderNo = orderNo;
    }

    public String getOutcome() {
        return outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
    }

    public Integer getResponseStatus() {
        return responseStatus;
    }

    public void setResponseStatus(Integer responseStatus) {
        this.responseStatus = responseStatus;
    }

    public String getResponseBody() {
        return responseBody;
    }

    public void setResponseBody(String responseBody) {
        this.responseBody = responseBody;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

    public void setProcessedAt(Instant processedAt) {
        this.processedAt = processedAt;
    }
}
