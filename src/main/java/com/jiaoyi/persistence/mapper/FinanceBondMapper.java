package com.jiaoyi.persistence.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jiaoyi.persistence.entity.FinanceBondEntity;

/** finance_bond 表的数据访问接口，包含担保行锁查询。 */
public interface FinanceBondMapper extends BaseMapper<FinanceBondEntity> {

    @Select("SELECT * FROM finance_bond WHERE id = #{id} FOR UPDATE")
    FinanceBondEntity selectByIdForUpdate(@Param("id") long id);

    @Select("SELECT * FROM finance_bond WHERE lot_id = #{lotId} AND supplier_org_id = #{supplierOrgId} FOR UPDATE")
    FinanceBondEntity selectByLotAndSupplierForUpdate(@Param("lotId") long lotId,
                                                      @Param("supplierOrgId") long supplierOrgId);
}
