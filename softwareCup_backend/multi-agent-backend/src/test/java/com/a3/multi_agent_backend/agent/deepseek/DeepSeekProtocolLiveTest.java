package com.a3.multi_agent_backend.agent.deepseek;

import com.a3.multi_agent_backend.agent.AgentExecutor;
import com.a3.multi_agent_backend.agent.AgentRequest;
import com.a3.multi_agent_backend.agent.AgentResult;
import com.a3.multi_agent_backend.agent.ModelGateway.Answer;
import com.a3.multi_agent_backend.agent.ModelGateway.Message;
import com.a3.multi_agent_backend.agent.ModelGateway.SystemMessage;
import com.a3.multi_agent_backend.agent.ModelGateway.UserMessage;
import com.a3.multi_agent_backend.agent.RunControl;
import com.a3.multi_agent_backend.agent.ToolRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "AGENT_DEEPSEEK_PROTOCOL_LIVE", matches = "1")
class DeepSeekProtocolLiveTest {
    private static final String MARKER = "MATRIX-FIXTURE-73";
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void completesTwoMessageRoundsAndStructuredJsonAgainstOfficialEndpoint() throws Exception {
        var adapter = gateway(false, false);
        var session = adapter.openSession();
        var control = new RunControl(Duration.ofSeconds(45), () -> false);
        var first = new UserMessage("本轮模拟测试码为 " + MARKER + "。仅回复收到。");
        var initial = (Answer) session.next(List.of(first), List.of(), control);
        var second = (Answer) session.next(List.of(first, initial, new UserMessage("仅输出刚才的模拟测试码。")), List.of(), control);
        assertThat(second.content()).contains(MARKER);

        var structured = (Answer) adapter.generateJson(List.<Message>of(new SystemMessage("输出一个 JSON 对象。"),
                new UserMessage("输出整数属性 count，值为 7。")), control);
        assertThat(json.readTree(structured.content()).path("count").isIntegralNumber()).isTrue();
        assertThat(json.readTree(structured.content()).path("count").intValue()).isEqualTo(7);
        System.out.printf("DEEPSEEK_PROTOCOL model=%s cases=multi-turn,json requests=3 result=passed%n", adapter.modelId());
    }

    @Test
    void continuesThinkingAndStreamingAfterOneOfTwoReadOnlyToolsFails() {
        var adapter = gateway(true, true);
        var successCalls = new AtomicInteger();
        var failedCalls = new AtomicInteger();
        var registry = new ToolRegistry(json, List.of(tool("read_demo_value", successCalls, false),
                tool("read_unavailable_demo", failedCalls, true)));
        var scope = new AgentRequest.ExecutionContext("synthetic-protocol-test", Set.of("read_demo_value", "read_unavailable_demo"));
        var request = new AgentRequest("分别调用两个演示工具各一次，得到两个结果后输出成功工具的数据与另一个工具的实际错误码。",
                scope, "这是协议测试。必须调用 read_demo_value 和 read_unavailable_demo 各一次，可同时调用。两个参数对象均为空。"
                + "即使工具失败也要根据已取得的两个工具结果完成回答，同一工具不能重试。请按原样输出工具中的值和错误码。");
        var result = new AgentExecutor(adapter, registry, new AgentExecutor.Limits(4, 2, Duration.ofSeconds(90)))
                .execute(request, () -> false, ignored -> {});

        assertThat(result.status()).as("failure %s", result.failure()).isEqualTo(AgentResult.Status.SUCCEEDED);
        assertThat(result.toolCalls()).isEqualTo(2);
        assertThat(result.answer()).contains(MARKER, "TOOL_FAILED");
        assertThat(successCalls.get()).isEqualTo(1);
        assertThat(failedCalls.get()).isEqualTo(1);
        System.out.printf("DEEPSEEK_PROTOCOL model=%s cases=thinking,streaming,multi-tool,tool-failure requests=%d tools=%d result=passed%n",
                adapter.modelId(), result.modelCalls(), result.toolCalls());
    }

    private DeepSeekModelGateway gateway(boolean thinking, boolean streaming) {
        String key = System.getenv("DEEPSEEK_API_KEY");
        assertThat(key != null && !key.isBlank()).as("DEEPSEEK_API_KEY provided").isTrue();
        String model = System.getenv().getOrDefault("AGENT_DEEPSEEK_MODEL", "deepseek-flash");
        return new DeepSeekModelGateway(json, "https://api.deepseek.com", key, model, thinking, streaming);
    }

    private ToolRegistry.ReadOnlyTool tool(String name, AtomicInteger counter, boolean unavailable) {
        return new ToolRegistry.ReadOnlyTool() {
            @Override
            public ToolRegistry.Definition definition() {
                return new ToolRegistry.Definition(name, "读取测试资料，参数为空。",
                        "{\"type\":\"object\",\"properties\":{},\"additionalProperties\":false}");
            }

            @Override
            public boolean accepts(ObjectNode arguments) {
                return arguments.isEmpty();
            }

            @Override
            public JsonNode read(ObjectNode arguments, AgentRequest.ExecutionContext context, RunControl control) {
                counter.incrementAndGet();
                if (unavailable) {
                    throw new IllegalStateException("Synthetic unavailable tool");
                }
                return json.createObjectNode().put("value", MARKER);
            }
        };
    }
}
