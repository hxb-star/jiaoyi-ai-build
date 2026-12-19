package com.jiaoyi.persistence.mapper;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Select;

/** 读取数据库 UTC 时钟，供业务时间与截止判断共用。 */
public interface DbTimeMapper {

    @Select("SELECT UTC_TIMESTAMP(3)")
    LocalDateTime selectUtcNow();
}
