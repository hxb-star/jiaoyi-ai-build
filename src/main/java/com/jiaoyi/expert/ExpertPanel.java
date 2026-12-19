package com.jiaoyi.expert;

import java.util.List;

/** 专家面板配置结果。 */
public record ExpertPanel(long lotId, Long reviewerUserId, List<Long> scorerUserIds) {
}
