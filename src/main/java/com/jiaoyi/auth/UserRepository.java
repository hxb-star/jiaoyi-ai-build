package com.jiaoyi.auth;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jiaoyi.persistence.entity.UserEntity;
import com.jiaoyi.persistence.mapper.UserMapper;

@Repository
public class UserRepository {

    private final UserMapper users;

    public UserRepository(UserMapper users) {
        this.users = users;
    }

    public Optional<UserAccount> findByUsername(String username) {
        UserEntity entity = users.selectOne(
                new LambdaQueryWrapper<UserEntity>().eq(UserEntity::getUsername, username));
        return Optional.ofNullable(entity).map(UserRepository::toDomain);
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
