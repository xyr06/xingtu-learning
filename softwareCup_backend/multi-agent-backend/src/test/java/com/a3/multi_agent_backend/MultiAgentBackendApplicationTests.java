package com.a3.multi_agent_backend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.ConfigurableEnvironment;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@SpringBootTest
class MultiAgentBackendApplicationTests {
	@Autowired ConfigurableEnvironment environment;

	@Test
	void contextLoads() {
	}

	@Test
	void explicitDemoImportDoesNotLoadPrivateEnvFiles() {
		assumeTrue(environment.getProperty("app.env-imports", "").contains(".env.demo"));
		assertFalse(environment.getPropertySources().stream().anyMatch(source ->
				source.getName().contains(".env]") || source.getName().contains(".env.server]")));
	}

}
