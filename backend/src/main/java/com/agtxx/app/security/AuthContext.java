package com.agtxx.app.security;

import com.agtxx.app.common.BizException;

import java.util.Set;

/** 当前登录用户上下文（ThreadLocal）；Filter 写入，请求结束清理 */
public final class AuthContext {

    public record CurrentUser(Long userId, String username, Set<String> roles, Long tenantId) {
    }

    private static final ThreadLocal<CurrentUser> HOLDER = new ThreadLocal<>();

    private AuthContext() {
    }

    public static void set(CurrentUser user) {
        HOLDER.set(user);
    }

    public static CurrentUser current() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }

    public static Long requireUserId() {
        CurrentUser user = HOLDER.get();
        if (user == null) {
            throw new BizException(401, "未登录");
        }
        return user.userId();
    }
}
