package com.a3.multi_agent_backend.agent.credential;

import com.a3.multi_agent_backend.agent.ModelGateway;
import org.springframework.stereotype.Service;

@Service
public class AgentRunModels {
    private final AgentModelConfigService models;

    public AgentRunModels(AgentModelConfigService models) {
        this.models = models;
    }

    public Selection select(String owner) {
        return models.select(owner);
    }

    public record Selection(ModelGateway gateway, String problem) {}
}