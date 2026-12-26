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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import org.springframework.test.web.servlet.MockMvc;
import com.a3.multi_agent_backend.utils.JwtUtil;
@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false"})
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
@ActiveProfiles("demo")
class LegacyPathReaderTest {
    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @Autowired ProjectStore store;
    @Autowired org.springframework.core.env.ConfigurableEnvironment environment;

    private JsonNode request(String owner,String pid,String action,String did) throws Exception {
        var call=did==null?get(action):post(action).param("dailyPlanId",did);
        var response=mvc.perform(call.param("profileId",pid).header("Token",jwt.genToken(Map.of("id",owner))))
                .andReturn().getResponse();
        return store.json.readTree(response.getContentAsByteArray());
    }

    @Test void frozenPathReadsSnapshotsButCannotExposeRevokedEvidence() throws Exception {
        String user=id(),uid=id(),did=id(),source=id();
        store.db.update("insert into user(id,mobile,password) values(?,?,?)",user,user.substring(0,18),"isolated-test");
        var created=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("title","试读项目").put("status","ACTIVE").put("planRev",1);
            var day=p.putObject("plan").putArray("days").addObject().put("dayId",did).put("minutes",50)
                    .put("date",LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()).put("title","入门");
            day.putArray("units").addObject().put("unitId",uid).put("title","计算").put("status","COMPLETED");
            return obj();
        });
        String pid=required(created,"projectId");
        var lesson=obj();
        var blocks=lesson.putArray("blocks");
        blocks.addObject().put("type","paragraph").putObject("body").put("text","可保留的讲解");
        blocks.addObject().put("type","case").putObject("body").put("text","撤权后不能显示")
                .put("materialId",source).put("fileRev","obsolete").put("sourcePage",1).put("region",1);
        store.db.update("insert into lesson_snapshot values(?,1,?,?,utc_timestamp(6))",uid,hash(lesson),lesson.toString());
        var props=environment.getPropertySources();
        String name=id();
        props.addFirst(new org.springframework.core.env.MapPropertySource(name,Map.of("agent.v2.read-only",true)));
        try {
            var path=request(user,pid,"/path/current",null);
            assertTrue(path.at("/data/readOnly").asBoolean());
            assertEquals(50,path.at("/data/dailyPlans/0/dayDetail/budgetMinutes").asInt());
            var today=request(user,pid,"/path/today",null);
            assertEquals(did,today.at("/data/todayPlan/dailyPlanId").asText());
            assertEquals(100,today.at("/data/todayPlan/completionRate").asInt());
            var guide=request(user,pid,"/path/study-day/guide",did);
            assertEquals("可保留的讲解",guide.at("/data/sections/0/explanation").asText());
            assertFalse(guide.toString().contains("撤权后不能显示"));
            assertFalse(request(id(),pid,"/path/current",null).toString().contains("试读项目"));
            assertEquals(0,store.db.queryForObject("select count(*) from generation_outbox where project_id=?",Integer.class,pid));
            assertEquals(1,store.read(user,pid,false).path("version").asInt());
        } finally {props.remove(name);}
    }
}
