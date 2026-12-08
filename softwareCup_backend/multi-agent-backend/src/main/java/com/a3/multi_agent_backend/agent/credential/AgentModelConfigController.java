package com.a3.multi_agent_backend.agent.credential;

import com.a3.multi_agent_backend.agent.ModelGateway;
import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.common.ResultUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/agent/model")
public class AgentModelConfigController {
    private final AgentModelConfigService configs;

    public AgentModelConfigController(AgentModelConfigService configs) {
        this.configs = configs;
    }

    @GetMapping("/readiness")
    public BaseResponse<ModelGateway.Availability> readiness() {
        return ResultUtils.success(configs.availability());
    }

    @RequestMapping({"", "/**"})
    public ResponseEntity<BaseResponse<Void>> retiredConfiguration() {
        var error = ErrorCode.AGENT_ACCOUNT_MODEL_RETIRED;
        return ResponseEntity.status(HttpStatus.GONE)
                .body(new BaseResponse<>(error.getCode(), null, error.getMessage()));
    }
}