package com.example.workorder.common;

/**
 * 业务异常：不是系统 bug，是业务规则不允许。
 * 比如：已驳回的工单不能再审核、处理人为空不能指派。
 * 抛这个异常，全局处理器会把它转成 Result.fail，不会变成 500。
 */
public class BusinessException extends RuntimeException {
    public BusinessException(String message) {
        super(message);
    }
}
