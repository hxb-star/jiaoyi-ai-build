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

    /**
     * 提交异议或投诉的请求体。
     *
     * @param caseType 案件类型编码：OBJECTION（异议）或 COMPLAINT（投诉）
     * @param title 案件标题，去除首尾空白后 2～200 个字符
     * @param content 案件内容，去除首尾空白后 5～2000 个字符
     */
    public record ObjectionFileRequest(String caseType, String title, String content) {
    }

    /**
     * 处理异议或投诉的请求体。
     *
     * @param decision 处理决定编码，只能为 REJECTED（驳回）或 UPHELD（成立）
     * @param note 处理意见，去除首尾空白后非空且最多 1000 个字符
     */
    public record ObjectionDecisionRequest(String decision, String note) {
    }

    /**
     * 终止采购（流标）的请求体。
     *
     * @param reason 终止原因，去除首尾空白后非空且最多 500 个字符
     */
    public record TerminateRequest(String reason) {
    }

    /**
     * 异议/投诉案件展示视图，附带供应商名称。
     *
     * @param id 案件记录 ID
     * @param lotId 关联标段 ID
     * @param supplierOrgId 提交案件的供应商组织 ID
     * @param supplierName 提交案件的供应商名称
     * @param caseType 案件类型编码：OBJECTION 或 COMPLAINT
     * @param title 案件标题
     * @param content 案件正文
     * @param status 案件状态编码：OPEN、REJECTED 或 UPHELD
     * @param decisionNote 处理决定说明；尚未处理时为 null
     * @param decidedBy 处理人用户 ID；尚未处理时为 null
     * @param decidedAt 处理时间（UTC）；尚未处理时为 null
     * @param createdAt 创建时间（UTC）
     * @param updatedAt 最后更新时间（UTC）
     */
    public record ObjectionView(
            long id, long lotId, long supplierOrgId, String supplierName, String caseType,
            String title, String content, String status, String decisionNote, Long decidedBy,
            Instant decidedAt, Instant createdAt, Instant updatedAt) {
    }
}
