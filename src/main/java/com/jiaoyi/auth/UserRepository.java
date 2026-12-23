package com.jiaoyi.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jiaoyi.cache.RedisJsonCache;
import com.jiaoyi.persistence.entity.UserEntity;
import com.jiaoyi.persistence.mapper.UserMapper;

@Repository
public class UserRepository {

    private static final String USERNAME_CACHE_PREFIX = "jiaoyi:cache:user:username:";

    private final UserMapper users;
    private final RedisJsonCache cache;
    private final Duration usernameCacheTtl;

    public UserRepository(UserMapper users, RedisJsonCache cache,
                          @Value("${app.cache.user-ttl-seconds:30}") long usernameCacheTtlSeconds) {
        this.users = users;
        this.cache = cache;
        this.usernameCacheTtl = Duration.ofSeconds(usernameCacheTtlSeconds);
    }

    /**
     * 按用户名查询账号；HTTP Basic 鉴权与 CurrentUserService 每次请求都会调用，
     * 使用短 TTL 缓存减少重复查库，账号禁用/改密最多延迟一个 TTL 生效。
     */
    public Optional<UserAccount> findByUsername(String username) {
        String key = USERNAME_CACHE_PREFIX + username;
        Optional<UserAccount> cached = cache.get(key, UserAccount.class);
        if (cached.isPresent()) {
            return cached;
        }
        UserEntity entity = users.selectOne(
                new LambdaQueryWrapper<UserEntity>().eq(UserEntity::getUsername, username));
        Optional<UserAccount> found = Optional.ofNullable(entity).map(UserRepository::toDomain);
        found.ifPresent(account -> cache.put(key, account, usernameCacheTtl));
        return found;
    }

    public Optional<UserAccount> findById(long id) {
        return Optional.ofNullable(users.selectById(id)).map(UserRepository::toDomain);
    }

    /** 按角色查询启用账号，供采购人选择专家面板；按用户名稳定排序。 */
    public List<UserAccount> findEnabledByRole(Role role) {
        return users.selectList(new LambdaQueryWrapper<UserEntity>()
                        .eq(UserEntity::getRole, role.name())
                        .eq(UserEntity::getEnabled, true)
                        .orderByAsc(UserEntity::getUsername))
                .stream().map(UserRepository::toDomain).toList();
    }

    /** 新增账号并返回数据库生成的主键。 */
    public long insert(String username, String passwordHash, String displayName, Role role, long orgId,
                       boolean enabled, Instant createdAt) {
        UserEntity entity = new UserEntity();
        entity.setUsername(username);
        entity.setPasswordHash(passwordHash);
        entity.setDisplayName(displayName);
        entity.setRole(role.name());
        entity.setOrgId(orgId);
        entity.setEnabled(enabled);
        entity.setCreatedAt(createdAt);
        users.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("创建账号后未取得主键");
        }
        cache.evict(USERNAME_CACHE_PREFIX + username);
        return entity.getId();
    }

    private static UserAccount toDomain(UserEntity entity) {
        return new UserAccount(
                entity.getId(),
                entity.getUsername(),
                entity.getPasswordHash(),
                entity.getDisplayName(),
                Role.valueOf(entity.getRole()),
                entity.getOrgId(),
                Boolean.TRUE.equals(entity.getEnabled()));
    }
}
