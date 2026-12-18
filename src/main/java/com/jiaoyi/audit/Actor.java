package com.jiaoyi.audit;

import com.jiaoyi.auth.CurrentUser;

public record Actor(Long id, String username) {

    public static final Actor SYSTEM = new Actor(null, "SYSTEM");

    public static Actor of(CurrentUser user) {
        return new Actor(user.id(), user.username());
    }
}
