package com.jiaoyi.auth;

/**
 * 系统用户账号领域对象，用于登录认证及用户信息展示。
 *
 * @param id 用户账号主键
 * @param username 登录用户名（唯一）
 * @param passwordHash 密码哈希，不保存明文密码
 * @param displayName 用户显示名称
 * @param role 用户角色
 * @param orgId 所属组织 ID
 * @param enabled 账号是否启用
 */
public record UserAccount(
        long id,
        String username,
        String passwordHash,
        String displayName,
        Role role,
        long orgId,
        boolean enabled) {
}
