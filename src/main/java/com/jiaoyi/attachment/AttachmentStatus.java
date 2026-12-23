package com.jiaoyi.attachment;

/**
 * 附件从上传意图到开标披露的状态。
 */
public enum AttachmentStatus {

    /** 已签发上传凭证，但尚未确认对象已完整上传。 */
    PENDING,

    /** 对象已由服务端核对并复制到最终键，可以参与业务。 */
    READY,

    /** 投标文件已随密封投标提交并绑定到投标版本，尚未开标。 */
    BOUND,

    /** 投标文件已在开标时解密并校验，可供获授权用户下载解密。 */
    OPENED,

    /** 招标文件在草稿期被删除，不再列出或下载。 */
    DELETED
}
