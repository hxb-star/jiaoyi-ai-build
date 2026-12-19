package com.jiaoyi.web;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.jiaoyi.supervision.SupervisionLotView;
import com.jiaoyi.supervision.SupervisionPage;
import com.jiaoyi.supervision.SupervisionQueryService;
import com.jiaoyi.supervision.SupervisionSummary;

/** 仅监管角色可访问的查询、统计与 CSV 导出接口。 */
@RestController
@RequestMapping("/api/supervision")
@PreAuthorize("hasRole('SUPERVISOR')")
public class SupervisionController {

    private final SupervisionQueryService queries;

    public SupervisionController(SupervisionQueryService queries) {
        this.queries = queries;
    }

    @GetMapping("/summary")
    public SupervisionSummary summary() {
        return queries.summary();
    }

    @GetMapping("/lots")
    public SupervisionPage<SupervisionLotView> lots(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return queries.query(status, keyword, from, to, page, size);
    }

    @GetMapping("/lots/export.csv")
    public ResponseEntity<byte[]> exportLots(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        return csv("supervision-lots.csv", queries.exportLotsCsv(status, keyword, from, to));
    }

    @GetMapping("/audit/export.csv")
    public ResponseEntity<byte[]> exportAudit() {
        return csv("supervision-audit.csv", queries.exportAuditCsv());
    }

    private static ResponseEntity<byte[]> csv(String filename, String csv) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        headers.setContentDisposition(ContentDisposition.attachment().filename(filename).build());
        return ResponseEntity.ok().headers(headers).body(csv.getBytes(StandardCharsets.UTF_8));
    }
}
