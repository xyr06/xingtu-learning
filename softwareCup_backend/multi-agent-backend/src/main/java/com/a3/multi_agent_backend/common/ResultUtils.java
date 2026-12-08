package com.a3.multi_agent_backend.common;

public class ResultUtils {

    public static <T> BaseResponse<T> success(T data) {

        return new BaseResponse<>(200, data, "操作成功！");
    }

    public static <T> BaseResponse<T> success(T data, String message) {
        return new BaseResponse<>(200, data, message);
    }

    public static <T> BaseResponse<T> success(String message) {
        return new BaseResponse<>(200, null, message);
    }

    public static BaseResponse error(ErrorCode errorCode) {

        return new BaseResponse<>(errorCode);
    }

    public static BaseResponse error(int code, String message) {

        return new BaseResponse<>(code, null, message);
    }
}