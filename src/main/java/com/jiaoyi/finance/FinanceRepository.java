package com.jiaoyi.finance;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.jiaoyi.persistence.entity.FinanceBondEntity;
import com.jiaoyi.persistence.entity.FinanceCallbackEntity;
import com.jiaoyi.persistence.entity.FinanceOrderEntity;
import com.jiaoyi.persistence.entity.ReconciliationBatchEntity;
import com.jiaoyi.persistence.mapper.FinanceBondMapper;
import com.jiaoyi.persistence.mapper.FinanceCallbackMapper;
import com.jiaoyi.persistence.mapper.FinanceOrderMapper;
import com.jiaoyi.persistence.mapper.ReconciliationBatchMapper;

/** 担保、订单与回调事件的统一数据访问层；状态变更使用期望状态条件更新。 */
@Repository
public class FinanceRepository {

    private final FinanceBondMapper bonds;
    private final FinanceOrderMapper orders;
    private final FinanceCallbackMapper callbacks;
    private final ReconciliationBatchMapper reconciliationBatches;

    public FinanceRepository(FinanceBondMapper bonds, FinanceOrderMapper orders,
                             FinanceCallbackMapper callbacks,
                             ReconciliationBatchMapper reconciliationBatches) {
        this.bonds = bonds;
        this.orders = orders;
        this.callbacks = callbacks;
        this.reconciliationBatches = reconciliationBatches;
    }

