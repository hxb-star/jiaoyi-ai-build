package com.jiaoyi.persistence.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jiaoyi.persistence.entity.ExpertScoreEntity;

/** expert_score 表的数据访问接口，包含本轮已提交评分专家计数。 */
public interface ExpertScoreMapper extends BaseMapper<ExpertScoreEntity> {

    @Select("SELECT COUNT(DISTINCT expert_user_id) FROM expert_score "
            + "WHERE lot_id = #{lotId} AND round_no = #{roundNo}")
    int countDistinctExperts(@Param("lotId") long lotId, @Param("roundNo") int roundNo);
}
