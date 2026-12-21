package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.agent.planning.NativeStudyPlanner;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.service.*;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.a3.multi_agent_backend.common.BusinessException;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@ActiveProfiles("demo")
@SpringBootTest(properties={"app.env-imports=optional:file:./.env.multi-test-unused[.properties]","agent.runtime.worker-enabled=false"})
class MultiCourseProfileIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired NativeStudyPlanner planner;
    @Autowired PublicCourseCatalog catalog;
    @Autowired StageTaskService tasks;
    @Autowired LearningPathService paths;
    @Autowired LearningProfileService profiles;
    @Autowired TransactionTemplate transactions;
    @Autowired NativeChatAgent chat;
    String owner;
    @BeforeEach void setup(){
        owner=UUID.randomUUID().toString().replace("-","");
        jdbc.update("INSERT INTO `user`(id,mobile,password) VALUES(?,?,?)",owner,owner.substring(0,18),"test-only");
        ThreadLocalUtil.set(Map.of("id",owner));
    }
    @AfterEach void cleanup(){ThreadLocalUtil.remove();}
    Map<String,Object> profile(String course,String goal){
        long id=catalog.list().stream().filter(c->c.courseName().equals(course)).findFirst().orElseThrow().id();
        var input=new AgentRun.Planning(goal,"零基础",DailyPlanProtection.today().plusDays(6),45,
                DailyPlanProtection.today(),null,null,null).withCourseName(course);
        var draft=planner.prepare(owner,AgentRun.Mode.PROFILE,id,null,input);
        return transactions.execute(status->planner.confirm(owner,draft));
    }
    String path(String task){
        var draft=planner.prepare(owner,AgentRun.Mode.LEARNING_PATH,null,task,new AgentRun.Planning(null,null,null,null,null,null,null,null));
        return transactions.execute(status->planner.confirm(owner,draft)).get("pathId").toString();
    }
    @Test void parallelCoursesKeepBothPathsAndHomeFollowsTheSelectedTask(){
        var network=profile("计算机网络","准备考试");
        var structures=profile("数据结构","学习算法");
        String first=network.get("taskId").toString(),second=structures.get("taskId").toString();
        String firstPath=path(first),secondPath=path(second);
        assertThat(tasks.listTasks("profile_update")).hasSize(2);
        assertThat(paths.getTodayPlan(null).get("pathId")).isEqualTo(secondPath);
        tasks.selectTask(first);
        assertThat(paths.getTodayPlan(null).get("pathId")).isEqualTo(firstPath);
        assertThat(tasks.listTasks("profile_update").stream().filter(t->Boolean.TRUE.equals(t.get("selected"))).toList())
                .singleElement().extracting(t->t.get("taskId")).isEqualTo(first);
        var history=profiles.listProfileHistory();
        assertThat((List<?>)history.get("activeProfiles")).hasSize(2);
        assertThat(((Map<?,?>)history.get("currentProfile")).get("taskId")).isEqualTo(first);
        assertThat((List<?>)history.get("historyProfiles")).isEmpty();
        var third=profile("计算机网络","另一个学习目标");
        assertThat(tasks.listTasks("profile_update")).hasSize(3);
        // A newly selected task without a path must not silently show another course's path.
        assertThat(paths.getTodayPlan(null).get("pathId")).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM learning_path WHERE user_id=? AND is_current=1",Integer.class,owner)).isEqualTo(2);
        ThreadLocalUtil.set(Map.of("id","another-user"));
        assertThatThrownBy(()->tasks.selectTask(first)).isInstanceOf(BusinessException.class);
        ThreadLocalUtil.set(Map.of("id",owner));
        assertThat(tasks.listTasks("profile_update").stream().filter(t->Boolean.TRUE.equals(t.get("selected"))).toList())
                .singleElement().extracting(t->t.get("taskId")).isEqualTo(third.get("taskId"));
    }
    @Test void sameCourseIsSuggestedBeforeInterviewCompletesWithoutBlockingNewSubjects(){
        var existing=profile("计算机网络","准备考试");
        String session=UUID.randomUUID().toString().replace("-","");
        jdbc.update("INSERT INTO chat_session(id,user_id,title) VALUES(?,?,?)",session,owner,"related-course");
        var request=new com.a3.multi_agent_backend.model.dto.ChatSendDTO();
        request.setMode("profile_build");request.setStartOperation(true);
        chat.reply(owner,session,"fixture-message",request,"构建计算机网络学习画像",()->true,stage->{},run->{});
        var context=chat.pendingContext(owner,session);
        assertThat(context.get("relatedTasks")).contains(existing.get("taskId").toString());
        assertThat(context.get("field")).isEqualTo("goal");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stage_task WHERE user_id=? AND status='active'",Integer.class,owner)).isEqualTo(1);
    }
}