    public long insertBond(String bondNo, long lotId, long supplierOrgId, BondType bondType,
                           long amountCents, BondStatus status, FinanceChannel channel, Instant validUntil,
                           long createdBy, Instant now) {
        FinanceBondEntity entity = new FinanceBondEntity();
        entity.setBondNo(bondNo);
        entity.setLotId(lotId);
        entity.setSupplierOrgId(supplierOrgId);
        entity.setBondType(bondType.name());
        entity.setAmountCents(amountCents);
        entity.setStatus(status.name());
        entity.setChannel(channel.name());
        entity.setValidUntil(validUntil);
        entity.setCreatedBy(createdBy);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        bonds.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("创建担保后未取得主键");
        }
        return entity.getId();
    }

    public long insertOrder(String orderNo, long bondId, FinanceOrderPurpose purpose, FinanceChannel channel,
                            long amountCents, FinanceOrderStatus status, long createdBy, Instant now) {
        FinanceOrderEntity entity = new FinanceOrderEntity();
        entity.setOrderNo(orderNo);
        entity.setBondId(bondId);
        entity.setPurpose(purpose.name());
        entity.setChannel(channel.name());
        entity.setAmountCents(amountCents);
        entity.setStatus(status.name());
        entity.setCreatedBy(createdBy);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        orders.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("创建担保订单后未取得主键");
        }
        return entity.getId();
    }

    public Optional<Bond> findBondById(long id) {
        return Optional.ofNullable(bonds.selectById(id)).map(FinanceRepository::toBond);
    }

    public Optional<Bond> findBondForUpdate(long id) {
        return Optional.ofNullable(bonds.selectByIdForUpdate(id)).map(FinanceRepository::toBond);
    }

    public Optional<Bond> findBondByLotAndSupplier(long lotId, long supplierOrgId) {
        FinanceBondEntity entity = bonds.selectOne(new LambdaQueryWrapper<FinanceBondEntity>()
                .eq(FinanceBondEntity::getLotId, lotId)
                .eq(FinanceBondEntity::getSupplierOrgId, supplierOrgId));
        return Optional.ofNullable(entity).map(FinanceRepository::toBond);
    }

    public Optional<Bond> findBondByLotAndSupplierForUpdate(long lotId, long supplierOrgId) {
        return Optional.ofNullable(bonds.selectByLotAndSupplierForUpdate(lotId, supplierOrgId))
                .map(FinanceRepository::toBond);
    }

    public List<Bond> findBondsByLot(long lotId) {
        return bonds.selectList(new LambdaQueryWrapper<FinanceBondEntity>()
                        .eq(FinanceBondEntity::getLotId, lotId)
                        .orderByAsc(FinanceBondEntity::getSupplierOrgId))
                .stream().map(FinanceRepository::toBond).toList();
    }

    public List<Bond> findBondsByStatus(BondStatus status) {
        return bonds.selectList(new LambdaQueryWrapper<FinanceBondEntity>()
                        .eq(FinanceBondEntity::getStatus, status.name())
                        .orderByAsc(FinanceBondEntity::getId))
                .stream().map(FinanceRepository::toBond).toList();
    }

    public List<FinanceOrder> findOrdersByBond(long bondId) {
        return orders.selectList(new LambdaQueryWrapper<FinanceOrderEntity>()
                        .eq(FinanceOrderEntity::getBondId, bondId)
                        .orderByDesc(FinanceOrderEntity::getId))
                .stream().map(FinanceRepository::toOrder).toList();
    }

    public Optional<FinanceOrder> findOrderByOrderNoForUpdate(String orderNo) {
        return Optional.ofNullable(orders.selectByOrderNoForUpdate(orderNo))
                .map(FinanceRepository::toOrder);
    }

    public Optional<FinanceOrder> findOrderByOrderNo(String orderNo) {
        return Optional.ofNullable(orders.selectOne(new LambdaQueryWrapper<FinanceOrderEntity>()
                        .eq(FinanceOrderEntity::getOrderNo, orderNo)))
                .map(FinanceRepository::toOrder);
    }

    public List<FinanceOrder> findOrdersByChannelCreatedAtOrBefore(FinanceChannel channel, Instant asOf) {
        return orders.selectList(new LambdaQueryWrapper<FinanceOrderEntity>()
                        .eq(FinanceOrderEntity::getChannel, channel.name())
                        .le(FinanceOrderEntity::getCreatedAt, asOf)
                        .orderByAsc(FinanceOrderEntity::getId))
                .stream().map(FinanceRepository::toOrder).toList();
    }

    public List<FinanceOrder> findAllOrders() {
        return orders.selectList(new LambdaQueryWrapper<FinanceOrderEntity>()
                        .orderByAsc(FinanceOrderEntity::getId))
                .stream().map(FinanceRepository::toOrder).toList();
    }

    public boolean hasPendingSettlementOrder(long bondId) {
        Long count = orders.selectCount(new LambdaQueryWrapper<FinanceOrderEntity>()
                .eq(FinanceOrderEntity::getBondId, bondId)
                .eq(FinanceOrderEntity::getStatus, FinanceOrderStatus.PENDING.name())
                .ne(FinanceOrderEntity::getPurpose, FinanceOrderPurpose.ACTIVATE.name()));
        return count != null && count > 0;
    }

    public boolean hasPendingOrderOfPurpose(long bondId, FinanceOrderPurpose purpose) {
        Long count = orders.selectCount(new LambdaQueryWrapper<FinanceOrderEntity>()
                .eq(FinanceOrderEntity::getBondId, bondId)
                .eq(FinanceOrderEntity::getStatus, FinanceOrderStatus.PENDING.name())
                .eq(FinanceOrderEntity::getPurpose, purpose.name()));
        return count != null && count > 0;
    }

    /** 订单 PENDING→终态；只有当前确为 PENDING 才返回 1。 */
    public int finishOrder(long orderId, FinanceOrderStatus target, Instant completedAt,
                           String externalTradeNo, String failureReason, Instant now) {
        return orders.update(null, new LambdaUpdateWrapper<FinanceOrderEntity>()
                .eq(FinanceOrderEntity::getId, orderId)
                .eq(FinanceOrderEntity::getStatus, FinanceOrderStatus.PENDING.name())
                .set(FinanceOrderEntity::getStatus, target.name())
                .set(FinanceOrderEntity::getCompletedAt, completedAt)
                .set(FinanceOrderEntity::getExternalTradeNo, externalTradeNo)
                .set(FinanceOrderEntity::getFailureReason, failureReason)
                .set(FinanceOrderEntity::getUpdatedAt, now));
    }

    public int activateBond(long bondId, Instant now) {
        return bonds.update(null, new LambdaUpdateWrapper<FinanceBondEntity>()
                .eq(FinanceBondEntity::getId, bondId)
                .eq(FinanceBondEntity::getStatus, BondStatus.PENDING.name())
                .set(FinanceBondEntity::getStatus, BondStatus.ACTIVE.name())
                .set(FinanceBondEntity::getActivatedAt, now)
                .set(FinanceBondEntity::getUpdatedAt, now));
    }

    public int failBond(long bondId, Instant now, String reason) {
        return bonds.update(null, new LambdaUpdateWrapper<FinanceBondEntity>()
                .eq(FinanceBondEntity::getId, bondId)
                .eq(FinanceBondEntity::getStatus, BondStatus.PENDING.name())
                .set(FinanceBondEntity::getStatus, BondStatus.FAILED.name())
                .set(FinanceBondEntity::getClosedAt, now)
                .set(FinanceBondEntity::getSettlementReason, reason)
                .set(FinanceBondEntity::getUpdatedAt, now));
    }

    /** 担保 ACTIVE→RELEASED/FORFEITED；只有当前确为 ACTIVE 才返回 1。 */
    public int closeActiveBond(long bondId, BondStatus target, Instant now, String reason) {
        return bonds.update(null, new LambdaUpdateWrapper<FinanceBondEntity>()
                .eq(FinanceBondEntity::getId, bondId)
                .eq(FinanceBondEntity::getStatus, BondStatus.ACTIVE.name())
                .set(FinanceBondEntity::getStatus, target.name())
                .set(FinanceBondEntity::getClosedAt, now)
                .set(FinanceBondEntity::getSettlementReason, reason)
                .set(FinanceBondEntity::getUpdatedAt, now));
    }

    public Optional<FinanceCallbackEvent> findCallback(String channel, String eventId) {
        FinanceCallbackEntity entity = callbacks.selectOne(new LambdaQueryWrapper<FinanceCallbackEntity>()
                .eq(FinanceCallbackEntity::getChannel, channel)
                .eq(FinanceCallbackEntity::getEventId, eventId));
        return Optional.ofNullable(entity).map(FinanceRepository::toCallback);
    }

    /** 抢占事件唯一键，返回 1 表示本事务是该事件首个处理者；唯一键冲突说明已被其他事务抢占，返回 0。 */
    public int claimCallback(String channel, String eventId, String bodySha256, Instant now) {
        try {
            return callbacks.claimEvent(channel, eventId, bodySha256, now);
        } catch (DuplicateKeyException e) {
            // 表上只有 (channel,event_id) 唯一键，冲突即事件已被抢占
            return 0;
        }
    }

    public int finishCallback(String channel, String eventId, String eventType, String orderNo,
                              String outcome, int responseStatus, String responseBody, Instant now) {
        return callbacks.finishEvent(channel, eventId, eventType, orderNo, outcome, responseStatus,
                responseBody, now);
    }

    public long insertReconciliationBatch(String channel, Instant asOf, long createdBy, Instant now,
                                          int totalInternal, int totalExternal, int matchedCount,
                                          int diffCount, String itemsJson) {
        ReconciliationBatchEntity entity = new ReconciliationBatchEntity();
        entity.setChannel(channel);
        entity.setAsOf(asOf);
        entity.setCreatedBy(createdBy);
        entity.setCreatedAt(now);
        entity.setTotalInternal(totalInternal);
        entity.setTotalExternal(totalExternal);
        entity.setMatchedCount(matchedCount);
        entity.setDiffCount(diffCount);
        entity.setItemsJson(itemsJson);
        reconciliationBatches.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("保存对账批次后未取得主键");
        }
        return entity.getId();
    }

    public Optional<ReconciliationBatchRow> findReconciliationBatch(long id) {
        ReconciliationBatchEntity entity = reconciliationBatches.selectById(id);
        if (entity == null) {
            return Optional.empty();
        }
        return Optional.of(new ReconciliationBatchRow(
                entity.getId(),
                entity.getChannel(),
                entity.getAsOf(),
                entity.getCreatedBy(),
                entity.getCreatedAt(),
                entity.getTotalInternal(),
                entity.getTotalExternal(),
                entity.getMatchedCount(),
                entity.getDiffCount(),
                entity.getItemsJson()));
    }

    private static Bond toBond(FinanceBondEntity entity) {
        return new Bond(
                entity.getId(),
                entity.getBondNo(),
                entity.getLotId(),
                entity.getSupplierOrgId(),
                BondType.valueOf(entity.getBondType()),
                entity.getAmountCents(),
                BondStatus.valueOf(entity.getStatus()),
                FinanceChannel.valueOf(entity.getChannel()),
                entity.getValidUntil(),
                entity.getCreatedBy(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getActivatedAt(),
                entity.getClosedAt(),
                entity.getSettlementReason());
    }

    private static FinanceOrder toOrder(FinanceOrderEntity entity) {
        return new FinanceOrder(
                entity.getId(),
                entity.getOrderNo(),
                entity.getBondId(),
                FinanceOrderPurpose.valueOf(entity.getPurpose()),
                FinanceChannel.valueOf(entity.getChannel()),
                entity.getAmountCents(),
                FinanceOrderStatus.valueOf(entity.getStatus()),
                entity.getCreatedBy(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getCompletedAt(),
                entity.getExternalTradeNo(),
                entity.getFailureReason());
    }

    private static FinanceCallbackEvent toCallback(FinanceCallbackEntity entity) {
        return new FinanceCallbackEvent(
                entity.getId(),
                entity.getChannel(),
                entity.getEventId(),
                entity.getBodySha256(),
                entity.getEventType(),
                entity.getOrderNo(),
                entity.getOutcome(),
                entity.getResponseStatus(),
                entity.getResponseBody(),
                entity.getProcessedAt());
    }
}
