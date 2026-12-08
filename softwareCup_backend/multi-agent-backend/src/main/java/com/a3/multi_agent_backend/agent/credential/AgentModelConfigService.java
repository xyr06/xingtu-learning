package com.a3.multi_agent_backend.agent.credential;

import com.a3.multi_agent_backend.agent.ModelGateway;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class AgentModelConfigService {
    private final ModelGateway model;

    public AgentModelConfigService(ModelGateway model) {
        this.model = model;
    }

    public ModelGateway.Availability availability() {
        return model.availability();
    }

    public void requireEnabled(String userId) {
        if (userId == null || userId.isBlank()) throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR);
        if (availability().status() == ModelGateway.Status.NOT_CONFIGURED) {
            throw new BusinessException(ErrorCode.AGENT_SERVER_MODEL_REQUIRED);
        }
    }

    public void requireEnabled() {
        Map<String, Object> claims = ThreadLocalUtil.get();
        if (claims == null || claims.get("id") == null) throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR);
        requireEnabled(claims.get("id").toString());
    }

    AgentRunModels.Selection select(String owner) {
        var availability = availability();
        if (owner == null || owner.isBlank() || availability.status() == ModelGateway.Status.NOT_CONFIGURED) {
            return new AgentRunModels.Selection(null, "MODEL_NOT_CONFIGURED");
        }
        // Provider failures are recoverable. Let the next authorized request retry the shared adapter.
        return new AgentRunModels.Selection(model, null);
    }
}