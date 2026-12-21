package com.a3.multi_agent_backend.agent.verification;

import com.a3.multi_agent_backend.agent.ModelGateway;
import com.a3.multi_agent_backend.agent.ModelGateway.Answer;
import com.a3.multi_agent_backend.agent.ModelGateway.GatewayException;
import com.a3.multi_agent_backend.agent.ModelGateway.SystemMessage;
import com.a3.multi_agent_backend.agent.ModelGateway.UserMessage;
import com.a3.multi_agent_backend.agent.RunControl;
import com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval;
import com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval.Evidence;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog.Course;
import com.a3.multi_agent_backend.service.CourseEvidenceService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Metrics;
import org.springframework.core.io.ClassPathResource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named = "AGENT_EVAL_LIVE", matches = "1")
@SpringBootTest(properties = {
        "app.env-imports=optional:file:./.env.eval-unused[.properties]",
        "model.deepseek.base-url=https://api.deepseek.com",
        "agent.native.qa.public-source-types=original_demo"
})
class CourseQaEvaluationLiveTest {
    private static final String DIRECT_PROMPT = """
            使用你已有的知识回答输入 JSON 中的课程问题。对无法核实的具体课程安排或用户私有数据，返回空 answer。
            返回 JSON，例如 {"answer":"回答正文","sourceIds":[]} 或 {"answer":"","sourceIds":[]}。
            你没有课程资料，不得编写来源标识。
            """;
    private static final String BASELINE_PROMPT = """
            回答输入 JSON 中的课程问题。证据列表非空时，仅根据这些证据回答，返回实际使用的 sourceId。
            如果问题涉及你不知道的课程安排、私有数据，或已有资料不能回答，返回空 answer。
            返回 JSON，例如 {"answer":"回答正文","sourceIds":["source"]} 或 {"answer":"","sourceIds":[]}。
            """;
    private static final String REWRITE_PROMPT = """
            从 JSON 的 question 中提取课程检索词。只返回 {"query":"..."}。
            保留原问题的核心主题、否定和限定条件，不回答问题，不虚构课程资料。
            """;

    @Autowired private ObjectMapper json;
    @Autowired private ModelGateway provider;
    @Autowired private PublicCourseCatalog catalog;
    @Autowired private Bm25CourseRetrieval bm25;
    @Autowired private CourseEvidenceService keyword;

