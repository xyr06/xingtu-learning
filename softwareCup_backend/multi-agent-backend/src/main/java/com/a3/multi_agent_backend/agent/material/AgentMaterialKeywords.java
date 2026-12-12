package com.a3.multi_agent_backend.agent.material;

import com.a3.multi_agent_backend.agent.ModelGateway;
import com.a3.multi_agent_backend.agent.RunControl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
class AgentMaterialKeywords {
    private static final int SAMPLE_CODE_POINTS = 2_000;
    private static final int MAX_TERMS = 16;
    private final boolean enabled;
    private final ModelGateway model;
    private final ObjectMapper json;
    private final AgentMaterialIndex index;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private MaterialParsingAgent parsingAgent;

    AgentMaterialKeywords(@Value("${agent.material.model-keywords-enabled:false}") boolean enabled, ModelGateway model,
                          ObjectMapper json, AgentMaterialIndex index) {
        this.enabled = enabled;
        this.model = model;
        this.json = json;
        this.index = index;
    }

    Set<String> extract(AgentMaterialExtractor.Extraction extraction) {
        if (!enabled || parsingAgent==null || !Boolean.TRUE.equals(parsingAgent.capability().get("configured"))) return Set.of();
        var sample = new StringBuilder();
        int remaining = SAMPLE_CODE_POINTS;
        for (var segment : extraction.segments()) {
            int count = Math.min(remaining, segment.text().codePointCount(0, segment.text().length()));
            sample.append(segment.text(), 0, segment.text().offsetByCodePoints(0, count)).append('\n');
            remaining -= count;
            if (remaining == 0) break;
        }
        var originalTerms = index.frequencies(sample.toString()).keySet();
        try {
            var keywords = parsingAgent.keywords(sample.toString());
            if (!keywords.isArray()) return Set.of();
            Set<String> supported = new HashSet<>();
            for (var keyword : keywords) {
                if (!keyword.isTextual() || keyword.asText().length() > 80) continue;
                for (String term : index.frequencies(keyword.asText()).keySet()) {
                    if (originalTerms.contains(term)) supported.add(term);
                    if (supported.size() == MAX_TERMS) return supported;
                }
            }
            return supported;
        } catch (com.a3.multi_agent_backend.common.BusinessException unavailable) {
            return Set.of();
        }
    }
}
