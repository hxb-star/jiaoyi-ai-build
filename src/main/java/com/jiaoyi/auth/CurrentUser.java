package com.jiaoyi.auth;

public record CurrentUser(
        long id,
        String username,
        String displayName,
        Role role,
        long orgId) {
}