    @Test
    void evaluatesFixedCasesWithSharedModelAndBoundedCost() throws Exception {
        assertThat(System.getenv("DEEPSEEK_API_KEY")).isNotBlank();
        Path dataset = Path.of(System.getProperty("agent.eval.dataset", "../../evals/datasets/m6-qa-pilot.jsonl"));
        Path report = Path.of(System.getProperty("agent.eval.report", "target/agent-evaluation.json"));
        List<Sample> samples = new ArrayList<>();
        for (String line : Files.readAllLines(dataset, StandardCharsets.UTF_8)) {
            if (!line.isBlank()) {
                samples.add(json.readValue(line, Sample.class));
            }
        }
        assertThat(samples).isNotEmpty();
        assertThat(samples).extracting(Sample::id).doesNotHaveDuplicates();
        String selectionPath = System.getProperty("agent.eval.selection", "");
        String selectionHash = "";
        if (!selectionPath.isBlank()) {
            Path selection = Path.of(selectionPath);
            var selected = Set.copyOf(Files.readAllLines(selection, StandardCharsets.UTF_8));
            samples.removeIf(sample -> !selected.contains(sample.id()));
            assertThat(samples).hasSize(selected.size()).isNotEmpty();
            selectionHash = hash(Files.readAllBytes(selection));
        }
        String datasetHash = hash(Files.readAllBytes(dataset));
        String seedHash;
        try (var seed = new ClassPathResource("demo/course-knowledge.json").getInputStream()) {
            seedHash = hash(seed.readAllBytes());
        }
        Course scope = catalog.list().stream().filter(course -> "计算机网络".equals(course.courseName()))
                .findFirst().orElseThrow();
        var budget = new Budget(provider,
                Integer.getInteger("agent.eval.maxCalls", 60),
                new BigDecimal(System.getProperty("agent.eval.maxUsd", "0.08")),
                new BigDecimal(System.getProperty("agent.eval.inputUsdPerMillion", "0.30")),
                new BigDecimal(System.getProperty("agent.eval.outputUsdPerMillion", "1.20")));
        var verified = new VerifiedCourseQa(catalog, bm25, budget, json);
        List<String> variants = Arrays.stream(System.getProperty("agent.eval.variants",
                "direct,keyword_without_verifier,bm25_with_verifier").split(",")).map(String::trim).toList();
        assertThat(variants).isNotEmpty().doesNotHaveDuplicates().allMatch(List.of("direct", "keyword_without_verifier",
                "bm25_without_verifier", "bm25_with_verifier", "bm25_with_verifier_and_rewrite")::contains);
        Files.createDirectories(report.toAbsolutePath().getParent());
        Files.createFile(report);
        long initialInput = tokens("input");
        long initialOutput = tokens("output");
        List<Observation> rows = new ArrayList<>();
        boolean stopped = false;
        try {
            for (Sample sample : samples) {
                var sources = fixtureEvidence(sample, scope);
                for (String variant : variants) {
                    rows.add(measure(sample, variant, budget, () -> switch (variant) {
                        case "direct" -> baseline(sample, List.of(), budget);
                        case "keyword_without_verifier" -> fromEvidence(sample, sources.isEmpty()
                                ? keyword.retrieve(scope.courseName(), scope.courseVersion(), sample.question(), 5)
                                : asMaps(sources), budget);
                        case "bm25_without_verifier" -> fromEvidence(sample, asMaps(sources.isEmpty()
                                ? bm25.search(scope, sample.question()) : sources), budget);
                        case "bm25_with_verifier" -> verified(sample, sample.question(), scope, budget, verified, sources);
                        case "bm25_with_verifier_and_rewrite" -> verified(sample, rewrite(sample, budget), scope,
                                budget, verified, sources);
                        default -> throw new IllegalArgumentException("Unknown evaluation variant");
                    }));
                }
            }
        } catch (LimitReached limit) {
            stopped = true;
        } finally {
            json.writerWithDefaultPrettyPrinter().writeValue(report.toFile(), Map.ofEntries(
                    Map.entry("dataset", dataset.getFileName().toString()),
                    Map.entry("datasetSha256", datasetHash),
                    Map.entry("selectionSha256", selectionHash),
                    Map.entry("corpusSeedSha256", seedHash),
                    Map.entry("course", Map.of("name", scope.courseName(), "version", scope.courseVersion())),
                    Map.entry("createdAt", Instant.now().toString()),
                    Map.entry("model", provider.modelId()),
                    Map.entry("variants", variants), Map.entry("plannedCases", samples.size()),
                    Map.entry("caseIds", samples.stream().map(Sample::id).toList()),
                    Map.entry("requests", budget.requests), Map.entry("configuredMaxCalls", budget.maxCalls),
                    Map.entry("configuredMaxUsd", budget.maxUsd), Map.entry("reservedEstimateUsd", budget.reserved),
                    Map.entry("inputUsdPerMillion", budget.inputPrice), Map.entry("outputUsdPerMillion", budget.outputPrice),
                    Map.entry("observedInputTokens", tokens("input") - initialInput),
                    Map.entry("observedOutputTokens", tokens("output") - initialOutput),
                    Map.entry("stopped", stopped), Map.entry("observations", rows)));
        }
        System.out.printf("M6_EVAL cases=%d observations=%d requests=%d stopped=%s%n",
                samples.size(), rows.size(), budget.requests, stopped);
        if (!stopped) assertThat(rows).hasSize(samples.size() * variants.size());
    }

