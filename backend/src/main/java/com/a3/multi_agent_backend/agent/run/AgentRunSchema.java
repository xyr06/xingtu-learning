package com.a3.multi_agent_backend.agent.run;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class AgentRunSchema implements ApplicationRunner {
    private static final String SCHEMA_LOCK = "CONCAT('agent-run-schema:', LEFT(SHA2(DATABASE(), 256), 44))";
    private final DataSource dataSource;

    AgentRunSchema(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        var migration = new ResourceDatabasePopulator(
                new ClassPathResource("agent/migrations/V001__durable_agent_runs.sql"),
                new ClassPathResource("agent/migrations/V002__planning_state.sql"),
                new ClassPathResource("agent/migrations/V003__admission_limits.sql"),
                new ClassPathResource("agent/migrations/V004__admission_usage.sql"),
                new ClassPathResource("agent/migrations/V005__chat_photo_privacy.sql"),
                new ClassPathResource("agent/migrations/V006__run_history_retention.sql"),
                new ClassPathResource("agent/migrations/V007__deleted_run_requests.sql"),
                new ClassPathResource("agent/migrations/V008__chat_context_timestamp.sql"),
                new ClassPathResource("agent/migrations/V009__profile_weekend_limit.sql"),
                new ClassPathResource("agent/migrations/V010__material_library.sql"),
                new ClassPathResource("agent/migrations/V011__agent_model_credentials.sql"),
                new ClassPathResource("agent/migrations/V012__chat_question_asides.sql"),
                new ClassPathResource("agent/migrations/V013__material_search_index.sql"),
                new ClassPathResource("agent/migrations/V014__custom_profile_course.sql"),
                new ClassPathResource("agent/migrations/V015__learning_project.sql"),
                new ClassPathResource("agent/migrations/V016__profile_facts.sql"),
                new ClassPathResource("agent/migrations/V017__source_pages.sql"),
                new ClassPathResource("agent/migrations/V018__teaching.sql"),
                new ClassPathResource("agent/migrations/V019__practice.sql"),
                new ClassPathResource("agent/migrations/V020__generation.sql"),
                new ClassPathResource("agent/migrations/V021__project_turns.sql"),
                new ClassPathResource("agent/migrations/V022__record_links.sql"));
        new JdbcTemplate(dataSource).execute((ConnectionCallback<Void>) connection -> {
            try (var statement = connection.createStatement()) {
                try (var lock = statement.executeQuery("SELECT GET_LOCK(" + SCHEMA_LOCK + ", 30)")) {
                    if (!lock.next() || lock.getInt(1) != 1) {
                        throw new IllegalStateException("Could not acquire the Agent schema migration lock");
                    }
                }
                try {
                    migration.populate(connection);
                    if (!connection.getAutoCommit()) connection.commit();
                } finally {
                    statement.execute("DO RELEASE_LOCK(" + SCHEMA_LOCK + ")");
                }
            }
            return null;
        });
    }
}
