package com.qit.wms.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;
import java.util.Map;

/** 鉴权拦截器：校验 JWT，写入用户上下文，并按 @RequireRole 校验角色权限。 */
public class AuthInterceptor implements HandlerInterceptor {

    private final JwtUtil jwtUtil;

    public AuthInterceptor(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String uri = request.getRequestURI();
        if (!uri.startsWith("/api/") || uri.endsWith("/auth/login")) {
            return true;
        }
        String header = request.getHeader("Authorization");
        String token = header != null && header.startsWith("Bearer ") ? header.substring(7) : null;
        Map<String, Object> payload = jwtUtil.verify(token);
        if (payload == null) {
            throw BizException.auth("未登录或登录已过期，请重新登录");
        }
        String username = String.valueOf(payload.get("sub"));
        long uid = ((Number) payload.get("uid")).longValue();
        String roles = String.valueOf(payload.getOrDefault("roles", ""));
        List<String> roleList = roles.isBlank() ? List.of() : List.of(roles.split(","));
        UserContext.set(new UserContext.LoggedUser(uid, username, roleList));

        RequireRole require = null;
        if (handler instanceof HandlerMethod method) {
            require = method.getMethodAnnotation(RequireRole.class);
            if (require == null) {
                require = method.getBeanType().getAnnotation(RequireRole.class);
            }
        }
        if (require != null) {
            boolean pass = UserContext.get().hasRole(require.value());
            if (!pass) {
                throw BizException.forbidden("当前角色无权访问该功能");
            }
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        UserContext.clear();
        TraceId.clear();
    }
}
