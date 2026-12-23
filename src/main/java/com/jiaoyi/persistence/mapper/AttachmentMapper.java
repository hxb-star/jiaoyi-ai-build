package com.jiaoyi.persistence.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jiaoyi.persistence.entity.AttachmentEntity;

/** attachment 表的数据访问接口，需要行锁的查询使用显式 SQL。 */
public interface AttachmentMapper extends BaseMapper<AttachmentEntity> {

    /** 按主键加排他锁读取附件。 */
    @Select("SELECT * FROM attachment WHERE id = #{id} FOR UPDATE")
    AttachmentEntity selectByIdForUpdate(@Param("id") long id);
}
