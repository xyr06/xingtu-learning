package com.a3.multi_agent_backend.model.vo;

import lombok.Data;

@Data
public class PathAgentCallResultVO {

    private String requestId;

    private String rawResponse;

    private String outputJson;

    private PathAgentResultVO result;
}
