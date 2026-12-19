package com.jiaoyi.persistence.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jiaoyi.persistence.entity.FinanceOrderEntity;

/** finance_order 表的数据访问接口，包含回调订单行锁查询。 */
public interface FinanceOrderMapper extends BaseMapper<FinanceOrderEntity> {

    @Select("SELECT * FROM finance_order WHERE order_no = #{orderNo} FOR UPDATE")
    FinanceOrderEntity selectByOrderNoForUpdate(@Param("orderNo") String orderNo);
}
