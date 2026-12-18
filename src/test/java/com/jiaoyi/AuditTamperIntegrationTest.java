package com.jiaoyi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.common.Hashes;
import com.jiaoyi.support.IntegrationTestBase;

class AuditTamperIntegrationTest extends IntegrationTestBase {

    @Test
    void mutatingAnyAuditedFieldIsDetectedAtTheExactSequence() throws Exception {
        long lotId = createDraft("审计篡改-字段修改");
        assertThat(auditCount("PROJECT_CREATED")).isEqualTo(1);

        jdbc.update("UPDATE audit_log SET details_json = CONCAT(details_json, ' ') WHERE seq = 1");

        ResultActions verify = getAs("/api/audit/verify", "supervisor");
        verify.andExpect(status().isOk());
        JsonNode result = json(verify);
        assertThat(result.path("valid").asBoolean()).isFalse();
        assertThat(result.path("totalEntries").asInt()).isEqualTo(1);
        assertThat(result.path("brokenAtSeq").asLong()).isEqualTo(1);
        assertThat(result.path("headHash").asText()).hasSize(64);

        // The per-lot timeline still shows the stored (tampered) value; verification is what detects it.
        JsonNode timeline = json(getAs("/api/lots/" + lotId + "/audit", "buyer").andExpect(status().isOk()));
        assertThat(timeline).hasSize(1);
        assertThat(timeline.get(0).path("action").asText()).isEqualTo("PROJECT_CREATED");
    }

    @Test
    void deletingTheTailIsDetectedBecauseTheChainHeadNoLongerMatches() throws Exception {
        createDraft("审计篡改-删除第一条");
        createDraft("审计篡改-删除第二条");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class)).isEqualTo(2);

        jdbc.update("DELETE FROM audit_log WHERE seq = 2");

        JsonNode result = json(getAs("/api/audit/verify", "supervisor").andExpect(status().isOk()));
        assertThat(result.path("valid").asBoolean()).isFalse();
        assertThat(result.path("totalEntries").asInt()).isEqualTo(1);
        assertThat(result.path("brokenAtSeq").asLong()).isEqualTo(2);
    }

    @Test
    void recomputingOnlyTheEntryHashCannotHideChangedContentWithoutBreakingTheNextLink() throws Exception {
        createDraft("审计篡改-改内容并重算本条");
        createDraft("审计篡改-下一条");
        // Attacker with DB access changes seq=1 content and recomputes seq=1's own entry_hash,
        // but cannot make seq=2 (or an external anchor) accept a different prev_hash without also rewriting the tail.
        jdbc.update("UPDATE audit_log SET details_json = CONCAT(details_json, ' ') WHERE seq = 1");
        // Simulate an attacker who also recomputes seq=1's own entry_hash with the application's exact formula.
        // Its changed hash no longer matches seq=2.prev_hash, so verification detects the break at the next link.
        String detailsJson = jdbc.queryForObject("SELECT details_json FROM audit_log WHERE seq = 1", String.class);
        String prevHash = jdbc.queryForObject("SELECT prev_hash FROM audit_log WHERE seq = 1", String.class);
        Long actorId = jdbc.queryForObject("SELECT actor_id FROM audit_log WHERE seq = 1", Long.class);
        String actorUsername = jdbc.queryForObject("SELECT actor_username FROM audit_log WHERE seq = 1", String.class);
        String action = jdbc.queryForObject("SELECT action FROM audit_log WHERE seq = 1", String.class);
        String entityType = jdbc.queryForObject("SELECT entity_type FROM audit_log WHERE seq = 1", String.class);
        Long entityId = jdbc.queryForObject("SELECT entity_id FROM audit_log WHERE seq = 1", Long.class);
        LocalDateTime occurredAtDb = jdbc.queryForObject("SELECT occurred_at FROM audit_log WHERE seq = 1", LocalDateTime.class);
        Instant occurredAt = occurredAtDb.toInstant(ZoneOffset.UTC);
        String material = String.join("\n", "1", occurredAt.toString(),
                actorId == null ? "" : Long.toString(actorId), actorUsername, action, entityType,
                Long.toString(entityId), detailsJson, prevHash);
        jdbc.update("UPDATE audit_log SET entry_hash = ? WHERE seq = 1", Hashes.sha256Hex(material));
        JsonNode result = json(getAs("/api/audit/verify", "supervisor").andExpect(status().isOk()));
        assertThat(result.path("valid").asBoolean()).isFalse();
        assertThat(result.path("brokenAtSeq").asLong()).isEqualTo(2);
        assertThat(result.path("totalEntries").asInt()).isEqualTo(2);
    }

    private long createDraft(String name) throws Exception {
        ResultActions created = postJson("/api/lots",
                draft(name, 100_000, T0.plus(Duration.ofHours(1)), 60), "buyer");
        created.andExpect(status().isCreated());
        return json(created).path("lot").path("id").asLong();
    }
}
