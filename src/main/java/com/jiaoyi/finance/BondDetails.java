package com.jiaoyi.finance;

import java.util.List;

/** 担保与订单的聚合视图，用于接口投影。 */
public record BondDetails(Bond bond, List<FinanceOrder> orders) {
}
