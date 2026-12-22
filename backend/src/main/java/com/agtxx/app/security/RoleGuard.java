package com.agtxx.app.security;

import com.agtxx.app.common.BizException;

import java.util.Set;

/** 方法内角色校验：用于同一份代码在 vuln/fixed 下表现不同的漏洞点 */
public final class RoleGuard {

    private RoleGuard() {
    }

    public static void requireAny(String... roles) {
        AuthContext.CurrentUser user = AuthContext.current();
        if (user == null) {
            throw new BizException(401, "未登录");
        }
        Set<String> owned = user.roles() == null ? Set.of() : user.roles();
        for (String r : roles) {
            if (owned.contains(r)) {
                return;
            }
        }
        throw new BizException(403, "无权限，需要角色之一：" + String.join("/", roles));
    }
}