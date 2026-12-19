package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 开标记录表（bid_opening）实体。
 * 开标时为每个密封投标保存解密结果与报价，每个（标段，投标）唯一一条。
 */
@TableName("bid_opening")
public class BidOpeningEntity {

    /** 自增主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 标段 ID。 */
    private Long lotId;
    /** 投标记录 ID。 */
    private Long bidId;
    /** 参与开标的投标版本号。 */
    private Integer revisionNo;
    /** 供应商组织 ID。 */
    private Long supplierOrgId;
    /** 开标结果：DECRYPTED（成功解密）或 INVALID（解密或校验失败）。 */
    private String outcome;
    /** 解密后的投标报价（分），失败时为空。 */
    private Long priceCents;
    /** 解密并校验后的投标正文 JSON，失败时为空。 */
    private String payloadJson;
    /** 开标失败原因，成功时为空。 */
    private String reason;
    /** 开标时间（UTC）。 */
    private Instant openedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getLotId() {
        return lotId;
    }

    public void setLotId(Long lotId) {
        this.lotId = lotId;
    }

    public Long getBidId() {
        return bidId;
    }

    public void setBidId(Long bidId) {
        this.bidId = bidId;
    }

    public Integer getRevisionNo() {
        return revisionNo;
    }

    public void setRevisionNo(Integer revisionNo) {
        this.revisionNo = revisionNo;
    }

    public Long getSupplierOrgId() {
        return supplierOrgId;
    }

    public void setSupplierOrgId(Long supplierOrgId) {
        this.supplierOrgId = supplierOrgId;
    }

    public String getOutcome() {
        return outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
    }

    public Long getPriceCents() {
        return priceCents;
    }

    public void setPriceCents(Long priceCents) {
        this.priceCents = priceCents;
    }

    public String getPayloadJson() {
        return payloadJson;
    }

    public void setPayloadJson(String payloadJson) {
        this.payloadJson = payloadJson;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Instant getOpenedAt() {
        return openedAt;
    }

    public void setOpenedAt(Instant openedAt) {
        this.openedAt = openedAt;
    }
}