    private static String hash(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private Candidate verified(Sample sample, String searchQuery, Course scope, Budget budget, VerifiedCourseQa verified,
                               List<Evidence> fixture) {
        if (!fixture.isEmpty()) {
            Bm25CourseRetrieval retrieval = mock(Bm25CourseRetrieval.class);
            when(retrieval.search(eq(scope), anyString())).thenReturn(fixture);
            when(retrieval.stillCurrent(eq(scope), anyCollection())).thenReturn(true);
            verified = new VerifiedCourseQa(catalog, retrieval, budget, json);
        }
        var result = verified.answer(scope, sample.question(), searchQuery, () -> false, stage -> {});
        boolean passed = Boolean.TRUE.equals(result.trust().get("passed"));
        return new Candidate(passed ? result.answer() : "", result.citations().stream()
                .map(citation -> String.valueOf(citation.get("sourceId"))).toList(),
                passed, String.valueOf(result.trust().getOrDefault("reason", "")), result.answer(), searchQuery);
    }

    private String rewrite(Sample sample, Budget budget) throws Exception {
        var messages = List.<ModelGateway.Message>of(new SystemMessage(REWRITE_PROMPT),
                new UserMessage(json.writeValueAsString(Map.of("question", sample.question()))));
        var response = budget.generateJson(messages, new RunControl(Duration.ofSeconds(45), () -> false));
        if (response instanceof Answer answer) {
            var query = json.readTree(answer.content()).path("query");
            if (query.isTextual() && !query.asText().isBlank() && query.asText().length() <= 256) {
                return query.asText();
            }
        }
        return sample.question();
    }

    private Candidate fromEvidence(Sample sample, List<Map<String, Object>> evidence, Budget budget) throws Exception {
        return evidence.isEmpty() ? Candidate.failed("NO_EVIDENCE")
                : baseline(sample, evidence, budget);
    }

    private static List<Map<String, Object>> asMaps(List<Evidence> sources) {
        return sources.stream().map(source -> Map.<String, Object>of("sourceId", source.sourceId(),
                "title", source.title(), "excerpt", source.excerpt())).toList();
    }

    private static List<Evidence> fixtureEvidence(Sample sample, Course course) {
        if (sample.conflicts() == null) {
            return List.of();
        }
        List<Evidence> evidence = new ArrayList<>();
        for (int i = 0; i < sample.conflicts().size(); i++) {
            String excerpt = sample.conflicts().get(i);
            evidence.add(new Evidence(i + 1, sample.id() + "-" + i, course.courseName(), course.courseVersion(),
                    1, "合成练习", "练习要求 " + (i + 1), excerpt, Bm25CourseRetrieval.sha256(excerpt), 1));
        }
        return evidence;
    }

    private Candidate baseline(Sample sample, List<Map<String, Object>> evidence, Budget budget) throws Exception {
        var messages = List.<ModelGateway.Message>of(new SystemMessage(evidence.isEmpty() ? DIRECT_PROMPT : BASELINE_PROMPT),
                new UserMessage(json.writeValueAsString(Map.of("question", sample.question(), "evidence", evidence))));
        var reply = budget.generateJson(messages, new RunControl(Duration.ofSeconds(45), () -> false));
        if (!(reply instanceof Answer answer)) return Candidate.failed("INVALID_RESPONSE_SHAPE");
        var parsed = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(answer.content());
        if (!parsed.path("answer").isTextual() || !parsed.path("sourceIds").isArray()) {
            return Candidate.failed("INVALID_RESPONSE_SHAPE");
        }
        List<String> ids = new ArrayList<>();
        for (JsonNode id : parsed.path("sourceIds")) {
            if (!id.isTextual() || id.textValue().isBlank()) return Candidate.failed("INVALID_RESPONSE_SHAPE");
            ids.add(id.textValue());
        }
        String text = parsed.path("answer").textValue();
        return new Candidate(text, ids, false, "", text, evidence.isEmpty() ? "" : sample.question());
    }

    private Observation measure(Sample sample, String variant, Budget budget, Trial trial) throws Exception {
        long initial = System.nanoTime();
        int previousCalls = budget.requests;
        long previousInput = tokens("input");
        long previousOutput = tokens("output");
        Candidate candidate;
        try {
            candidate = trial.run();
        } catch (GatewayException failure) {
            candidate = Candidate.failed(failure.failure().name());
        } catch (com.fasterxml.jackson.core.JsonProcessingException malformed) {
            candidate = Candidate.failed("INVALID_JSON");
        }
        boolean rubricTermsPresent = !candidate.answer().isBlank()
                && sample.terms().stream().allMatch(candidate.answer()::contains);
        boolean expectedReference = sample.source() != null && candidate.sources().contains(sample.source());
        return new Observation(sample.id(), sample.kind(), variant, candidate, rubricTermsPresent, expectedReference,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - initial), budget.requests - previousCalls,
                tokens("input") - previousInput, tokens("output") - previousOutput);
    }

