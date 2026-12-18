package com.jiaoyi.auth;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import com.jiaoyi.common.ApiException;

@Service
public class CurrentUserService {

    private final UserRepository users;

    public CurrentUserService(UserRepository users) {
        this.users = users;
    }

    public CurrentUser require() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {
            throw ApiException.unauthorized("请先登录");
        }
        UserAccount account = users.findByUsername(authentication.getName())
                .filter(UserAccount::enabled)
                .orElseThrow(() -> ApiException.unauthorized("账号不存在或已停用"));
        return new CurrentUser(account.id(), account.username(), account.displayName(),
                account.role(), account.orgId());
    }
}
