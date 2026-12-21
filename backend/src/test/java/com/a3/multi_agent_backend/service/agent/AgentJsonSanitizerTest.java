package com.a3.multi_agent_backend.service.agent;

import com.a3.multi_agent_backend.model.vo.ProfileAgentResultVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AgentJsonSanitizerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void quotesBareChineseObjectValues() throws Exception {
        String malformed = """
                {
                  "courseName": 计算机网络协议,
                  "major": "计算机科学与技术",
                  "foundationLevel": 一般,
                  "availableTime": "每天1小时"
                }
                """;

        ProfileAgentResultVO result = objectMapper.readValue(
                AgentJsonSanitizer.quoteBareStringValues(malformed),
                ProfileAgentResultVO.class
        );

        assertEquals("计算机网络协议", result.getCourseName());
        assertEquals("一般", result.getFoundationLevel());
    }

    @Test
    void quotesBareArrayItemsButKeepsJsonLiterals() throws Exception {
        String malformed = """
                {
                  "weakPoints": [计算机网络协议, TCP拥塞控制],
                  "grade": null
                }
                """;

        ProfileAgentResultVO result = objectMapper.readValue(
                AgentJsonSanitizer.quoteBareStringValues(malformed),
                ProfileAgentResultVO.class
        );

        assertEquals(List.of("计算机网络协议", "TCP拥塞控制"), result.getWeakPoints());
    }

    @Test
    void acceptsSingleStringForListFields() throws Exception {
        String json = """
                {
                  "weakPoints": "计算机网络协议",
                  "errorPreference": "概念混淆",
                  "resourcePreference": "图文教程"
                }
                """;

        ProfileAgentResultVO result = objectMapper.readValue(json, ProfileAgentResultVO.class);

        assertEquals(List.of("计算机网络协议"), result.getWeakPoints());
        assertEquals(List.of("概念混淆"), result.getErrorPreference());
        assertEquals(List.of("图文教程"), result.getResourcePreference());
    }
}
