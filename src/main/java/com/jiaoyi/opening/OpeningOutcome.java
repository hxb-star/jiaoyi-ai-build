package com.jiaoyi.opening;

/** 开标时单个密封投标的解密与解析结果。 */
public enum OpeningOutcome {
    /** 已解密：成功还原并通过校验投标明文。 */
    DECRYPTED,
    /** 无效：解密或投标载荷校验失败，不披露报价。 */
    INVALID
}
