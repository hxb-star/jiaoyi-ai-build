package com.jiaoyi.persistence.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jiaoyi.persistence.entity.ExpertReviewEntity;

/** expert_review 表的数据访问接口，包含活动轮次查询。 */
public interface ExpertReviewMapper extends BaseMapper<ExpertReviewEntity> {

    @Select("SELECT * FROM expert_review WHERE lot_id = #{lotId} "
            + "AND status IN ('PENDING', 'READY') LIMIT 1")
    ExpertReviewEntity selectActiveByLot(@Param("lotId") long lotId);
}
