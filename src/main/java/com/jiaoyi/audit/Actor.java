package com.jiaoyi.audit;

import com.jiaoyi.auth.CurrentUser;

/**
 * 审计操作主体，表示触发业务动作的用户；系统自动操作使用 {@link #SYSTEM}。
 *
 * @param id 操作人用户 ID；系统自动操作时为 null
 * @param username 操作人用户名；系统自动操作为 SYSTEM
 */
public record Actor(Long id, String username) {

    /** 系统自动操作主体，无对应用户 ID。 */
    public static final Actor SYSTEM = new Actor(null, "SYSTEM");

    public static Actor of(CurrentUser user) {
        return new Actor(user.id(), user.username());
    }
}
