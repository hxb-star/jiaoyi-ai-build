package com.jiaoyi.persistence.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 全局审计哈希链头表（audit_chain）实体，表中固定只有 id=1 的链头行。
 * 追加审计记录时锁住该行，保证链头串行更新，并随业务事务一起提交或回滚。
 */
@TableName("audit_chain")
public class AuditChainEntity {

    /** 链头行标识，固定为 1。 */
    @TableId(type = IdType.INPUT)
    private Integer id;
    /** 最新一条审计记录的序号（audit_log.seq）。 */
    private Long lastSeq;
    /** 最新一条审计记录的哈希（audit_log.entry_hash），下一条记录以此为 prev_hash。 */
    private String lastHash;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public Long getLastSeq() {
        return lastSeq;
    }

    public void setLastSeq(Long lastSeq) {
        this.lastSeq = lastSeq;
    }

    public String getLastHash() {
        return lastHash;
    }

    public void setLastHash(String lastHash) {
        this.lastHash = lastHash;
    }
}
