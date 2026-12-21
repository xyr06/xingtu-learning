package com.a3.multi_agent_backend.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.boot.system.ApplicationHome;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;
import org.springframework.core.env.PropertySource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Shared configuration discovery for IDE, Maven and executable-JAR launches. */
public class LocalEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    static final String SOURCE_NAME = "xingtuPrivateConfiguration";
    static final Path CONFIG_PATH = Path.of("config", ".env.agent.local");

    @Override
    public int getOrder() {
        return ConfigDataEnvironmentPostProcessor.ORDER + 1;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        // Explicit test/demo/prod profiles keep their own isolated configuration.
        // "dev" remains a compatibility alias for older IDE run configurations.
        if (!environment.acceptsProfiles(Profiles.of("local", "dev"))) return;
        Path root = discoverRoot(Path.of(System.getProperty("user.dir")),
                new ApplicationHome(LocalEnvironmentPostProcessor.class).getDir().toPath());
        String override = environment.getProperty("app.local-config");
        Path config = override == null || override.isBlank() ? root.resolve(CONFIG_PATH)
                : root.resolve(override).normalize();
        if (!Files.isRegularFile(config)) {
            throw new IllegalStateException("Missing private configuration: " + config
                    + ". Copy config/.env.example to config/.env.agent.local and configure your own database and services.");
        }
        Map<String, Object> values = readConfig(config);
        values.put("app.project-root", root.toString());
        values.put("app.local-config", config.toAbsolutePath().toString());
        String upload = environment.getProperty("UPLOAD_DIR",
                String.valueOf(values.getOrDefault("UPLOAD_DIR", "uploads-local")));
        values.put("app.upload-dir", root.resolve(upload).normalize().toString());

        // CLI, JVM properties and process environment win; the shared private file wins over YAML defaults.
        MapPropertySource source = new MapPropertySource(SOURCE_NAME, values);
        for (PropertySource<?> existing : environment.getPropertySources()) {
            if (existing.getName().startsWith("Config resource '")) {
                environment.getPropertySources().addBefore(existing.getName(), source);
                return;
            }
        }
        environment.getPropertySources().addLast(source);
    }

    static Path discoverRoot(Path workingDirectory, Path applicationDirectory) {
        for (Path start : new Path[]{workingDirectory, applicationDirectory}) {
            for (Path candidate = start.toAbsolutePath().normalize(); candidate != null; candidate = candidate.getParent()) {
                if (Files.isRegularFile(candidate.resolve("start-local.ps1"))
                        || Files.isDirectory(candidate.resolve("config"))) return candidate;
            }
        }
        return workingDirectory.toAbsolutePath().normalize();
    }

    static Map<String, Object> readConfig(Path config) {
        try {
            Map<String, Object> values = new LinkedHashMap<>();
            for (String raw : Files.readAllLines(config, StandardCharsets.UTF_8)) {
                String line = raw.replaceFirst("^\\uFEFF", "").trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int separator = line.indexOf('=');
                if (separator > 0) values.put(line.substring(0, separator).trim(), line.substring(separator + 1).trim());
            }
            return values;
        } catch (IOException e) {
            // Never include file contents or credential values in a configuration error.
            throw new IllegalStateException("Cannot read private configuration: " + config);
        }
    }
}
