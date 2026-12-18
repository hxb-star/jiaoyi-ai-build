package com.jiaoyi.auth;

public record UserAccount(
        long id,
        String username,
        String passwordHash,
        String displayName,
        Role role,
        long orgId,
        boolean enabled) {
}
