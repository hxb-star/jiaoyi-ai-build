package com.jiaoyi.common;

/**
 * 统一接口错误响应体。
 *
 * @param code 错误码
 * @param message 面向调用方的错误说明
 */
public record ApiError(String code, String message) {
}
