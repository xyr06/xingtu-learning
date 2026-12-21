package com.a3.multi_agent_backend.service;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Validates that a learning answer is grounded in known evidence and passed an independent verifier. */
@Service
public class AnswerTrustService {

    private static final double MIN_CONFIDENCE = 0.65;

    public TrustResult verify(String answer,
                              Map<String, Object> agentResult,
                              List<Map<String, Object>> evidence) {
        List<String> issues = new ArrayList<>();
        Set<String> knownSourceIds = sourceIds(evidence);
        Set<String> citedSourceIds = citationIds(agentResult);
        double confidence = confidence(agentResult.get("confidence"));

        if (!StringUtils.hasText(answer)) {
            issues.add("empty_answer");
        }
        if (knownSourceIds.isEmpty()) {
            issues.add("knowledge_evidence_missing");
        }
        if (citedSourceIds.isEmpty()) {
            issues.add("citation_missing");
        }
        Set<String> invalidCitations = new LinkedHashSet<>(citedSourceIds);
        invalidCitations.removeAll(knownSourceIds);
        if (!invalidCitations.isEmpty()) {
            issues.add("unknown_citation:" + String.join(",", invalidCitations));
        }
        if (confidence < MIN_CONFIDENCE) {
            issues.add("low_confidence");
        }

        Map<String, Object> verification = mapValue(agentResult.get("verification"));
        if (verification.isEmpty()) {
            verification = mapValue(agentResult.get("qualityReport"));
        }
        boolean legacyPassStatus = "pass".equalsIgnoreCase(stringValue(verification.get("status")));
        boolean verifierPassed = (booleanValue(verification.get("passed")) || legacyPassStatus)
                && (booleanValue(verification.get("grounded")) || legacyPassStatus);
        if (verification.isEmpty()) {
            issues.add("independent_verification_missing");
        } else if (!verifierPassed) {
            issues.add("independent_verification_failed");
        }
        Object unsupportedClaims = verification.get("unsupportedClaims");
        if (unsupportedClaims instanceof Collection<?> collection && !collection.isEmpty()) {
            issues.add("unsupported_claims_present");
        }

        boolean passed = issues.isEmpty();
        double score = score(passed, confidence, knownSourceIds, citedSourceIds, verifierPassed);
        return new TrustResult(
                passed,
                passed ? "verified" : "insufficient_evidence",
                score,
                confidence,
                new ArrayList<>(citedSourceIds),
                issues,
                passed ? "回答已通过来源引用和独立事实一致性检查。" : failureMessage(issues)
        );
    }

    private double score(boolean passed,
                         double confidence,
                         Set<String> knownSourceIds,
                         Set<String> citedSourceIds,
                         boolean verifierPassed) {
        double score = Math.min(0.45, confidence * 0.45);
        if (!knownSourceIds.isEmpty() && !citedSourceIds.isEmpty()) {
            score += 0.30;
        }
        if (verifierPassed) {
            score += 0.25;
        }
        if (!passed) {
            score = Math.min(score, 0.59);
        }
        return Math.round(score * 100.0) / 100.0;
    }

    private String failureMessage(List<String> issues) {
        if (issues.contains("knowledge_evidence_missing")) {
            return "本地课程资料中没有检索到足够证据，系统拒绝猜测。";
        }
        if (issues.contains("citation_missing")) {
            return "回答没有提供可追溯引用，系统拒绝将其标记为可信答案。";
        }
        if (issues.contains("independent_verification_missing")) {
            return "回答尚未经过独立事实校验，系统拒绝直接展示。";
        }
        return "回答未通过事实一致性检查，系统已停止展示。";
    }

    private Set<String> sourceIds(List<Map<String, Object>> sources) {
        Set<String> result = new LinkedHashSet<>();
        if (sources == null) {
            return result;
        }
        for (Map<String, Object> source : sources) {
            String sourceId = stringValue(source.get("sourceId"));
            if (StringUtils.hasText(sourceId)) {
                result.add(sourceId);
            }
        }
        return result;
    }

    private Set<String> citationIds(Map<String, Object> agentResult) {
        Set<String> result = new LinkedHashSet<>();
        Object value = firstNonNull(
                agentResult.get("citations"),
                agentResult.get("sources"),
                agentResult.get("references")
        );
        if (value instanceof Collection<?> collection) {
            for (Object item : collection) {
                if (item instanceof Map<?, ?> map) {
                    String sourceId = stringValue(firstNonNull(map.get("sourceId"), map.get("id")));
                    if (StringUtils.hasText(sourceId)) {
                        result.add(sourceId);
                    }
                } else {
                    String sourceId = stringValue(item);
                    if (StringUtils.hasText(sourceId)) {
                        result.add(sourceId);
                    }
                }
            }
        }
        return result;
    }

    private Object firstNonNull(Object... values) {
        for (Object value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapValue(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, item) -> result.put(String.valueOf(key), item));
        return result;
    }

    private double confidence(Object value) {
        try {
            double parsed = value instanceof Number number
                    ? number.doubleValue()
                    : Double.parseDouble(stringValue(value));
            if (parsed > 1 && parsed <= 100) {
                parsed /= 100;
            }
            return Math.max(0, Math.min(1, parsed));
        } catch (Exception ignored) {
            return 0;
        }
    }

    private boolean booleanValue(Object value) {
        return value instanceof Boolean flag
                ? flag
                : "true".equalsIgnoreCase(stringValue(value));
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    public record TrustResult(
            boolean passed,
            String status,
            double score,
            double confidence,
            List<String> citationIds,
            List<String> issues,
            String message
    ) {
        public Map<String, Object> toMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("passed", passed);
            result.put("status", status);
            result.put("score", score);
            result.put("confidence", confidence);
            result.put("citationIds", citationIds);
            result.put("issues", issues);
            result.put("message", message);
            return result;
        }
    }
}
