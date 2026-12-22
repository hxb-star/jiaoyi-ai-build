package com.jiaoyi.organization;

/**
 * 组织领域对象，表示采购人、供应商、监管单位等参与主体。
 *
 * @param id 组织主键
 * @param regionCode 所属行政区划代码
 * @param name 组织名称
 * @param orgType 组织类型编码：PURCHASER、SUPPLIER 或 REGULATOR
 * @param creditCode 统一社会信用代码（唯一）
 * @param enabled 组织是否启用
 */
public record Organization(
        long id,
        String regionCode,
        String name,
        String orgType,
        String creditCode,
        boolean enabled) {
}
