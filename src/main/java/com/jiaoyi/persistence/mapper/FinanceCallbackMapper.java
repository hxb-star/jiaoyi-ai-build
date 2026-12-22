package com.jiaoyi.persistence.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jiaoyi.persistence.entity.FinanceCallbackEntity;

/** finance_callback 表的数据访问接口。 */
public interface FinanceCallbackMapper extends BaseMapper<FinanceCallbackEntity> {

    /**
     * 以唯一键 (channel,event_id) 抢占事件处理权。并发重复回调时只有第一个事务能插入成功，
     * 后到事务会抛出唯一键冲突异常，由仓储层转换为返回 0 并读取首次事务提交的响应。
     */
    @Insert("INSERT INTO finance_callback "
            + "(channel, event_id, body_sha256, event_type, order_no, outcome, response_status, response_body, processed_at) "
            + "VALUES (#{channel}, #{eventId}, #{bodySha256}, NULL, NULL, 'PROCESSING', 500, '{}', #{processedAt})")
    int claimEvent(@Param("channel") String channel, @Param("eventId") String eventId,
                   @Param("bodySha256") String bodySha256, @Param("processedAt") java.time.Instant processedAt);

    @Update("UPDATE finance_callback SET event_type = #{eventType}, order_no = #{orderNo}, outcome = #{outcome}, "
            + "response_status = #{responseStatus}, response_body = #{responseBody}, processed_at = #{processedAt} "
            + "WHERE channel = #{channel} AND event_id = #{eventId}")
    int finishEvent(@Param("channel") String channel, @Param("eventId") String eventId,
                    @Param("eventType") String eventType, @Param("orderNo") String orderNo,
                    @Param("outcome") String outcome, @Param("responseStatus") int responseStatus,
                    @Param("responseBody") String responseBody,
                    @Param("processedAt") java.time.Instant processedAt);
}