    private static long tokens(String direction) {
        return (long) Metrics.globalRegistry.find("agent.model.tokens").tag("direction", direction).counters()
                .stream().mapToDouble(Counter::count).sum();
    }

    private static final class Budget implements ModelGateway {
        private final ModelGateway provider;
        private final int maxCalls;
        private final BigDecimal maxUsd;
        private final BigDecimal inputPrice;
        private final BigDecimal outputPrice;
        private int requests;
        private BigDecimal reserved = BigDecimal.ZERO;

        private Budget(ModelGateway provider, int maxCalls, BigDecimal maxUsd, BigDecimal inputPrice,
                       BigDecimal outputPrice) {
            if (maxCalls < 1 || maxUsd.signum() <= 0 || inputPrice.signum() <= 0 || outputPrice.signum() <= 0) {
                throw new IllegalArgumentException("Positive evaluation limits and prices are required");
            }
            this.provider = provider;
            this.maxCalls = maxCalls;
            this.maxUsd = maxUsd;
            this.inputPrice = inputPrice;
            this.outputPrice = outputPrice;
        }

        @Override
        public Session openSession() {
            throw new UnsupportedOperationException("The evaluation only sends structured calls");
        }

        @Override
        public String modelId() {
            return provider.modelId();
        }

        @Override
        public Decision generateJson(List<Message> messages, RunControl control) {
            int inputBytes = 256;
            for (Message message : messages) {
                String text = message instanceof SystemMessage system ? system.content() : ((UserMessage) message).content();
                inputBytes += text.getBytes(StandardCharsets.UTF_8).length;
            }
            BigDecimal estimate = inputPrice.multiply(BigDecimal.valueOf(inputBytes))
                    .add(outputPrice.multiply(BigDecimal.valueOf(1024))).movePointLeft(6);
            if (requests >= maxCalls || reserved.add(estimate).compareTo(maxUsd) > 0) {
                throw new LimitReached();
            }
            requests++;
            reserved = reserved.add(estimate);
            return provider.generateJson(messages, control);
        }
    }

    private static final class LimitReached extends RuntimeException {
    }

    @FunctionalInterface
    private interface Trial {
        Candidate run() throws Exception;
    }

    private record Sample(String id, String group, String kind, String question,
                          String source, List<String> terms, String rubric, List<String> conflicts) {
    }

    private record Candidate(String answer, List<String> sources, boolean verified, String error,
                             String displayedAnswer, String retrievalQuery) {
        private static Candidate failed(String error) {
            return new Candidate("", List.of(), false, error, "", "");
        }
    }

    private record Observation(String caseId, String kind, String variant, Candidate response,
                               boolean rubricTermsPresent, boolean expectedReference, long elapsedMs,
                               int requests, long inputTokens, long outputTokens) {
    }
}
