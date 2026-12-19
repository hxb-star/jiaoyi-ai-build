package com.jiaoyi.finance;

/** 回调响应结果：status/body 会原样保存并用于重复事件重放。 */
public record FinanceCallbackResult(int status, String body, boolean duplicate) {
}
