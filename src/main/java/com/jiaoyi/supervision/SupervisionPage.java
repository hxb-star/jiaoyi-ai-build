package com.jiaoyi.supervision;

import java.util.List;

/**
 * 监管查询分页响应。
 *
 * @param <T> 当前页视图元素类型
 * @param items 当前页数据列表
 * @param total 满足筛选条件的总记录数
 * @param page 当前页码，从 0 开始
 * @param size 每页条数，实际取值为 1～100；传入非正数时默认 20
 */
public record SupervisionPage<T>(List<T> items, long total, int page, int size) {
}
