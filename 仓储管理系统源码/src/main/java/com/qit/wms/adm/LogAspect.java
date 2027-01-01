package com.qit.wms.adm;

import com.qit.wms.common.UserContext;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 操作日志切面（M-07 横向能力）。
 * 通过 AOP 注入，业务模块不需要反向依赖系统管理模块。
 */
@Aspect
@Component
public class LogAspect {

    private final LogService logService;

    public LogAspect(LogService logService) {
        this.logService = logService;
    }

    @AfterReturning(pointcut = "@annotation(logOp)")
    public void record(JoinPoint joinPoint, LogOp logOp) {
        String username;
        try {
            username = UserContext.get().getUsername();
        } catch (RuntimeException e) {
            username = "system";
        }
        String target = "—";
        Object[] args = joinPoint.getArgs();
        if (args.length > 0 && args[0] != null && !(args[0] instanceof HttpServletRequest)) {
            String text = String.valueOf(args[0]);
            target = text.length() > 60 ? text.substring(0, 60) : text;
        }
        String ip = "127.0.0.1";
        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            ip = attrs.getRequest().getRemoteAddr();
        }
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        logService.write(username, logOp.value(), target,
                signature.getDeclaringType().getSimpleName() + "." + signature.getName(), ip);
    }
}
