package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.agent.AgentEngineSelection;
import com.a3.multi_agent_backend.agent.ModelGateway;
import com.a3.multi_agent_backend.agent.credential.AgentModelConfigService;
import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class AgentCapabilitiesController {
    private final AgentEngineSelection engine;
    private final AgentModelConfigService configs;
    @org.springframework.beans.factory.annotation.Autowired private com.a3.multi_agent_backend.agent.AgentModelClients clients;

    public AgentCapabilitiesController(AgentEngineSelection engine, AgentModelConfigService configs) {
        this.engine = engine;
        this.configs = configs;
    }

    @GetMapping("/agent/capabilities")
    public BaseResponse<Capabilities> capabilities() {
        var modes = engine.nativeEngine() ? List.of(AgentRun.Mode.AUTO, AgentRun.Mode.LEARNING_QA, AgentRun.Mode.PROFILE,
                AgentRun.Mode.LEARNING_PATH, AgentRun.Mode.DAILY_PLAN, AgentRun.Mode.FEEDBACK_ADJUSTMENT, AgentRun.Mode.CHAT)
                : List.<AgentRun.Mode>of();
        var model = configs.availability();
        return ResultUtils.success(new Capabilities(modes, model.status(), model.usable(), model.error(), engine.name(),
                clients.capability(com.a3.multi_agent_backend.agent.AgentModelClients.Role.STAR),
                clients.capability(com.a3.multi_agent_backend.agent.AgentModelClients.Role.MATERIAL)));
    }

    public record Capabilities(List<AgentRun.Mode> modes, ModelGateway.Status modelStatus, boolean modelUsable,
                               String modelError, String engine, java.util.Map<String,Object> starAgent,
                               java.util.Map<String,Object> materialAgent) {}
}
