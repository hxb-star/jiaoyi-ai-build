package com.jiaoyi.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jiaoyi.archive.ArchiveRepository;
import com.jiaoyi.announcement.AnnouncementRepository;
import com.jiaoyi.attachment.AttachmentRepository;
import com.jiaoyi.audit.AuditRepository;
import com.jiaoyi.auth.UserRepository;
import com.jiaoyi.bid.BidRepository;
import com.jiaoyi.bootstrap.DemoDataInitializer;
import com.jiaoyi.common.DbTimeSource;
import com.jiaoyi.evaluation.EvaluationRepository;
import com.jiaoyi.expert.ExpertReviewRepository;
import com.jiaoyi.expert.ExpertScoreRepository;
import com.jiaoyi.finance.FinanceRepository;
import com.jiaoyi.lot.LotExtensionRepository;
import com.jiaoyi.lot.LotRepository;
import com.jiaoyi.objection.ObjectionRepository;
import com.jiaoyi.opening.OpeningRepository;
import com.jiaoyi.organization.OrganizationRepository;
import com.jiaoyi.persistence.mapper.AnnouncementMapper;
import com.jiaoyi.persistence.mapper.ArchiveRecordMapper;
import com.jiaoyi.persistence.mapper.AttachmentMapper;
import com.jiaoyi.persistence.mapper.AuditChainMapper;
import com.jiaoyi.persistence.mapper.AuditLogMapper;
import com.jiaoyi.persistence.mapper.BidMapper;
import com.jiaoyi.persistence.mapper.BidOpeningMapper;
import com.jiaoyi.persistence.mapper.BidRevisionMapper;
import com.jiaoyi.persistence.mapper.DbTimeMapper;
import com.jiaoyi.persistence.mapper.EvaluationResultMapper;
import com.jiaoyi.persistence.mapper.ExpertReviewMapper;
import com.jiaoyi.persistence.mapper.ExpertScoreMapper;
import com.jiaoyi.persistence.mapper.FinanceBondMapper;
import com.jiaoyi.persistence.mapper.FinanceCallbackMapper;
import com.jiaoyi.persistence.mapper.FinanceOrderMapper;
import com.jiaoyi.persistence.mapper.OrganizationMapper;
import com.jiaoyi.persistence.mapper.ObjectionCaseMapper;
import com.jiaoyi.persistence.mapper.ReconciliationBatchMapper;
import com.jiaoyi.persistence.mapper.TenderLotMapper;
import com.jiaoyi.persistence.mapper.TenderProjectMapper;
import com.jiaoyi.persistence.mapper.UserMapper;
import com.jiaoyi.persistence.mapper.LotExtensionMapper;
import com.jiaoyi.project.ProjectRepository;
import com.jiaoyi.support.IntegrationTestBase;

class MyBatisPlusPersistenceTest extends IntegrationTestBase {

    @Autowired ApplicationContext context;
    @Autowired DbTimeMapper dbTimeMapper;

    @Test
    void productionDataAccessUsesMyBatisPlusMappers() {
        assertThat(context.getBean(SqlSessionFactory.class)).isNotNull();
        List<Class<?>> mapperTypes = List.of(
                OrganizationMapper.class, UserMapper.class, TenderProjectMapper.class, TenderLotMapper.class,
                BidMapper.class, BidRevisionMapper.class, BidOpeningMapper.class, EvaluationResultMapper.class,
                ArchiveRecordMapper.class, AuditLogMapper.class, AuditChainMapper.class,
                LotExtensionMapper.class, FinanceBondMapper.class, FinanceOrderMapper.class,
                FinanceCallbackMapper.class, ReconciliationBatchMapper.class, AnnouncementMapper.class,
                ObjectionCaseMapper.class, ExpertReviewMapper.class, ExpertScoreMapper.class,
                AttachmentMapper.class);
        for (Class<?> mapperType : mapperTypes) {
            assertThat(BaseMapper.class.isAssignableFrom(mapperType))
                    .as("%s 应继承 BaseMapper", mapperType.getSimpleName())
                    .isTrue();
            assertThat(context.getBean(mapperType)).isNotNull();
        }
        assertThat(context.getBeansOfType(BaseMapper.class)).hasSize(mapperTypes.size());
    }

    @Test
    void productionComponentsDoNotDependOnJdbcTemplate() {
        List<Class<?>> productionTypes = List.of(
                ArchiveRepository.class, AuditRepository.class, UserRepository.class, BidRepository.class,
                EvaluationRepository.class, LotRepository.class, OpeningRepository.class,
                OrganizationRepository.class, ProjectRepository.class, DbTimeSource.class,
                DemoDataInitializer.class, LotExtensionRepository.class, FinanceRepository.class,
                AnnouncementRepository.class, ObjectionRepository.class, ExpertReviewRepository.class,
                ExpertScoreRepository.class, AttachmentRepository.class);
        for (Class<?> type : productionTypes) {
            for (Constructor<?> constructor : type.getDeclaredConstructors()) {
                assertThat(constructor.getParameterTypes())
                        .as("%s 不应直接依赖 JdbcTemplate", type.getSimpleName())
                        .doesNotContain(JdbcTemplate.class);
            }
        }
    }

    @Test
    void databaseClockIsReadThroughMapper() {
        Instant before = Instant.now();
        Instant dbNow = new DbTimeSource(dbTimeMapper).now();
        assertThat(Math.abs(Duration.between(dbNow, before).toMillis())).isLessThan(5000L);
    }
}
