package com.jiaoyi.project;

import com.jiaoyi.auth.CurrentUser;
import com.jiaoyi.auth.Role;
import com.jiaoyi.common.ApiException;

public final class ProjectAccess {

    private ProjectAccess() {
    }

    public static void requirePurchaserOwner(CurrentUser actor, TenderProject project) {
        if (actor.role() != Role.PURCHASER) {
            throw ApiException.forbidden("ROLE_FORBIDDEN", "只有采购人可以执行该操作");
        }
        if (actor.orgId() != project.purchaserOrgId()) {
            throw ApiException.forbidden("NOT_PROJECT_OWNER", "只有本项目所属采购人组织可以执行该操作");
        }
    }

    public static boolean canManage(CurrentUser actor, TenderProject project) {
        return actor.role() == Role.PURCHASER && actor.orgId() == project.purchaserOrgId();
    }
}
