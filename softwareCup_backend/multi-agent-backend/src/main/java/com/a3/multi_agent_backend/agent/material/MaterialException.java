package com.a3.multi_agent_backend.agent.material;

/** 抽取阶段的稳定异常，携带 {@link MaterialFailure} 供服务层落库。 */
public class MaterialException extends RuntimeException {
    private final MaterialFailure failure;

    public MaterialException(MaterialFailure failure) {
        super(failure.message());
        this.failure = failure;
    }

    public MaterialException(MaterialFailure failure, Throwable cause) {
        super(failure.message(), cause);
        this.failure = failure;
    }

    public MaterialFailure failure() {
        return failure;
    }
}
