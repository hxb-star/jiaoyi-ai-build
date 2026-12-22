package com.jiaoyi.persistence.entity;

import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 投标担保表（finance_bond）实体。 */
@TableName("finance_bond")
public class FinanceBondEntity {

    /** 担保记录主键（自增） */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 担保编号（业务单号，以 BD- 开头） */
    private String bondNo;
    /** 标段 ID */
    private Long lotId;
    /** 供应商组织 ID（同一标段同一供应商仅允许一笔担保） */
    private Long supplierOrgId;
    /** 担保类型，对应 BondType：CASH 现金保证金 / GUARANTEE 银行保函 */
    private String bondType;
    /** 担保金额，单位：分 */
    private Long amountCents;
    /** 担保状态，对应 BondStatus：PENDING / ACTIVE / RELEASED / FORFEITED / FAILED */
    private String status;
    /** 外部通道，对应 FinanceChannel：现金走 PAY，保函走 BANK */
    private String channel;
    /** 保函有效期（仅银行保函有值，可为空） */
    private Instant validUntil;
    /** 创建人（申请担保的供应商用户）ID */
    private Long createdBy;
    /** 创建时间 */
    private Instant createdAt;
    /** 最后更新时间 */
    private Instant updatedAt;
    /** 激活（生效）时间，可为空 */
    private Instant activatedAt;
    /** 关闭时间：担保失败、解除或没收时写入，可为空 */
    private Instant closedAt;
    /** 结算/关闭原因：担保失败、解除或没收时的说明，可为空 */
    private String settlementReason;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getBondNo() {
        return bondNo;
    }

    public void setBondNo(String bondNo) {
        this.bondNo = bondNo;
    }

    public Long getLotId() {
        return lotId;
    }

    public void setLotId(Long lotId) {
        this.lotId = lotId;
    }

    public Long getSupplierOrgId() {
        return supplierOrgId;
    }

    public void setSupplierOrgId(Long supplierOrgId) {
        this.supplierOrgId = supplierOrgId;
    }

    public String getBondType() {
        return bondType;
    }

    public void setBondType(String bondType) {
        this.bondType = bondType;
    }

    public Long getAmountCents() {
        return amountCents;
    }

    public void setAmountCents(Long amountCents) {
        this.amountCents = amountCents;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getChannel() {
        return channel;
    }

    public void setChannel(String channel) {
        this.channel = channel;
    }

    public Instant getValidUntil() {
        return validUntil;
    }

    public void setValidUntil(Instant validUntil) {
        this.validUntil = validUntil;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Instant getActivatedAt() {
        return activatedAt;
    }

    public void setActivatedAt(Instant activatedAt) {
        this.activatedAt = activatedAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(Instant closedAt) {
        this.closedAt = closedAt;
    }

    public String getSettlementReason() {
        return settlementReason;
    }

    public void setSettlementReason(String settlementReason) {
        this.settlementReason = settlementReason;
    }
}
