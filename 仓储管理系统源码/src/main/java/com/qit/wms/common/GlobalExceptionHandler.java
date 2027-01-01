package com.qit.wms.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 全局异常处理：把业务异常、参数异常统一转换为 ApiResponse。 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ApiResponse<Void> handleBiz(BizException e) {
        log.warn("业务异常 code={} msg={} traceId={}", e.getCode(), e.getMessage(), TraceId.current());
        return ApiResponse.fail(e.getCode(), e.getMessage());
    }

    @ExceptionHandler(EmptyResultDataAccessException.class)
    public ApiResponse<Void> handleEmpty(EmptyResultDataAccessException e) {
        return ApiResponse.fail(4001, "数据不存在或已被删除");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ApiResponse<Void> handleIllegalArgument(IllegalArgumentException e) {
        return ApiResponse.fail(1001, e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ApiResponse<Void> handleOther(Exception e) {
        log.error("系统异常 traceId=" + TraceId.current(), e);
        return ApiResponse.fail(5000, "系统内部错误：" + e.getMessage());
    }
}
