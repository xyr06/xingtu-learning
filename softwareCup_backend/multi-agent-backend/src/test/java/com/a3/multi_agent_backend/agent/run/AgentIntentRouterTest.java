package com.a3.multi_agent_backend.agent.run;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.a3.multi_agent_backend.service.DailyPlanProtection;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.a3.multi_agent_backend.agent.run.AgentRun.Mode;
import static org.assertj.core.api.Assertions.assertThat;

class AgentIntentRouterTest {
    @Test
    void collectsExplicitExamConstraintsAndPreservesProvidedSlots() {
        String message = "14 天后考计算机网络，每天能学 60 分钟，传输层比较弱";
        assertThat(AgentIntentRouter.resolve(message)).isEqualTo(Mode.PROFILE);
        var slots = ProfileMessage.fill(message, new AgentRun.Planning(null, "第一次复习", null, 45,
                null, null, null, null));
        assertThat(slots.goal()).isEqualTo("备考计算机网络");
        assertThat(slots.foundation()).isEqualTo("第一次复习");
        assertThat(slots.deadline()).isEqualTo(DailyPlanProtection.today().plusDays(14));
        assertThat(slots.dailyMinutes()).isEqualTo(45);
        assertThat(slots.weakPoints()).containsExactly("传输层");
        assertThat(ProfileMessage.fill("14 天后考计网，每天 500 分钟", null).dailyMinutes()).isNull();
    }

    @Test
    void distinguishesStandaloneGuidanceFromCourseQuestionsAndStudyTasks() {
        for (String message : new String[]{"您好！", "HELLO", "你是什么？", "你能帮我做什么", "从哪里开始？", "谢谢"}) {
            assertThat(AgentIntentRouter.resolve(message)).as(message).isEqualTo(Mode.CHAT);
        }
        assertThat(AgentIntentRouter.resolve("你好，请解释 TCP 为什么需要重传")).isEqualTo(Mode.LEARNING_QA);
        assertThat(AgentIntentRouter.resolve("你好，给我一条学习路线")).isEqualTo(Mode.LEARNING_PATH);
    }

    @Test
    void measuresHoldoutMacroF1AndPreservesPerCaseResults() throws Exception {
        var json = new ObjectMapper();
        var matrix = new EnumMap<Mode, Map<Mode, Integer>>(Mode.class);
        for (Mode expected : Mode.values()) {
            var predictions = new EnumMap<Mode, Integer>(Mode.class);
            for (Mode predicted : Mode.values()) {
                predictions.put(predicted, 0);
            }
            matrix.put(expected, predictions);
        }
        var observations = new LinkedHashMap<String, Map<String, Mode>>();
        var dataset = Path.of("../../evals/datasets/m6-routing-holdout-v1.jsonl");
        for (String line : Files.readAllLines(dataset, StandardCharsets.UTF_8)) {
            var row = json.readTree(line);
            Mode expected = Mode.parse(row.path("expected").asText());
            Mode predicted = AgentIntentRouter.resolve(row.path("message").asText());
            matrix.get(expected).merge(predicted, 1, Integer::sum);
            assertThat(observations.put(row.path("id").asText(), Map.of("expected", expected, "predicted", predicted)))
                    .isNull();
        }
        assertThat(observations).hasSize(20);
        var coveredModes = observations.values().stream().map(caseResult -> caseResult.get("expected")).distinct().toList();
        double f1 = coveredModes.stream().mapToDouble(mode -> {
            int correct = matrix.get(mode).get(mode);
            int expected = matrix.get(mode).values().stream().mapToInt(Integer::intValue).sum();
            int predicted = matrix.values().stream().mapToInt(row -> row.get(mode)).sum();
            assertThat(expected).isPositive();
            return 2.0 * correct / (expected + predicted);
        }).average().orElseThrow();
        var output = Path.of(System.getProperty("agent.eval.routingReport", "target/agent-routing-holdout.json"));
        Files.createDirectories(output.toAbsolutePath().getParent());
        json.writerWithDefaultPrettyPrinter().writeValue(output.toFile(), Map.of("dataset", dataset.getFileName().toString(),
                "macroF1", f1, "matrix", matrix, "observations", observations));
        assertThat(f1).isGreaterThanOrEqualTo(0.90);
    }
}
