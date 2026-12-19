package com.jiaoyi.persistence.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jiaoyi.persistence.entity.TenderLotEntity;

/** tender_lot 表的数据访问接口，行锁读由显式 SQL 完成。 */
public interface TenderLotMapper extends BaseMapper<TenderLotEntity> {

    /** 开标、评审、定标等互斥动作使用的排他锁读。 */
    @Select("SELECT * FROM tender_lot WHERE id = #{id} FOR UPDATE")
    TenderLotEntity selectByIdForUpdate(@Param("id") long id);

    /** 投标、撤回路径使用的共享锁读，MySQL 5.7 与 8.0 均支持该语法。
     * 关键点：
     *
     * 多个事务可以同时持有同一行的 S 锁，因此读取和加共享锁可以并发。
     * 任何事务要对同一行加 X 锁（UPDATE / DELETE / FOR UPDATE），都必须等所有持有 S 锁的事务释放锁；反过来，已经持有 X 锁的事务也会阻塞后续加 S 锁的请求。
     * 在 LOCK IN SHARE MODE 之后，当前事务再读取到的是最新已提交版本（当前读，current read），不是快照读，因此能看到其他已提交事务的写入
     */
    @Select("SELECT * FROM tender_lot WHERE id = #{id} LOCK IN SHARE MODE")
    TenderLotEntity selectByIdForShare(@Param("id") long id);
}
