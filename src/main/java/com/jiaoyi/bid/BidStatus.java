package com.jiaoyi.bid;

public enum BidStatus {
    /** 仅在首次密封提交的事务内短暂存在，提交后即变为 SEALED。 */
    PENDING,
    SEALED,
    WITHDRAWN,
    OPENED,
    VALID,
    INVALID
}
