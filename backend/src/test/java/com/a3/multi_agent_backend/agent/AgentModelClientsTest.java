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
