package com.jiaoyi.persistence.mapper;

import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jiaoyi.persistence.entity.AuditChainEntity;

/** audit_chain 表的数据访问接口，全局链头通过排他锁读串行追加。 */
public interface AuditChainMapper extends BaseMapper<AuditChainEntity> {

    @Select("SELECT * FROM audit_chain WHERE id = 1 FOR UPDATE")
    AuditChainEntity selectHeadForUpdate();
}
