package com.a3.multi_agent_backend.agent.v2;

import com.fasterxml.jackson.databind.node.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;
import static org.junit.jupiter.api.Assertions.*;

import java.net.http.*;
import java.net.URI;
import java.util.concurrent.*;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties={"app.upload-dir=target/r8-input","agent.v2.ocrV2=true","server.address=127.0.0.1","agent.runtime.worker-enabled=false","agent.conversation.model-enabled=true"})
@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named="XINGTU_R3_LIVE",matches="isolated")
class R8ProjectTest {
    @Autowired ProjectStore store;
    @LocalServerPort int port;
    @Autowired LessonQueue queue;
    @Test void projects() throws Exception {
        assertEquals("xingtu_be14",store.db.queryForObject("select database()",String.class));
        queue.enabled=true;
        var runner=new ProcessBuilder("node","../docs/r8/projects.mjs",String.valueOf(port));
        runner.environment().keySet().removeIf(k->k.matches("(?i).*(KEY|PASSWORD|TOKEN|SECRET|MYSQL).*"));
        runner.redirectErrorStream(true).redirectOutput(java.nio.file.Path.of("target/r8-projects.out").toFile());
        var child=runner.start();
        try {
            assertTrue(child.waitFor(32,TimeUnit.MINUTES));
        } finally {
            queue.enabled=false;
            if(child.isAlive()) child.destroyForcibly();
            var rows=store.db.queryForList("""
                select o.project_id,o.id,o.state,o.attempts,o.payload->>'$.unitId' unitId,
                o.payload->>'$.manualRetries' retries,o.payload->>'$.diagnostics' diagnostics,
                (select count(*) from lesson_snapshot s where s.unit_id=o.payload->>'$.unitId' and s.rev=o.input_rev) snapshots
                from generation_outbox o where o.payload->>'$.kind'='lesson'
                """);
            java.nio.file.Files.writeString(java.nio.file.Path.of("target/r8-db.json"),store.json.writeValueAsString(rows));
        }
        var pages=store.db.queryForList("select material_id,page_no,regions->'$.regions[*].blockType' types from material_page");
        java.nio.file.Files.writeString(java.nio.file.Path.of("target/r8-pages.json"),store.json.writeValueAsString(pages));
        assertEquals(10,pages.size());
        assertEquals(0,child.exitValue());
    }
}
