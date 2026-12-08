package com.a3.multi_agent_backend.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnswerTrustServiceTest {

    private final AnswerTrustService service = new AnswerTrustService();

    @Test
    void acceptsGroundedAnswerWithKnownCitationAndVerifierPass() {
        List<Map<String, Object>> evidence = List.of(Map.of(
                "sourceId", "knowledge-point:tcp-1",
                "content", "TCP 建立连接时使用三次握手"
        ));
        Map<String, Object> result = Map.of(
                "confidence", 0.91,
                "citations", List.of(Map.of(
                        "sourceId", "knowledge-point:tcp-1",
                        "quote", "使用三次握手"
                )),
                "verification", Map.of(
                        "passed", true,
                        "grounded", true,
                        "unsupportedClaims", List.of()
                )
        );

        AnswerTrustService.TrustResult trust = service.verify("TCP 使用三次握手建立连接。", result, evidence);

        assertTrue(trust.passed());
        assertEquals("verified", trust.status());
        assertEquals(List.of("knowledge-point:tcp-1"), trust.citationIds());
    }

    @Test
    void rejectsCitationInventedByModel() {
        List<Map<String, Object>> evidence = List.of(Map.of("sourceId", "knowledge-point:tcp-1"));
        Map<String, Object> result = Map.of(
                "confidence", 0.95,
                "citations", List.of(Map.of("sourceId", "knowledge-point:invented")),
                "verification", Map.of("passed", true, "grounded", true)
        );

        AnswerTrustService.TrustResult trust = service.verify("候选答案", result, evidence);

        assertFalse(trust.passed());
        assertTrue(trust.issues().stream().anyMatch(issue -> issue.startsWith("unknown_citation:")));
    }

    @Test
    void rejectsAnswerWithoutIndependentVerification() {
        List<Map<String, Object>> evidence = List.of(Map.of("sourceId", "knowledge-point:tcp-1"));
        Map<String, Object> result = Map.of(
                "confidence", 0.88,
                "citations", List.of("knowledge-point:tcp-1")
        );

        AnswerTrustService.TrustResult trust = service.verify("候选答案", result, evidence);

        assertFalse(trust.passed());
        assertTrue(trust.issues().contains("independent_verification_missing"));
    }

    @Test
    void rejectsLowConfidenceEvenWhenCitationsExist() {
        List<Map<String, Object>> evidence = List.of(Map.of("sourceId", "knowledge-point:tcp-1"));
        Map<String, Object> result = Map.of(
                "confidence", 0.42,
                "citations", List.of("knowledge-point:tcp-1"),
                "verification", Map.of("passed", true, "grounded", true)
        );

        AnswerTrustService.TrustResult trust = service.verify("候选答案", result, evidence);

        assertFalse(trust.passed());
        assertTrue(trust.issues().contains("low_confidence"));
    }

    @Test
    void rejectsVerifierThatPassedFormatButFoundAnswerUngrounded() {
        List<Map<String, Object>> evidence = List.of(Map.of("sourceId", "knowledge-point:tcp-1"));
        Map<String, Object> result = Map.of(
                "confidence", 0.90,
                "citations", List.of("knowledge-point:tcp-1"),
                "verification", Map.of("passed", true, "grounded", false)
        );

        AnswerTrustService.TrustResult trust = service.verify("候选答案", result, evidence);

        assertFalse(trust.passed());
        assertTrue(trust.issues().contains("independent_verification_failed"));
    }
}
