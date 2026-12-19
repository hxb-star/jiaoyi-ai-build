package com.jiaoyi;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.jiaoyi.auth.Role;
import com.jiaoyi.lot.LotStatus;
import com.jiaoyi.support.IntegrationTestBase;

/**
 * 第二阶段基础设施的最小验收：新增表、新角色与新状态必须先接通，
 * 后续资金、异议和专家模块才有可靠的数据库与状态机基础。
 */
class Phase2FoundationTest extends IntegrationTestBase {

    @Test
    void tablesExistAfterTestSchemaInitialization() {
        List<String> expected = List.of(
                "lot_extension", "expert_review", "expert_score", "announcement",
                "objection_case", "finance_bond", "finance_order", "finance_callback",
                "reconciliation_batch");
        for (String table : expected) {
            Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.tables "
                            + "WHERE table_schema = DATABASE() AND table_name = ?",
                    Integer.class, table);
            assertThat(count).as("V002 应创建表 %s", table).isEqualTo(1);
        }
    }

    @Test
    void roleAndStatusesAreAvailable() {
        assertThat(Role.valueOf("EXPERT")).isNotNull();
        assertThat(LotStatus.valueOf("EXPERT_REVIEW")).isNotNull();

        LotStatus opened = LotStatus.valueOf("OPENED");
        LotStatus expertReview = LotStatus.valueOf("EXPERT_REVIEW");
        LotStatus evaluated = LotStatus.EVALUATED;
        LotStatus failed = LotStatus.FAILED;
        assertThat(opened.canTransitionTo(expertReview)).isTrue();
        assertThat(expertReview.canTransitionTo(evaluated)).isTrue();
        assertThat(expertReview.canTransitionTo(failed)).isTrue();
        assertThat(LotStatus.PUBLICITY.canTransitionTo(failed)).isTrue();

        assertThat(expertReview.hasOpeningDisclosure()).isTrue();
        assertThat(expertReview.hasEvaluationDisclosure()).isFalse();
        assertThat(expertReview.hasCandidateDisclosure()).isFalse();
    }
}
