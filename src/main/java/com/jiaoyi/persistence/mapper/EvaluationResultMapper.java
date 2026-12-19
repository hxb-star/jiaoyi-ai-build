package com.jiaoyi.persistence.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jiaoyi.persistence.entity.EvaluationResultEntity;

/** evaluation_result 表的数据访问接口。 */
public interface EvaluationResultMapper extends BaseMapper<EvaluationResultEntity> {

    /** 有效排名在前，其次按无效/废标原因保留的记录，最后按投标 ID 稳定排序。 */
    @Select("""
            SELECT * FROM evaluation_result
            WHERE lot_id = #{lotId}
            ORDER BY CASE WHEN rank_no IS NULL THEN 1 ELSE 0 END, rank_no, bid_id
            """)
    List<EvaluationResultEntity> selectByLotOrdered(@Param("lotId") long lotId);
}
