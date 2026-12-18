package com.jiaoyi.organization;

public record Organization(
        long id,
        String regionCode,
        String name,
        String orgType,
        String creditCode,
        boolean enabled) {
}
