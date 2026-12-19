package com.jiaoyi.project;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.jiaoyi.persistence.entity.TenderProjectEntity;
import com.jiaoyi.persistence.mapper.TenderProjectMapper;

@Repository
public class ProjectRepository {

    private final TenderProjectMapper projects;

    public ProjectRepository(TenderProjectMapper projects) {
        this.projects = projects;
    }

    public long insert(String projectNo, String regionCode, String name, String description,
                       long purchaserOrgId, long createdBy, Instant now) {
        TenderProjectEntity entity = new TenderProjectEntity();
        entity.setProjectNo(projectNo);
        entity.setRegionCode(regionCode);
        entity.setName(name);
        entity.setDescription(description);
        entity.setPurchaserOrgId(purchaserOrgId);
        entity.setCreatedBy(createdBy);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        projects.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("创建项目后未取得主键");
        }
        return entity.getId();
    }

    public Optional<TenderProject> findById(long id) {
        return Optional.ofNullable(projects.selectById(id)).map(ProjectRepository::toDomain);
    }

    public List<TenderProject> findAll() {
        return projects.selectList(new LambdaQueryWrapper<TenderProjectEntity>()
                        .orderByDesc(TenderProjectEntity::getId))
                .stream().map(ProjectRepository::toDomain).toList();
    }

    public int updateDraft(long id, String name, String description, Instant now) {
        return projects.update(null, new LambdaUpdateWrapper<TenderProjectEntity>()
                .eq(TenderProjectEntity::getId, id)
                .set(TenderProjectEntity::getName, name)
                .set(TenderProjectEntity::getDescription, description)
                .set(TenderProjectEntity::getUpdatedAt, now));
    }

    private static TenderProject toDomain(TenderProjectEntity entity) {
        return new TenderProject(
                entity.getId(),
                entity.getProjectNo(),
                entity.getRegionCode(),
                entity.getName(),
                entity.getDescription(),
                entity.getPurchaserOrgId(),
                entity.getCreatedBy(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
