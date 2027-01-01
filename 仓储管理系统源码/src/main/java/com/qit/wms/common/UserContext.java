package com.qit.wms.common;

import java.util.Arrays;
import java.util.List;

/** 当前登录用户上下文（线程绑定），由鉴权拦截器写入。 */
public class UserContext {

    private static final ThreadLocal<LoggedUser> HOLDER = new ThreadLocal<>();

    public static void set(LoggedUser user) {
        HOLDER.set(user);
    }

    public static LoggedUser get() {
        LoggedUser user = HOLDER.get();
        if (user == null) {
            throw BizException.auth("未登录或登录已过期，请重新登录");
        }
        return user;
    }

    /** 兼容未登录场景（如单元测试直接调用服务层）。 */
    public static String username() {
        LoggedUser user = HOLDER.get();
        return user == null ? "system" : user.getUsername();
    }

    public static void clear() {
        HOLDER.remove();
    }

    public static class LoggedUser {
        private final long userId;
        private final String username;
        private final List<String> roles;

        public LoggedUser(long userId, String username, List<String> roles) {
            this.userId = userId;
            this.username = username;
            this.roles = roles;
        }

        public long getUserId() {
            return userId;
        }

        public String getUsername() {
            return username;
        }

        public List<String> getRoles() {
            return roles;
        }

        public boolean hasRole(String... codes) {
            return Arrays.stream(codes).anyMatch(roles::contains);
        }
    }
}
