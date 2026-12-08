package com.a3.multi_agent_backend.agent.verification;

import java.util.List;
import java.util.Map;

/** The same answer envelope is stored by the worker and exposed by chat and run APIs. */
public record QaAnswer(String answer, String answerSource, String answerStatus, String answerErrorCode,
                       String materialStatus, String credentialProblem, List<Map<String, Object>> citations,
                       Map<String, Object> trust) {
    public static QaAnswer unavailable(String answer, String code, String materialStatus, String credentialProblem) {
        return new QaAnswer(answer, null, "UNAVAILABLE", code, materialStatus, credentialProblem, List.of(),
                Map.of("passed", false, "reason", code, "modelCalls", 0));
    }

    public static QaAnswer cancelled() {
        return new QaAnswer("已取消答疑。", null, "CANCELLED", "CANCELLED", null, null, List.of(),
                Map.of("passed", false, "reason", "CANCELLED"));
    }
}
