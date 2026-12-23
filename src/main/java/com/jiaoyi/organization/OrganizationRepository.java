package com.jiaoyi.organization;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jiaoyi.cache.RedisJsonCache;
import com.jiaoyi.persistence.entity.OrganizationEntity;
import com.jiaoyi.persistence.mapper.OrganizationMapper;

@Repository
public class OrganizationRepository {

    private static final String NAME_CACHE_PREFIX = "jiaoyi:cache:org:name:";

    private final OrganizationMapper organizations;
    private final RedisJsonCache cache;
    private final Duration nameCacheTtl;

    public OrganizationRepository(OrganizationMapper organizations, RedisJsonCache cache,
                                  @Value("${app.cache.organization-ttl-seconds:1800}") long nameCacheTtlSeconds) {
        this.organizations = organizations;
        this.cache = cache;
        this.nameCacheTtl = Duration.ofSeconds(nameCacheTtlSeconds);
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

    /**
     * 查询组织名称；组织名称读多写少且当前没有更新接口，使用短 TTL 缓存降低列表/详情页的重复查库。
     */
    public String nameOf(long id) {
        String key = NAME_CACHE_PREFIX + id;
        Optional<String> cached = cache.get(key, String.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        String name = findById(id).map(Organization::name).orElse("未知组织#" + id);
        cache.put(key, name, nameCacheTtl);
        return name;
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
