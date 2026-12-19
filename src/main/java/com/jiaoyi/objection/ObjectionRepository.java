package com.jiaoyi.objection;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.jiaoyi.persistence.entity.ObjectionCaseEntity;
import com.jiaoyi.persistence.mapper.ObjectionCaseMapper;

/** 异议/投诉案件数据访问，状态决定使用期望 OPEN 条件更新。 */
@Repository
public class ObjectionRepository {

    private final ObjectionCaseMapper cases;

    public ObjectionRepository(ObjectionCaseMapper cases) {
        this.cases = cases;
    }

    public long insert(long lotId, long supplierOrgId, long createdBy, ObjectionCaseType type,
                       String title, String content, ObjectionCaseStatus status, Instant now) {
        ObjectionCaseEntity entity = new ObjectionCaseEntity();
        entity.setLotId(lotId);
        entity.setSupplierOrgId(supplierOrgId);
        entity.setCreatedBy(createdBy);
        entity.setCaseType(type.name());
        entity.setTitle(title);
        entity.setContent(content);
        entity.setStatus(status.name());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        cases.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("创建案件后未取得主键");
        }
        return entity.getId();
    }

    public Optional<ObjectionCase> findById(long id) {
        return Optional.ofNullable(cases.selectById(id)).map(ObjectionRepository::toDomain);
    }

    public Optional<ObjectionCase> findByIdForUpdate(long id) {
        return Optional.ofNullable(cases.selectByIdForUpdate(id)).map(ObjectionRepository::toDomain);
    }

    public List<ObjectionCase> findByLot(long lotId) {
        return cases.selectList(new LambdaQueryWrapper<ObjectionCaseEntity>()
                        .eq(ObjectionCaseEntity::getLotId, lotId)
                        .orderByAsc(ObjectionCaseEntity::getId))
                .stream().map(ObjectionRepository::toDomain).toList();
    }

    public List<ObjectionCase> findByLotAndSupplier(long lotId, long supplierOrgId) {
        return cases.selectList(new LambdaQueryWrapper<ObjectionCaseEntity>()
                        .eq(ObjectionCaseEntity::getLotId, lotId)
                        .eq(ObjectionCaseEntity::getSupplierOrgId, supplierOrgId)
                        .orderByAsc(ObjectionCaseEntity::getId))
                .stream().map(ObjectionRepository::toDomain).toList();
    }

    public long countBlocking(long lotId) {
        return cases.countBlocking(lotId);
    }

    public long countUpheld(long lotId) {
        return cases.countUpheld(lotId);
    }

    public int decide(long id, ObjectionCaseStatus decision, String note, long decidedBy, Instant now) {
        return cases.update(null, new LambdaUpdateWrapper<ObjectionCaseEntity>()
                .eq(ObjectionCaseEntity::getId, id)
                .eq(ObjectionCaseEntity::getStatus, ObjectionCaseStatus.OPEN.name())
                .set(ObjectionCaseEntity::getStatus, decision.name())
                .set(ObjectionCaseEntity::getDecisionNote, note)
                .set(ObjectionCaseEntity::getDecidedBy, decidedBy)
                .set(ObjectionCaseEntity::getDecidedAt, now)
                .set(ObjectionCaseEntity::getUpdatedAt, now));
    }

    private static ObjectionCase toDomain(ObjectionCaseEntity entity) {
        return new ObjectionCase(
                entity.getId(),
                entity.getLotId(),
                entity.getSupplierOrgId(),
                entity.getCreatedBy(),
                ObjectionCaseType.valueOf(entity.getCaseType()),
                entity.getTitle(),
                entity.getContent(),
                ObjectionCaseStatus.valueOf(entity.getStatus()),
                entity.getDecisionNote(),
                entity.getDecidedBy(),
                entity.getDecidedAt(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
