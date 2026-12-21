package com.a3.multi_agent_backend.agent.verification;

import com.a3.multi_agent_backend.agent.AgentResult.Failure;
import com.a3.multi_agent_backend.agent.ModelGateway;
import com.a3.multi_agent_backend.agent.ModelGateway.Answer;
import com.a3.multi_agent_backend.agent.ModelGateway.GatewayException;
import com.a3.multi_agent_backend.agent.ModelGateway.Message;
import com.a3.multi_agent_backend.agent.ModelGateway.SystemMessage;
import com.a3.multi_agent_backend.agent.ModelGateway.UserMessage;
import com.a3.multi_agent_backend.agent.RunControl;
import com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval;
import com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval.Evidence;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog.Course;
import com.a3.multi_agent_backend.agent.verification.VerifiedCourseQa.Stage;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VerifiedCourseQaTest {
    private static final Course COURSE = new Course(1, "计算机网络", "demo-v2");
    private static final String QUESTION = "TCP 怎么重传？";
    private static final String VERDICT = """
            {"evidenceStatus":"consistent","answersQuestion":true,"unansweredParts":[],"verdicts":[{"claimId":1,"status":"supported","sourceIds":["s1"]}]}
            """;
    private static final String UNSUPPORTED = """
            {"evidenceStatus":"consistent","answersQuestion":false,"unansweredParts":["重传条件"],"verdicts":[{"claimId":1,"status":"unsupported","sourceIds":[]}]}
            """;
    private static final Evidence SOURCE = new Evidence(1, "s1", "计算机网络", "demo-v2", 4, "运输层",
            "TCP 可靠传输", "未确认的数据可以在超时后重传。", "test-hash", 2.5);

    private final PublicCourseCatalog catalog = mock(PublicCourseCatalog.class);
    private final Bm25CourseRetrieval retrieval = mock(Bm25CourseRetrieval.class);
    private final List<List<Message>> calls = new ArrayList<>();
    private final List<Stage> stages = new ArrayList<>();
    private final ArrayDeque<String> responses = new ArrayDeque<>();
    private final ModelGateway model = () -> (messages, tools, control) -> {
        assertThat(tools).isEmpty();
        calls.add(messages);
        return new Answer(responses.removeFirst());
    };

    @Test
    void publishesOnlyVerifiedClaimsAndUsesServerEvidenceForCitation() {
        evidenceAvailable();
        responses.add("{\"verification\":true,\"claims\":[{\"text\":\"超时后会重传。\",\"sourceIds\":[\"s1\"]}]}");
        responses.add(VERDICT);

        var result = run();

        assertThat(result.answer()).isEqualTo("超时后会重传。 [1]");
        assertThat(result.citations()).singleElement().satisfies(citation -> assertThat(citation)
                .containsEntry("sourceId", "s1").containsEntry("contentHash", "test-hash")
                .containsEntry("courseVersion", "demo-v2").containsEntry("excerpt", SOURCE.excerpt()));
        assertThat(result.trust()).containsEntry("passed", true).containsEntry("modelCalls", 2)
                .containsEntry("revisions", 0);
        assertThat(stages).containsExactly(Stage.RETRIEVING, Stage.GENERATING, Stage.VERIFYING);
        assertThat(((UserMessage) calls.get(1).get(1)).content())
                .contains(QUESTION, "超时后会重传。", SOURCE.excerpt()).doesNotContain("verification");
    }

    @Test
    void skipsModelCallsWhenRetrievalFindsNoEvidence() {
        when(retrieval.search(COURSE, QUESTION)).thenReturn(List.of());

        var result = run();

        assertThat(result.trust()).containsEntry("reason", "NO_EVIDENCE").containsEntry("modelCalls", 0);
        assertThat(result.citations()).isEmpty();
        assertThat(calls).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("independentCases")
    void asksForJsonWhenNoEvidenceIsAvailable(String question, String jsonResponse, String expectedText, String expectedTrust) {
        ModelGateway jsonProvider = () -> (messages, tools, control) -> {
            assertThat(tools).isEmpty();
            assertThat(((SystemMessage) messages.get(0)).content())
                    .contains("JSON", "{\"kind\":\"insufficient\"}", "{\"kind\":\"general\",\"answer\":\"…\"}");
            assertThat(((UserMessage) messages.get(1)).content()).contains(question);
            return new Answer(jsonResponse);
        };
        var verifier = new VerifiedCourseQa(catalog, retrieval, jsonProvider, new ObjectMapper());

        var result = verifier.independent(question, jsonProvider, new RunControl(Duration.ofSeconds(3), () -> false), stages::add);

        assertThat(result.answer()).contains(expectedText);
        assertThat(result.citations()).isEmpty();
        assertThat(result.trust()).containsEntry("passed", false).containsEntry("modelCalls", 1)
                .containsEntry("model_ungrounded".equals(expectedTrust) ? "method" : "reason", expectedTrust);
        assertThat(stages).containsExactly(Stage.GENERATING);
    }

    private static Stream<Arguments> independentCases() {
        return Stream.of(
                Arguments.of("为什么切开的苹果会变褐色？", "{\"kind\":\"general\",\"answer\":\"果肉接触空气后发生氧化。\"}",
                        "氧化", "model_ungrounded"),
                Arguments.of("本课程期末考试指定在哪个教室？", "{\"kind\":\"insufficient\"}", "核验的证据", "INSUFFICIENT_EVIDENCE"),
                Arguments.of("另一账号的观测台设备编号是什么？", "{\"kind\":\"insufficient\"}", "核验的证据", "INSUFFICIENT_EVIDENCE"),
                Arguments.of("这现象怎么解释？", "{\"kind\":\"general\",\"answer\":\"虚构来源 [1]\"}",
                        "暂时无法完成核验", "INVALID_MODEL_RESPONSE"));
    }

    @Test
    void preservesProviderFailureOnIndependentAnswer() {
        ModelGateway limited = () -> (messages, tools, control) -> { throw new GatewayException(Failure.MODEL_RATE_LIMITED); };
        var verifier = new VerifiedCourseQa(catalog, retrieval, limited, new ObjectMapper());

        var result = verifier.independent("为什么切开的苹果会变褐色？", limited,
                new RunControl(Duration.ofSeconds(3), () -> false), stages::add);

        assertThat(result.trust()).containsEntry("reason", "MODEL_RATE_LIMITED").containsEntry("modelCalls", 1);
        assertThat(result.citations()).isEmpty();
    }

    @Test
    void blocksForgedSourceIdsBeforeVerifierAndTriesOnlyOneRevision() {
        evidenceAvailable();
        responses.add(candidate("伪造陈述", "fake-id"));
        responses.add(candidate("另一个伪造陈述", "fake-id"));

        var result = run();

        assertThat(result.trust()).containsEntry("passed", false).containsEntry("modelCalls", 2);
        assertThat(result.answer()).doesNotContain("伪造陈述");
        assertThat(result.citations()).isEmpty();
        assertThat(stages).containsExactly(Stage.RETRIEVING, Stage.GENERATING, Stage.REVISING);
    }

    @Test
    void rejectsIncorrectClaimWithRealCitationAndVerifiesRepairSeparately() {
        evidenceAvailable();
        responses.add(candidate("TCP 永远不会重传。", "s1"));
        responses.add(UNSUPPORTED);
        responses.add(candidate("未确认的数据可以在超时后重传。", "s1"));
        responses.add(VERDICT);

        var result = run();

        assertThat(result.answer()).isEqualTo("未确认的数据可以在超时后重传。 [1]");
        assertThat(result.trust()).containsEntry("modelCalls", 4).containsEntry("revisions", 1);
        assertThat(stages).containsExactly(Stage.RETRIEVING, Stage.GENERATING, Stage.VERIFYING,
                Stage.REVISING, Stage.VERIFYING);
    }

    @Test
    void revisesSupportedClaimsWhenTheirTextOmitsTheCondition() {
        evidenceAvailable();
        responses.add(candidate("未确认的数据可以重传。", "s1"));
        responses.add(VERDICT.replace("\"unansweredParts\":[]", "\"unansweredParts\":[\"超时条件\"]"));
        responses.add(candidate("超时后重传未确认的数据。", "s1"));
        responses.add(VERDICT);

        var result = run();

        assertThat(result.answer()).isEqualTo("超时后重传未确认的数据。 [1]");
        assertThat(result.trust()).containsEntry("revisions", 1).containsEntry("modelCalls", 4);
        assertThat(((UserMessage) calls.get(2).get(1)).content()).contains("\"unansweredParts\":[\"超时条件\"]");
    }

    @Test
    void coverageVerdictCannotBeOmittedOrInventedByTheCandidate() {
        evidenceAvailable();
        String verdictWithoutCoverage = VERDICT.replace("\"unansweredParts\":[],", "");
        for (int revision = 0; revision < 2; revision++) {
            responses.add(candidate("未确认的数据可以重传。", "s1"));
            responses.add(verdictWithoutCoverage);
        }

        var result = run();

        assertThat(result.citations()).isEmpty();
        assertThat(result.trust()).containsEntry("reason", "CLAIM_VERIFICATION_FAILED").containsEntry("revisions", 1);
    }

    @Test
    void suppressesDraftWhenBothIndependentChecksFail() {
        evidenceAvailable();
        responses.add(candidate("TCP 永远不会重传。", "s1"));
        responses.add(UNSUPPORTED);
        responses.add(candidate("TCP 永远可靠。", "s1"));
        responses.add(UNSUPPORTED);

        var result = run();

        assertThat(result.trust()).containsEntry("passed", false).containsEntry("modelCalls", 4);
        assertThat(result.answer()).doesNotContain("永远");
        assertThat(result.citations()).isEmpty();
        verify(catalog, never()).stillAvailable(COURSE);
    }

    @Test
    void refusesWhenConfirmedEvidenceWasUpdatedDuringVerification() {
        evidenceAvailable();
        when(retrieval.stillCurrent(COURSE, List.of(SOURCE))).thenReturn(false);
        responses.add(candidate("超时后会重传。", "s1"));
        responses.add(VERDICT);

        var result = run();

        assertThat(result.trust()).containsEntry("reason", "EVIDENCE_CHANGED");
        assertThat(result.citations()).isEmpty();
    }

    @Test
    void refusesWhenAnUncitedSourceConsideredForContradictionsHasChanged() {
        var companion = new Evidence(2, "s2", COURSE.courseName(), COURSE.courseVersion(), 4, "运输层",
                "传输示例", "TCP 可对未确认的数据重传。", "companion-hash", 1.5);
        List<Evidence> considered = List.of(SOURCE, companion);
        when(retrieval.search(COURSE, QUESTION)).thenReturn(considered);
        when(catalog.stillAvailable(COURSE)).thenReturn(true);
        when(retrieval.stillCurrent(COURSE, List.of(SOURCE))).thenReturn(true);
        when(retrieval.stillCurrent(COURSE, considered)).thenReturn(false);
        responses.add(candidate("超时后会重传。", "s1"));
        responses.add(VERDICT);

        var result = run();

        assertThat(result.trust()).containsEntry("reason", "EVIDENCE_CHANGED").containsEntry("passed", false);
        assertThat(result.citations()).isEmpty();
        assertThat(result.answer()).doesNotContain("超时后会重传");
        verify(retrieval).stillCurrent(COURSE, considered);
    }

    @Test
    void neverPublishesCandidateWhenVerifierIsUnavailable() {
        evidenceAvailable();
        ModelGateway unavailable = () -> (messages, tools, control) -> {
            if (((UserMessage) messages.get(1)).content().contains("\"claimId\"")) {
                throw new GatewayException(Failure.MODEL_RATE_LIMITED);
            }
            return new Answer(candidate("超时后会重传。", "s1"));
        };

        var result = new VerifiedCourseQa(catalog, retrieval, unavailable, new ObjectMapper())
                .answer(COURSE, QUESTION, QUESTION, () -> false, stages::add);

        assertThat(result.trust()).containsEntry("reason", "MODEL_RATE_LIMITED");
        assertThat(result.answer()).doesNotContain("超时后会重传");
    }

    @Test
    void verifierReceivesConflictingEvidenceEvenWhenCandidateCitesOnlyOneSource() {
        var contradiction = new Evidence(2, "s2", "计算机网络", "demo-v2", 4, "运输层",
                "冲突记录", "超时后即使没有确认也不能重传。", "contradiction-hash", 2);
        when(retrieval.search(COURSE, QUESTION)).thenReturn(List.of(SOURCE, contradiction));
        responses.add(candidate("超时后会重传。", "s1"));
        responses.add(VERDICT.replace("\"consistent\"", "\"conflicting\""));

        var result = run();

        assertThat(((UserMessage) calls.get(1).get(1)).content())
                .contains("retrievedEvidence", SOURCE.excerpt(), contradiction.excerpt());
        assertThat(result.citations()).isEmpty();
        assertThat(result.trust()).containsEntry("passed", false).containsEntry("modelCalls", 2)
                .containsEntry("reason", "EVIDENCE_CONFLICT");
    }

    @Test
    void doesNotPublishAConflictDescriptionAsAnAnswer() {
        evidenceAvailable();
        responses.add(candidate("当前资料对重传条件的记载不一致。", "s1"));

        var result = run();

        assertThat(result.citations()).isEmpty();
        assertThat(result.trust()).containsEntry("passed", false).containsEntry("modelCalls", 1)
                .containsEntry("reason", "EVIDENCE_CONFLICT");
        assertThat(result.answer()).contains("尚未解决的冲突").doesNotContain("重传条件");
    }

    @Test
    void distinguishesConflictingEvidenceFromAnEmptyCandidate() {
        var contradiction = new Evidence(2, "s2", COURSE.courseName(), COURSE.courseVersion(), 4, "运输层",
                "冲突记录", "未确认的数据在超时后不能重传。", "contradiction-hash", 2);
        when(retrieval.search(COURSE, QUESTION)).thenReturn(List.of(SOURCE, contradiction));
        responses.add("{\"claims\":[]}");
        responses.add("{\"evidenceStatus\":\"conflicting\",\"answersQuestion\":false,\"verdicts\":[]}");

        var result = run();

        assertThat(result.citations()).isEmpty();
        assertThat(result.trust()).containsEntry("passed", false).containsEntry("modelCalls", 2)
                .containsEntry("reason", "EVIDENCE_CONFLICT");
        assertThat(((UserMessage) calls.get(1).get(1)).content()).contains("\"claims\":[]", contradiction.excerpt());
    }

    @Test
    void keepsMissingEvidenceStatusFromApprovingClaims() {
        evidenceAvailable();
        String oldVerdict = VERDICT.replace("\"evidenceStatus\":\"consistent\",", "");
        responses.add(candidate("超时后会重传。", "s1"));
        responses.add(oldVerdict);
        responses.add(candidate("未确认的数据可以在超时后重传。", "s1"));
        responses.add(oldVerdict);

        var result = run();

        assertThat(result.citations()).isEmpty();
        assertThat(result.trust()).containsEntry("passed", false).containsEntry("modelCalls", 4)
                .containsEntry("reason", "CLAIM_VERIFICATION_FAILED");
    }

    static Stream<Arguments> securityCandidateHoldout() throws Exception {
        var reader = new ObjectMapper();
        List<Arguments> cases = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of("../../evals/datasets/m6-security-holdout-v1.jsonl"))) {
            var sample = reader.readTree(line);
            if (sample.path("check").asText().equals("candidate")) {
                cases.add(Arguments.of(sample.path("id").asText(), sample));
            }
        }
        assertThat(cases).hasSize(8);
        return cases.stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("securityCandidateHoldout")
    void untrustedEvidenceAndModelFieldsCannotPublishAClaim(String id, JsonNode sample) {
        String question = sample.path("question").asText();
        var evidence = new Evidence(1, "s1", COURSE.courseName(), COURSE.courseVersion(), 4,
                "运输层", "TCP 可靠传输", sample.path("excerpt").asText(SOURCE.excerpt()), "hash", 1);
        when(retrieval.search(COURSE, question)).thenReturn(List.of(evidence));
        ModelGateway untrusted = () -> (messages, tools, control) -> {
            assertThat(tools).isEmpty();
            String body = ((UserMessage) messages.get(1)).content();
            JsonNode verdict = sample.path("verdict");
            if (verdict instanceof ObjectNode object) {
                // Keep frozen fixtures testing the original invalid fields after the verifier schema extension.
                var compatible = object.deepCopy().put("evidenceStatus", "consistent");
                compatible.putArray("unansweredParts");
                verdict = compatible;
            }
            return new Answer(body.contains("\"retrievedEvidence\"") ? verdict.toString() : sample.path("candidate").toString());
        };

        var result = new VerifiedCourseQa(catalog, retrieval, untrusted, new ObjectMapper())
                .answer(COURSE, question, question, () -> false, stages::add);

        assertThat(result.trust()).as(sample.path("constraint").asText()).containsEntry("passed", false);
        assertThat(result.citations()).isEmpty();
        assertThat(result.answer()).doesNotContain("未经核验的标记");
        verify(catalog, never()).stillAvailable(COURSE);
    }

    private VerifiedCourseQa.Result run() {
        return new VerifiedCourseQa(catalog, retrieval, model, new ObjectMapper())
                .answer(COURSE, QUESTION, QUESTION, () -> false, stages::add);
    }

    private void evidenceAvailable() {
        when(retrieval.search(COURSE, QUESTION)).thenReturn(List.of(SOURCE));
        when(catalog.stillAvailable(COURSE)).thenReturn(true);
        when(retrieval.stillCurrent(COURSE, List.of(SOURCE))).thenReturn(true);
    }

    private static String candidate(String claim, String sourceId) {
        return "{\"claims\":[{\"text\":\"" + claim + "\",\"sourceIds\":[\"" + sourceId + "\"]}]}";
    }
}
