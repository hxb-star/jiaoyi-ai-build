package com.jiaoyi.web;

import java.time.Instant;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.CurrentUserService;
import com.jiaoyi.lifecycle.LotActionService;
import com.jiaoyi.objection.ObjectionCase;
import com.jiaoyi.objection.ObjectionService;
import com.jiaoyi.organization.OrganizationRepository;
import com.jiaoyi.web.ApiDtos.LotDetailResponse;

/** 公示期异议/投诉提交、处理与成立后的终止采购入口。 */
@RestController
@RequestMapping("/api")
public class ObjectionController {

    private final ObjectionService objections;
    private final LotActionService actionService;
    private final CurrentUserService currentUser;
    private final LotQueryService queries;
    private final OrganizationRepository organizations;

    public ObjectionController(ObjectionService objections, LotActionService actionService,
                               CurrentUserService currentUser, LotQueryService queries,
                               OrganizationRepository organizations) {
        this.objections = objections;
        this.actionService = actionService;
        this.currentUser = currentUser;
        this.queries = queries;
        this.organizations = organizations;
    }

    @PostMapping("/lots/{lotId}/objections")
    @ResponseStatus(HttpStatus.CREATED)
    public ObjectionView file(@PathVariable long lotId, @RequestBody ObjectionFileRequest request) {
        ObjectionCase filed = objections.file(lotId, currentUser.require(), request.caseType(),
                request.title(), request.content());
        return view(filed);
    }

    @GetMapping("/lots/{lotId}/objections")
    public List<ObjectionView> list(@PathVariable long lotId) {
        return objections.list(lotId, currentUser.require()).stream().map(this::view).toList();
    }

    @PostMapping("/objections/{caseId}/decision")
    public ObjectionView decide(@PathVariable long caseId, @RequestBody ObjectionDecisionRequest request) {
        return view(objections.decide(caseId, currentUser.require(), request.decision(), request.note()));
    }

    @PostMapping("/lots/{lotId}/terminate")
    public LotDetailResponse terminate(@PathVariable long lotId, @RequestBody TerminateRequest request) {
        CurrentUser me = currentUser.require();
        actionService.terminate(lotId, me, request.reason());
        return queries.detail(lotId, me);
    }

    private ObjectionView view(ObjectionCase c) {
        return new ObjectionView(c.id(), c.lotId(), c.supplierOrgId(),
                organizations.nameOf(c.supplierOrgId()), c.caseType().name(), c.title(), c.content(),
                c.status().name(), c.decisionNote(), c.decidedBy(), c.decidedAt(), c.createdAt(),
                c.updatedAt());
    }

    public record ObjectionFileRequest(String caseType, String title, String content) {
    }

    public record ObjectionDecisionRequest(String decision, String note) {
    }

    public record TerminateRequest(String reason) {
    }

    public record ObjectionView(
            long id, long lotId, long supplierOrgId, String supplierName, String caseType,
            String title, String content, String status, String decisionNote, Long decidedBy,
            Instant decidedAt, Instant createdAt, Instant updatedAt) {
    }
}
