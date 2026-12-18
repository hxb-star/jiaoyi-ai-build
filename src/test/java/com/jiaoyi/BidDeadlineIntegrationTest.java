package com.jiaoyi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.jiaoyi.bid.SealedEnvelope;
import com.jiaoyi.common.ApiException;
import com.jiaoyi.opening.OpeningService;
import com.jiaoyi.opening.OpeningSummary;
import com.jiaoyi.support.IntegrationTestBase;

class BidDeadlineIntegrationTest extends IntegrationTestBase {

    @Autowired OpeningService openingService;

    @Test
    void oneMillisecondBeforeDeadlineIsAcceptedAndTheDeadlineItselfIsRejected() throws Exception {
        Instant deadline = T0.plus(Duration.ofMinutes(10));
        long lotId = createPublishedLot("截止时刻边界测试", 1_000_000, deadline, 3600);
        Instant lastValidMoment = deadline.minusMillis(1);
        clock.set(lastValidMoment);

        SealedEnvelope envelopeA = envelopeFor(800_000);
        ResultActions accepted = submitEnvelope("supplier_a", lotId, "idem-a-boundary-01", envelopeA);
        accepted.andExpect(status().isOk());
        JsonNode receipt = json(accepted);
        assertThat(receipt.path("versionNo").asInt()).isEqualTo(1);
        assertThat(receipt.path("submittedAt").asText()).isEqualTo(lastValidMoment.toString());

        // Opening cannot happen early even though every bidder has already submitted.
        assertThatThrownBy(() -> openingService.openLot(lotId))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo("OPEN_NOT_DUE"));
        assertThat(jdbc.queryForObject("SELECT status FROM tender_lot WHERE id = ?", String.class, lotId))
                .isEqualTo("PUBLISHED");

        // Exactly at deadline: new submission rejected and its would-be bid row rolled back.
        clock.set(deadline);
        ResultActions late = submitEnvelope("supplier_b", lotId, "idem-b-boundary-01", envelopeFor(790_000));
        late.andExpect(status().isConflict());
        assertThat(json(late).path("code").asText()).isEqualTo("BIDDING_CLOSED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid WHERE supplier_org_id = ?", Integer.class,
                supplierBOrgId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_revision", Integer.class)).isEqualTo(1);
        assertThat(auditCount("BID_SEALED")).isEqualTo(1);

        // Retrying an already-accepted request with the same key/envelope is still the original receipt.
        ResultActions replay = submitEnvelope("supplier_a", lotId, "idem-a-boundary-01", envelopeA);
        replay.andExpect(status().isOk());
        assertThat(json(replay)).isEqualTo(receipt);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_revision", Integer.class)).isEqualTo(1);
        assertThat(auditCount("BID_SEALED")).isEqualTo(1);

        OpeningSummary opened = openingService.openLot(lotId);
        assertThat(opened.transitioned()).isTrue();
        assertThat(opened.openedAt()).isEqualTo(deadline);
        assertThat(opened.decrypted()).isEqualTo(1);
        assertThat(auditCount("LOT_OPENED")).isEqualTo(1);
        assertThat(json(getAs("/api/audit/verify", "supervisor").andExpect(status().isOk()))
                .path("valid").asBoolean()).isTrue();
    }
}
