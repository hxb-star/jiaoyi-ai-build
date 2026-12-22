package com.jiaoyi.bid;

/**
 * 密封投标的明文业务内容。它仅在开标或校验期间存在于服务器内存中，
 * 随后会在开标记录中披露。
 *
 * @param priceCents 投标报价，单位：分
 * @param deliveryDays 承诺交付天数，可为空
 * @param remark 投标备注，空值按空字符串处理
 * @param attachment 可选的投标附件描述；无附件时为 null
 */
public record BidPayload(long priceCents, Integer deliveryDays, String remark,
                         BidAttachmentDescriptor attachment) {
}
