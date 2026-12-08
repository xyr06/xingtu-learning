package com.a3.spike;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.deepseek.DeepSeekAssistantMessage;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.ai.deepseek.api.DeepSeekApi.FunctionTool;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

import static org.assertj.core.api.Assertions.assertThat;

class DeepSeekReplayTest {
    @Test
    void observesThatPinnedSpringAiReadsReasoningButDoesNotEchoItOnOrdinaryToolContinuation() throws Exception {
        var json = new ObjectMapper();
        var requests = new LinkedBlockingQueue<JsonNode>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", call -> {
            try (call) {
                requests.add(json.readTree(call.getRequestBody()));
                String reply = requests.size() == 1 ? """
                        {"id":"one","object":"chat.completion","created":1,"model":"deepseek-fixture","choices":[
                        {"index":0,"finish_reason":"tool_calls","message":{"role":"assistant","content":"",
                        "reasoning_content":"internal-fixture","tool_calls":[{"id":"call-1","type":"function",
                        "function":{"name":"lookup","arguments":"{}"}}]}}]}
                        """ : """
                        {"id":"two","object":"chat.completion","created":2,"model":"deepseek-fixture","choices":[
                        {"index":0,"finish_reason":"stop","message":{"role":"assistant","content":"completed"}}]}
                        """;
                byte[] content = reply.getBytes(StandardCharsets.UTF_8);
                call.getResponseHeaders().set("Content-Type", "application/json");
                call.sendResponseHeaders(200, content.length);
                call.getResponseBody().write(content);
            }
        });
        server.start();
        try {
            var options = DeepSeekChatOptions.builder().model("deepseek-fixture").internalToolExecutionEnabled(false)
                    .tools(List.of(new FunctionTool(new FunctionTool.Function("Read sample", "lookup", "{\"type\":\"object\"}"))))
                    .build();
            var api = DeepSeekApi.builder().baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                    .completionsPath("/chat/completions").apiKey("synthetic-spike-key").build();
            var model = DeepSeekChatModel.builder().deepSeekApi(api).defaultOptions(options).build();
            var first = new UserMessage("Read the synthetic fixture.");
            var assistant = (DeepSeekAssistantMessage) model.call(new Prompt(List.of(first), options)).getResult().getOutput();
            assertThat(assistant.getReasoningContent()).isEqualTo("internal-fixture");
            assertThat(assistant.getToolCalls()).hasSize(1);
            var result = ToolResponseMessage.builder().responses(List.of(new ToolResponse("call-1", "lookup", "{}"))).build();
            assertThat(model.call(new Prompt(List.of(first, assistant, result), options)).getResult().getOutput().getText())
                    .isEqualTo("completed");

            var firstRequest = requests.remove();
            var replay = requests.remove();
            assertThat(firstRequest.at("/tools/0/function/name").asText()).isEqualTo("lookup");
            assertThat(replay.at("/messages/1/tool_calls/0/id").asText()).isEqualTo("call-1");
            assertThat(replay.at("/messages/2/tool_call_id").asText()).isEqualTo("call-1");
            var reasoning = replay.at("/messages/1/reasoning_content");
            assertThat(reasoning.isNull() || reasoning.isMissingNode()).isTrue();
            System.out.println("SPRING_AI_SPIKE versions=boot-3.5.13,ai-1.1.8,java-17 receivedReasoning=true echoedReasoning=false");
        } finally {
            server.stop(0);
        }
    }
}
