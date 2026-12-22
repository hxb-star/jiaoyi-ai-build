package com.jiaoyi.finance;

/**
 * 回调响应结果：status/body 会原样保存并用于重复事件重放。
 *
 * @param status 返回给回调方的 HTTP 状态码
 * @param body 返回给回调方的 JSON 响应体
 * @param duplicate 是否为同一事件原文的重放响应
 */
public record FinanceCallbackResult(int status, String body, boolean duplicate) {
}
