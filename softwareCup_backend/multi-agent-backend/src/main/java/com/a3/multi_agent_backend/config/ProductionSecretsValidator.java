package com.a3.multi_agent_backend.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

@Component
@Profile("prod")
public class ProductionSecretsValidator implements InitializingBean {

    private static final List<String> REQUIRED_PROPERTIES = List.of(
            "spring.datasource.url",
            "spring.datasource.username",
            "spring.datasource.password",
            "security.jwt.secret",
            "model.qwen-long.api-key",
            "model.deepseek.api-key",
            "agent.api-key",
            "agent.api-secret",
            "agent.flow-id",
            "agent.update-flow-id",
            "agent.path-flow-id",
            "agent.daily-plan-flow-id",
            "agent.router-flow-id",
            "agent.learning-path-update-flow-id",
            "agent.daily-plan-update-flow-id",
            "agent.learning-qa-flow-id",
            "agent.learning-assessment-flow-id",
            "agent.course-knowledge-flow-id",
            "agent.question-mapping-flow-id"
    );

    private final Environment environment;

    public ProductionSecretsValidator(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void afterPropertiesSet() {
        List<String> missingProperties = new ArrayList<>();
        for (String property : REQUIRED_PROPERTIES) {
            if (!StringUtils.hasText(environment.getProperty(property))) {
                missingProperties.add(property);
            }
        }
        if (environment.getProperty("oss.enabled", Boolean.class, false)) {
            requireWhenEnabled(missingProperties, "oss.bucket-name");
            requireWhenEnabled(missingProperties, "oss.endpoint");
            requireWhenEnabled(missingProperties, "oss.access-key-id");
            requireWhenEnabled(missingProperties, "oss.access-key-secret");
        }
        if (!missingProperties.isEmpty()) {
            throw new IllegalStateException(
                    "Production configuration is missing required environment-backed properties: "
                            + String.join(", ", missingProperties)
            );
        }
    }

    private void requireWhenEnabled(List<String> missingProperties, String property) {
        if (!StringUtils.hasText(environment.getProperty(property))) {
            missingProperties.add(property);
        }
    }
}
