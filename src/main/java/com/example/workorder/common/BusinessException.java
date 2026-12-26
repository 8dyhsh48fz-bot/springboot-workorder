package com.example.workorder.common;

/**
 * 业务异常：不是系统 bug，是业务规则不允许。
 * 比如：已驳回的工单不能再审核、处理人为空不能指派、无权限操作。
 *
 * <p>带 HTTP 状态码 {@code code}：默认 400（参数/规则不合法），
 * 无权限 403、资源不存在 404、状态冲突 409。
 * 全局异常处理器会把 code 同时用作 HTTP 状态码和 Result.code，两者保持一致。
 */
public class BusinessException extends RuntimeException {

    private final int code;

    public BusinessException(String message) {
        this(400, message);
    }

    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
