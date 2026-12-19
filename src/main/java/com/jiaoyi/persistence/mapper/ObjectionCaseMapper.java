package com.jiaoyi.persistence.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jiaoyi.persistence.entity.ObjectionCaseEntity;

/** objection_case 表的数据访问接口，包含案件行锁与阻断计数。 */
public interface ObjectionCaseMapper extends BaseMapper<ObjectionCaseEntity> {

    @Select("SELECT * FROM objection_case WHERE id = #{id} FOR UPDATE")
    ObjectionCaseEntity selectByIdForUpdate(@Param("id") long id);

    @Select("SELECT COUNT(*) FROM objection_case WHERE lot_id = #{lotId} AND status IN ('OPEN', 'UPHELD')")
    long countBlocking(@Param("lotId") long lotId);

    @Select("SELECT COUNT(*) FROM objection_case WHERE lot_id = #{lotId} AND status = 'UPHELD'")
    long countUpheld(@Param("lotId") long lotId);
}
