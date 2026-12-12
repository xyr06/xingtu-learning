package com.a3.multi_agent_backend.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalEnvironmentPostProcessorTest {
    @TempDir Path directory;

    @Test
    void discoversSameProjectFromIdeMavenAndJarDirectories() throws Exception {
        Files.writeString(directory.resolve("start-local.ps1"), "# fixture");
        Path module = Files.createDirectories(directory.resolve("softwareCup_backend/multi-agent-backend"));
        Path target = Files.createDirectories(module.resolve("target"));
        for (Path cwd : new Path[]{directory, directory.resolve("softwareCup_backend"), module}) {
            assertThat(LocalEnvironmentPostProcessor.discoverRoot(cwd, target)).isEqualTo(directory);
        }
        assertThat(LocalEnvironmentPostProcessor.discoverRoot(directory.resolveSibling("unrelated"), target))
                .isEqualTo(directory);
    }

    @Test
    void privateFileWinsOverYamlButExplicitOverridesStillWin() throws Exception {
        Path config = directory.resolve(".env.agent.local");
        Files.writeString(config, "DB_PORT=18511\nDEEPSEEK_API_KEY=fixture-star\n"
                + "MATERIAL_AGENT_API_KEY=fixture-material\nOSS_ENABLED=true\nDB_PASSWORD=abc=def\\ghi\n");
        StandardEnvironment env = new StandardEnvironment();
        env.setActiveProfiles("local");
        // The precedence fixture supplies its own explicit overrides. CI may export empty provider keys.
        env.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        env.getPropertySources().addFirst(new MapPropertySource("commandLineArgs",
                Map.of("app.local-config", config.toString(), "MATERIAL_AGENT_API_KEY", "explicit-fixture")));
        env.getPropertySources().addLast(new MapPropertySource("Config resource 'fixture'",
                Map.of("DB_PORT", "3306", "OSS_ENABLED", "false")));
        new LocalEnvironmentPostProcessor().postProcessEnvironment(env, new SpringApplication());
        assertThat(env.getProperty("DB_PORT")).isEqualTo("18511");
        assertThat(env.getProperty("DEEPSEEK_API_KEY")).isEqualTo("fixture-star");
        assertThat(env.getProperty("MATERIAL_AGENT_API_KEY")).isEqualTo("explicit-fixture");
        assertThat(env.getProperty("OSS_ENABLED")).isEqualTo("true");
        assertThat(env.getProperty("DB_PASSWORD")).isEqualTo("abc=def\\ghi");
        assertThat(env.getProperty("app.upload-dir")).isEqualTo(
                Path.of(env.getProperty("app.project-root")).resolve("uploads-local").toString());
    }

    @Test
    void preservesUtf8EmptyValuesAndWindowsPaths() throws Exception {
        Path config = directory.resolve(".env.agent.local");
        Files.writeString(config, "\uFEFF# fixture\nDB_PASSWORD=\nUPLOAD_DIR=C:\\files\\资料\n");
        Map<String, Object> fields = LocalEnvironmentPostProcessor.readConfig(config);
        assertThat(fields.get("DB_PASSWORD")).isEqualTo("");
        assertThat(fields.get("UPLOAD_DIR")).isEqualTo("C:\\files\\资料");
    }

    @Test
    void isolatedProfilesDoNotReadPrivateFile() {
        for (String profile : new String[]{"test", "demo", "prod"}) {
            StandardEnvironment env = new StandardEnvironment();
            env.setActiveProfiles(profile);
            new LocalEnvironmentPostProcessor().postProcessEnvironment(env, new SpringApplication());
            assertThat(env.getPropertySources().contains(LocalEnvironmentPostProcessor.SOURCE_NAME)).isFalse();
        }
    }

    @Test
    void missingFileGivesSetupGuidanceWithoutReadingLegacyEnv() {
        StandardEnvironment env = new StandardEnvironment();
        env.setActiveProfiles("local");
        env.getPropertySources().addFirst(new MapPropertySource("commandLineArgs",
                Map.of("app.local-config", directory.resolve("missing.env").toString())));
        assertThatThrownBy(() -> new LocalEnvironmentPostProcessor()
                .postProcessEnvironment(env, new SpringApplication()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Copy 配置类/.env.example")
                .hasMessageContaining("missing.env");
    }
}
