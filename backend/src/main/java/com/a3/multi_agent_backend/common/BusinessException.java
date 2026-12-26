package com.a3.multi_agent_backend.common;

import lombok.Getter;
import java.util.Map;

@Getter
public class BusinessException extends RuntimeException {
    private final int code;
    private final Map<String, Object> data;

    public BusinessException(ErrorCode errorCode) {
        this(errorCode.getCode(), errorCode.getMessage());
    }

    public BusinessException(int code, String message) {
        this(code, message, null);
    }

    public BusinessException(int code, String message, Map<String, Object> data) {
        super(message);
        this.code = code;
        this.data = data;
    }

    public BusinessException(ErrorCode errorCode, String message) {
        this(errorCode.getCode(), message);
    }
}
