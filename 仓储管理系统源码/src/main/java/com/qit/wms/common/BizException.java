package com.qit.wms.common;

/** 业务异常：携带错误码，由全局异常处理器转换为统一响应。 */
public class BizException extends RuntimeException {

    private final int code;

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }

    public static BizException param(String message) {
        return new BizException(1001, message);
    }

    public static BizException auth(String message) {
        return new BizException(2001, message);
    }

    public static BizException forbidden(String message) {
        return new BizException(2002, message);
    }

    /** 单据状态冲突 */
    public static BizException stateConflict(String message) {
        return new BizException(3001, message);
    }

    /** 库存不足 */
    public static BizException stockShort(String message) {
        return new BizException(3002, message);
    }

    /** 重复提交 */
    public static BizException duplicated(String message) {
        return new BizException(3003, message);
    }

    public static BizException notFound(String message) {
        return new BizException(4001, message);
    }

    public int getCode() {
        return code;
    }
}
