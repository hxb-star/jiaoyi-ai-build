package com.jiaoyi.persistence.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jiaoyi.persistence.entity.BidRevisionEntity;

/** bid_revision 表的数据访问接口，幂等键锁读与当前版本联表查询由显式 SQL 完成。 */
public interface BidRevisionMapper extends BaseMapper<BidRevisionEntity> {

    /** 锁定读即使在 REPEATABLE READ 隔离级别下，也能看到最新已提交的幂等记录。 */
    @Select("""
            SELECT * FROM bid_revision
            WHERE supplier_org_id = #{supplierOrgId} AND idempotency_key = #{key}
            FOR UPDATE
            """)
    BidRevisionEntity selectByIdempotencyKeyForUpdate(@Param("supplierOrgId") long supplierOrgId,
                                                     @Param("key") String key);

    @Select("""
            SELECT r.* FROM bid_revision r
            JOIN bid b ON b.id = r.bid_id AND b.current_version = r.version_no
            WHERE b.id = #{bidId}
            """)
    BidRevisionEntity selectCurrentByBidId(@Param("bidId") long bidId);
}
