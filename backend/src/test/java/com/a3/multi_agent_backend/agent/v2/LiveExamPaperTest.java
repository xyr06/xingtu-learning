package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="XINGTU_LIVE",matches="true")
class LiveExamPaperTest {
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    com.a3.multi_agent_backend.agent.AgentModelClients models;
    @Autowired PracticeSession practices;
    @Autowired ProjectStore store;

    @Test void standalonePaper() throws Exception {
        String user=id();
        var initial=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("title","一元线性回归").put("status","ACTIVE");
            var d=p.putObject("plan").putArray("days").addObject().put("dayId","d");
            d.putObject("assessment").put("scope","final").put("status","PENDING").put("minutes",30);
            var units=d.putArray("units");
            for(var skill:List.of("计算带符号残差与残差平方和","计算最小二乘斜率和截距","用回归方程预测并辨析相关与因果","画五组点的散点图并判断方向")) {
                var u=units.addObject().put("unitId",id()).put("title",skill).put("objective",skill)
                        .put("criterion","独立完成"+skill).put("exampleTool","ols").put("minutes",35);
                u.putArray("nodeIds").add(id());
            }
            return obj();
        });
        var trace=obj().putArray("calls");
        Thread testThread=Thread.currentThread();
        org.mockito.Mockito.doAnswer(call->{
            JsonNode result=(JsonNode)call.callRealMethod();
            if(Thread.currentThread()==testThread) {
                var row=trace.addObject();
                row.set("response",result);
                var input=store.json.readTree(call.<String>getArgument(2));
                if(input.has("prompt")) row.set("visible",input);
            }
            return result;
        }).when(models).json(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyList());
        try {
            var body=obj().put("projectId",required(initial,"projectId")).put("scope","day").put("dayId","d").put("requestId",id());
            var result=practices.create(user,body);
            assertEquals(4,result.get("questions").size());
            assertFalse(result.toString().contains("expectedAnswer"));
            assertEquals(result,practices.create(user,body));
        } finally {
            store.json.writeValue(new java.io.File("target/synthetic-paper-trace.json"),trace);
        }
    }
}
