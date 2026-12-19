package com.jiaoyi.organization;

import java.time.Instant;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jiaoyi.persistence.entity.OrganizationEntity;
import com.jiaoyi.persistence.mapper.OrganizationMapper;

@Repository
public class OrganizationRepository {

    private final OrganizationMapper organizations;

    public OrganizationRepository(OrganizationMapper organizations) {
        this.organizations = organizations;
    }

    public Optional<Organization> findById(long id) {
        return Optional.ofNullable(organizations.selectById(id)).map(OrganizationRepository::toDomain);
    }

    public Optional<Organization> findByCreditCode(String creditCode) {
        OrganizationEntity entity = organizations.selectOne(
                new LambdaQueryWrapper<OrganizationEntity>().eq(OrganizationEntity::getCreditCode, creditCode));
        return Optional.ofNullable(entity).map(OrganizationRepository::toDomain);
    }

    /** 新增组织并返回数据库生成的主键。 */
    public long insert(String regionCode, String name, String orgType, String creditCode, boolean enabled,
                       Instant createdAt) {
        OrganizationEntity entity = new OrganizationEntity();
        entity.setRegionCode(regionCode);
        entity.setName(name);
        entity.setOrgType(orgType);
        entity.setCreditCode(creditCode);
        entity.setEnabled(enabled);
        entity.setCreatedAt(createdAt);
        organizations.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("创建组织后未取得主键");
        }
        return entity.getId();
    }

    public String nameOf(long id) {
        return findById(id).map(Organization::name).orElse("未知组织#" + id);
    }

    private static Organization toDomain(OrganizationEntity entity) {
        return new Organization(
                entity.getId(),
                entity.getRegionCode(),
                entity.getName(),
                entity.getOrgType(),
                entity.getCreditCode(),
                Boolean.TRUE.equals(entity.getEnabled()));
    }
}
