package com.jiaoyi.persistence.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jiaoyi.persistence.entity.BidEntity;

/** bid 表的数据访问接口，首次提交的 UPSERT 与行锁读由显式 SQL 完成。 */
public interface BidMapper extends BaseMapper<BidEntity> {

    /**
     * 如果不存在则创建每个（标段，供应商）组合唯一的一条投标记录，否则保持原记录不变。
     *
     * 这里刻意不使用“INSERT IGNORE 后再 SELECT FOR UPDATE”：并发的首次提交会各自
     * 持有重复键检查产生的共享锁，随后尝试升级为排他锁，从而引发典型的 InnoDB 死锁。
     * ON DUPLICATE KEY UPDATE updated_at = updated_at 会直接获取排他行锁
     * （或等待获胜事务），因此并发重试可以安全排队。
     *
     * ON DUPLICATE KEY UPDATE 是 MySQL 在 INSERT 语句后面追加的冲突处理子句，意思是：
     * 如果插入时遇到唯一键或主键冲突，就不报错，改为执行后面的 UPDATE。所以它本质上是一条
     * “upsert”（存在则更新，不存在则插入）语句，并不是独立的语句
     * updated_at = updated_at 相当于冲突时什么都不改。它的作用只有一个：拿到该行的排他锁
     */
    @Insert("""
            INSERT INTO bid
                (lot_id, supplier_org_id, status, current_version, created_at, updated_at)
            VALUES
                (#{lotId}, #{supplierOrgId}, #{status}, #{currentVersion}, #{createdAt}, #{updatedAt})
            ON DUPLICATE KEY UPDATE updated_at = updated_at
            """)
    int insertOrTouchExisting(BidEntity entity);

    /**
     * FOR UPDATE 加排他锁
     * @param lotId
     * @param supplierOrgId
     * @return
     */
    @Select("SELECT * FROM bid WHERE lot_id = #{lotId} AND supplier_org_id = #{supplierOrgId} FOR UPDATE")
    BidEntity selectForUpdate(@Param("lotId") long lotId, @Param("supplierOrgId") long supplierOrgId);

    @Select("SELECT * FROM bid WHERE lot_id = #{lotId} AND status = 'SEALED' ORDER BY id FOR UPDATE")
    List<BidEntity> selectSealedForUpdate(@Param("lotId") long lotId);
}
