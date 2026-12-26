package com.a3.multi_agent_backend.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    // 处理业务异常
    @ExceptionHandler(BusinessException.class)
    public BaseResponse<?> businessExceptionHandler(BusinessException e) {
        log.warn("BusinessException: code={}", e.getCode());
        return new BaseResponse<>(e.getCode(), e.getData(), e.getMessage());
    }

    // 处理运行时异常
    @ExceptionHandler(RuntimeException.class)
    public BaseResponse<?> runtimeExceptionHandler(RuntimeException e) {
        var trace = e.getStackTrace();
        log.error("RuntimeException: type={}, origin={}", e.getClass().getName(), trace.length == 0 ? null : trace[0]);
        return ResultUtils.error(ErrorCode.SYSTEM_ERROR.getCode(), "系统错误");
    }

    // 处理参数校验异常
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public BaseResponse<?> handleValidationException(MethodArgumentNotValidException e) {
        // 提取你在 @Pattern(message = "...") 里写的那个提示文字
        String message = e.getBindingResult().getFieldError().getDefaultMessage();
        log.warn("参数校验失败: count={}", e.getBindingResult().getErrorCount());
        return ResultUtils.error(ErrorCode.PARAMS_ERROR.getCode(), message); // 返回 400 错误码
    }
}
