package com.a3.multi_agent_backend.agent;

import com.a3.multi_agent_backend.agent.AgentModelClients.Role;
import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class AgentModelClientsTest {
    @Test void retriesAResponseTimeoutWithinTheDecisionDeadline() throws Exception {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var unanswered = new java.util.concurrent.atomic.AtomicReference<com.sun.net.httpserver.HttpExchange>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            if (calls.incrementAndGet() == 1) {
                unanswered.set(exchange);
                return;
            }
            byte[] body = "{\"choices\":[{\"message\":{\"content\":\"{\\\"ok\\\":true}\"}}]}".getBytes();
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            var client = new AgentModelClients(new ObjectMapper(), url, "fixture", "deepseek-flash", "auto",
                    url, "fixture", "deepseek-flash", "auto");
            assertThat(client.decision("system", "context", java.time.Duration.ofSeconds(3)).path("ok").asBoolean()).isTrue();
            assertThat(calls.get()).isEqualTo(2);
        } finally {
            if (unanswered.get() != null) unanswered.get().close();
            server.stop(0);
        }
    }

    @Test void boundedDecisionRetriesBadGatewayAndUnavailableBeforeReturningJson() throws Exception {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            int attempt = calls.incrementAndGet();
            if (attempt <= 2) exchange.sendResponseHeaders(attempt == 1 ? 502 : 503, -1);
            else {
                byte[] body = "{\"choices\":[{\"message\":{\"content\":\"{\\\"ok\\\":true}\"}}]}".getBytes();
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            var client = new AgentModelClients(new ObjectMapper(), url, "fixture", "deepseek-flash", "auto",
                    url, "fixture", "deepseek-flash", "auto");
            assertThat(client.decision("system", "context", java.time.Duration.ofSeconds(3)).path("ok").asBoolean()).isTrue();
            assertThat(calls.get()).isEqualTo(3);
            calls.set(0);
            org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(true);
            try {
                assertThatThrownBy(() -> client.decision("system", "context", java.time.Duration.ofSeconds(3)))
                        .isInstanceOf(BusinessException.class).hasMessageContaining("HTTP 502");
                assertThat(calls.get()).isEqualTo(1);
            } finally {
                org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(false);
            }
        } finally {
            server.stop(0);
        }
    }

    @Test void starAndMaterialSendIndependentCredentialsAndImageMessages() throws Exception {
        var requests=new ArrayList<Map<String,Object>>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var json=new ObjectMapper();
        server.createContext("/chat/completions", exchange->{
            var body=json.readTree(exchange.getRequestBody());
            requests.add(Map.of("token",exchange.getRequestHeaders().getFirst("Authorization"),"body",body));
            byte[] response="{\"choices\":[{\"message\":{\"content\":\"recognized\"}}]}".getBytes();
            exchange.sendResponseHeaders(200,response.length);exchange.getResponseBody().write(response);exchange.close();
        });
        server.start();
        try {
            String url="http://127.0.0.1:"+server.getAddress().getPort();
            var client=new AgentModelClients(json,url,"star-secret","deepseek-flash","auto",url,"material-secret","vision-model","true");
            assertThat(client.vision(Role.STAR)).isTrue();
            client.complete(Role.STAR,"star instructions","hello",List.of(),false);
            client.complete(Role.MATERIAL,"document instructions","OCR",List.of("data:image/png;base64,fixture"),false);
            assertThat(requests.get(0).get("token")).isEqualTo("Bearer star-secret");
            assertThat(requests.get(1).get("token")).isEqualTo("Bearer material-secret");
            var material=json.valueToTree(requests.get(1).get("body"));
            assertThat(material.at("/messages/0/content").asText()).isEqualTo("document instructions");
            assertThat(material.at("/messages/1/content/1/type").asText()).isEqualTo("image_url");
            assertThat(client.capability(Role.STAR).toString()).doesNotContain("secret");
        } finally {server.stop(0);}
    }
    @Test void unsupportedVisionIsRejectedBeforeSendingAnyImage() {
        var client=new AgentModelClients(new ObjectMapper(),"http://127.0.0.1:1","key","text-only","auto",
                "http://127.0.0.1:1","other-key","deepseek-flash","false");
        assertThat(client.vision(Role.STAR)).isFalse();
        assertThat(client.vision(Role.MATERIAL)).isFalse();
        assertThatThrownBy(()->client.complete(Role.STAR,"system","image",List.of("private-image"),false))
                .isInstanceOf(BusinessException.class).hasMessageContaining("不支持图片");
        assertThat(client.capability(Role.STAR)).containsEntry("modelCalls",0L);
    }
}
