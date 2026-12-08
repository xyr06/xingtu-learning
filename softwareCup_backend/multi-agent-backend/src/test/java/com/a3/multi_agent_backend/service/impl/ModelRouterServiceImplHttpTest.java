package com.a3.multi_agent_backend.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ModelRouterServiceImplHttpTest {
    @Test void fullCompletionUrlIsNotAppendedTwice() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        List<String> paths=new ArrayList<>();
        server.createContext("/",exchange->{paths.add(exchange.getRequestURI().getPath());byte[] bytes="{\"choices\":[{\"message\":{\"content\":\"{\\\"questions\\\":[]}\"}}]}".getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();});
        server.start();
        try {
            var service=new ModelRouterServiceImpl(new ObjectMapper());
            ReflectionTestUtils.setField(service,"qwenLongApiKey","test-only");
            ReflectionTestUtils.setField(service,"qwenLongBaseUrl","http://127.0.0.1:"+server.getAddress().getPort()+"/v1/chat/completions/");
            service.parseMaterial("计算机网络","test","text","",List.of());
            assertEquals(List.of("/v1/chat/completions"),paths);
        } finally {server.stop(0);}
    }

    @Test void exhaustedVisionModelCanFallBackToAnotherAvailableModel() throws Exception {
        var mapper=new ObjectMapper();List<String> requested=new ArrayList<>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/chat/completions",exchange->{
            String model=mapper.readTree(exchange.getRequestBody()).path("model").asText();requested.add(model);
            boolean available="qwen3.8-flash".equals(model);
            String body=available?"{\"choices\":[{\"message\":{\"content\":\"{\\\"question\\\":\\\"TCP?\\\",\\\"answer\\\":\\\"A\\\",\\\"confidence\\\":0.95,\\\"needsRetake\\\":false}\"}}]}":"{\"error\":{\"code\":\"AllocationQuota.FreeTierOnly\",\"message\":\"Free quota exhausted\"}}";
            byte[] bytes=body.getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(available?200:403,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
        });server.start();
        try {
            var service=new ModelRouterServiceImpl(mapper);
            ReflectionTestUtils.setField(service,"qwenVlApiKey","test-only");
            ReflectionTestUtils.setField(service,"qwenVlBaseUrl","http://127.0.0.1:"+server.getAddress().getPort()+"/v1");
            ReflectionTestUtils.setField(service,"qwenVlModel","exhausted-model");
            Map<String,Object> result=service.answerPhotoQuestion("data:image/png;base64,test",null);
            assertEquals("A",result.get("answer"));assertEquals(List.of("exhausted-model","qwen3.8-flash"),requested);
        } finally {server.stop(0);}
    }
}
