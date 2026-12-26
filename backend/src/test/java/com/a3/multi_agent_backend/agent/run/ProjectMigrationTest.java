package com.a3.multi_agent_backend.agent.run;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@ActiveProfiles("demo")
@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false"})
class ProjectMigrationTest {
    @Autowired AgentRunSchema schema;
    @Autowired JdbcTemplate db;

    @Test void replayPreservesDifferentProfilesAndLegacyTotals() {
        String owner = UUID.randomUUID().toString().replace("-", "");
        String totals = "select count(*),coalesce(sum(estimated_minutes),0) from daily_plan";
        var before = db.queryForMap(totals);
        db.update("insert into learning_profile(profile_id,user_id,course_name) values (?,?,?),(?,?,?)",
                owner, owner, "同名", new StringBuilder(owner).reverse().toString(), owner, "同名");
        schema.run(null);
        schema.run(null);
        assertEquals(2,db.queryForObject("select count(*) from learning_project where owner_id=? and status='LEGACY'",Integer.class,owner));
        assertEquals(before,db.queryForMap(totals));
    }
}
