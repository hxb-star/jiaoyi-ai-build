package com.jiaoyi.web;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.jiaoyi.auth.CurrentUserService;
import com.jiaoyi.web.ApiDtos.AuditVerifyResponse;

@RestController
@RequestMapping("/api/audit")
public class AuditController {

    private final CurrentUserService currentUser;
    private final LotQueryService queries;

    public AuditController(CurrentUserService currentUser, LotQueryService queries) {
        this.currentUser = currentUser;
        this.queries = queries;
    }

    @GetMapping("/verify")
    @PreAuthorize("hasAnyRole('PURCHASER', 'SUPERVISOR')")
    public AuditVerifyResponse verify() {
        return queries.verifyAudit(currentUser.require());
    }
}
