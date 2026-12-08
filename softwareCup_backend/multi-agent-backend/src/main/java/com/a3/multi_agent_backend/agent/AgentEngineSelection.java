package com.a3.multi_agent_backend.agent;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
public class AgentEngineSelection {
    private final Engine engine;

    public AgentEngineSelection(@Value("${agent.engine:native}") String configured) {
        try {
            engine = Engine.valueOf(configured.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("AGENT_ENGINE must be native or legacy", exception);
        }
    }

    public String name() {
        return engine.name().toLowerCase(Locale.ROOT);
    }

    public boolean nativeEngine() {
        return engine == Engine.NATIVE;
    }

    public void requireLegacy() {
        if (nativeEngine()) {
            throw new BusinessException(ErrorCode.AGENT_ENGINE_DISABLED.getCode(),
                    "当前部署使用原生学习 Agent，请在星图对话中提交任务。");
        }
    }

    private enum Engine { NATIVE, LEGACY }
}
