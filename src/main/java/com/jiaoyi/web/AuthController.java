package com.jiaoyi.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.jiaoyi.auth.CurrentUserService;
import com.jiaoyi.web.ApiDtos.MeResponse;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final CurrentUserService currentUser;
    private final LotQueryService queries;

    public AuthController(CurrentUserService currentUser, LotQueryService queries) {
        this.currentUser = currentUser;
        this.queries = queries;
    }

    @GetMapping("/me")
    public MeResponse me() {
        return queries.me(currentUser.require());
    }
}
