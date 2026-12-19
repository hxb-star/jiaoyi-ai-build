package com.jiaoyi.supervision;

import java.util.List;

/** 监管查询分页响应。 */
public record SupervisionPage<T>(List<T> items, long total, int page, int size) {
}
