package com.jiaoyi.finance;

import java.util.List;

/**
 * 担保与订单的聚合视图，用于接口投影。
 *
 * @param bond 担保领域对象
 * @param orders 该担保关联的全部订单，按主键倒序排列（最新在前）
 */
public record BondDetails(Bond bond, List<FinanceOrder> orders) {
}
