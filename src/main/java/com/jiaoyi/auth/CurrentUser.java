package com.jiaoyi.auth;

/**
 * 当前已认证用户的领域对象，用于权限校验与业务操作归属。
 *
 * @param id 用户 ID
 * @param username 登录用户名
 * @param displayName 用户显示名称
 * @param role 用户角色
 * @param orgId 所属组织 ID
 */
public record CurrentUser(
        long id,
        String username,
        String displayName,
        Role role,
        long orgId) {
}
