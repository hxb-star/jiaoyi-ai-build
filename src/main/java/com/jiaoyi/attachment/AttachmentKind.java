package com.jiaoyi.attachment;

/**
 * 附件所属的业务种类。
 */
public enum AttachmentKind {

    /** 招标文件：采购人在标段草稿期上传，发布后冻结，不加密。 */
    TENDER,

    /** 投标文件：供应商在投标期随投标版本提交，浏览器端加密后上传。 */
    BID
}
