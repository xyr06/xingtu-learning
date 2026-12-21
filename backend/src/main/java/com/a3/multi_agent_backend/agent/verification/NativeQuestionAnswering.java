package com.a3.multi_agent_backend.agent.verification;

import com.a3.multi_agent_backend.agent.RunControl;
import com.a3.multi_agent_backend.agent.credential.AgentRunModels;
import com.a3.multi_agent_backend.agent.material.AgentMaterialRetrieval;
import com.a3.multi_agent_backend.agent.material.MaterialSearchResult;
import com.a3.multi_agent_backend.agent.material.MaterialSearchResult.Hit;
import com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog.Course;
import com.a3.multi_agent_backend.agent.verification.VerifiedCourseQa.Result;
import com.a3.multi_agent_backend.agent.verification.VerifiedCourseQa.Source;
import com.a3.multi_agent_backend.agent.verification.VerifiedCourseQa.Stage;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

@Service
public class NativeQuestionAnswering {
    private static final Set<String> MISS = Set.of("NO_EVIDENCE", "INSUFFICIENT_EVIDENCE");
    private static final Set<String> FAILURES = Set.of("MODEL_NOT_CONFIGURED", "MODEL_UNAVAILABLE", "INVALID_MODEL_RESPONSE", "MODEL_TIMEOUT",
            "MODEL_UNAUTHORIZED", "MODEL_RATE_LIMITED", "MODEL_UNREACHABLE", "MODEL_FAILED", "DEADLINE_EXCEEDED");
    private final AgentMaterialRetrieval materials;
    private final AgentRunModels models;
    private final PublicCourseCatalog catalog;
    private final Bm25CourseRetrieval courseRetrieval;
    private final VerifiedCourseQa verifier;
    private final QaCitationAccess citationAccess;

    public NativeQuestionAnswering(AgentMaterialRetrieval materials,
                                   AgentRunModels models,
                                   PublicCourseCatalog catalog, Bm25CourseRetrieval courseRetrieval,
                                   VerifiedCourseQa verifier, QaCitationAccess citationAccess) {
        this.materials = materials;
        this.models = models;
        this.catalog = catalog;
        this.courseRetrieval = courseRetrieval;
        this.verifier = verifier;
        this.citationAccess = citationAccess;
    }

    public QaAnswer answer(String owner, Course course, String question, String searchQuery, BooleanSupplier cancellation,
                           Consumer<Stage> progress) {
        var control = new RunControl(Duration.ofSeconds(110), cancellation);
        progress.accept(Stage.RETRIEVING);
        var retrieval = materials.searchForAnswer(owner, searchQuery, course == null ? null : course.courseName(), 5);
        var hits = retrieval.hits();
        String status = materialStatus(retrieval);
        if (control.isCancelled()) return QaAnswer.cancelled();

        var resolved = models.select(owner);
        var gateway = resolved.gateway();
        String problem = resolved.problem();
        if (gateway == null) {
            return "PROCESSING".equals(status) ? processing(0)
                    : QaAnswer.unavailable("星图模型服务尚未启用，请联系管理员。", "MODEL_NOT_CONFIGURED", status, problem);
        }

        int calls = 0;
        if (!hits.isEmpty()) {
            List<Source> sources = hits.stream().map(NativeQuestionAnswering::materialSource).toList();
            Result result = verifier.verify(question, sources, gateway, control, progress, () -> true, true);
            if (!MISS.contains(reason(result))) return verified(owner, result, "MATERIAL_LIBRARY", status, problem, calls);
            calls += modelCalls(result);
        }
        if (course != null) {
            var evidence = courseRetrieval.search(course, searchQuery);
            if (!evidence.isEmpty()) {
                Result result = verifier.verify(question, verifier.courseSources(course, evidence), gateway, control, progress,
                        () -> catalog.stillAvailable(course) && courseRetrieval.stillCurrent(course, evidence), true);
                if (!MISS.contains(reason(result))) return verified(owner, result, "COURSE_MATERIAL", status, problem, calls);
                calls += modelCalls(result);
            }
        }
        if ("PROCESSING".equals(status)) return processing(calls);

        Result result = verifier.independent(question, gateway, control, progress);
        String failure = reason(result);
        if ("INSUFFICIENT_EVIDENCE".equals(failure)) return insufficient(result, status, problem, calls);
        if (!failure.isEmpty()) return unavailable(result, status, problem, calls);
        var trust = trust(result, calls);
        trust.put("evidenceStatus", "INSUFFICIENT");
        return new QaAnswer(result.answer(), "MODEL_UNGROUNDED", "UNGROUNDED", null, status, problem, List.of(), trust);
    }

    private static String materialStatus(MaterialSearchResult result) {
        if (!result.hits().isEmpty()) return "AVAILABLE";
        if (result.processingMaterials() > 0) return "PROCESSING";
        if (result.readyMaterials() > 0) return "NO_MATCH";
        return result.failedMaterials() > 0 ? "FAILED" : "EMPTY";
    }

    private QaAnswer verified(String owner, Result result, String source, String status, String problem, int calls) {
        return switch (reason(result)) {
            case "" -> citationAccess.visible(owner, new QaAnswer(result.answer(), source,
                    Boolean.TRUE.equals(result.trust().get("partial")) ? "PARTIAL" : "SUPPORTED", null,
                    status, problem, result.citations(), trust(result, calls)));
            case "EVIDENCE_CONFLICT" -> new QaAnswer("当前资料对这个问题存在冲突，请核对不同版本或补充依据。",
                    source, "CONFLICT", "EVIDENCE_CONFLICT", status, problem, List.of(), trust(result, calls));
            case "EVIDENCE_CHANGED" -> new QaAnswer("答疑期间资料已变化，请重新提问。", null, "WITHDRAWN",
                    "EVIDENCE_CHANGED", status, problem, List.of(), trust(result, calls));
            case "ANSWER_INCOMPLETE", "CLAIM_VERIFICATION_FAILED" -> insufficient(result, status, problem, calls);
            default -> unavailable(result, status, problem, calls);
        };
    }

    private static QaAnswer insufficient(Result result, String materialStatus, String problem, int calls) {
        return new QaAnswer(result.answer(), null, "INSUFFICIENT", reason(result), materialStatus, problem,
                List.of(), trust(result, calls));
    }

    private static QaAnswer unavailable(Result result, String status, String problem, int calls) {
        String code = reason(result);
        if ("CANCELLED".equals(code)) return QaAnswer.cancelled();
        String message = switch (code) {
            case "MODEL_UNAUTHORIZED" -> "星图模型服务认证失败，请联系管理员。";
            case "MODEL_UNAVAILABLE" -> "当前部署的模型暂不可用，请联系管理员。";
            case "MODEL_RATE_LIMITED" -> "星图模型服务请求过多，请稍后重试。";
            case "MODEL_UNREACHABLE" -> "暂时无法连接星图模型服务，请稍后重试。";
            case "MODEL_TIMEOUT", "DEADLINE_EXCEEDED" -> "模型响应超时，可以稍后重试。";
            default -> "课程答疑暂时无法完成核验，请稍后重试。";
        };
        return new QaAnswer(message, null, "UNAVAILABLE", FAILURES.contains(code) ? code : "MODEL_FAILED",
                status, problem, List.of(), trust(result, calls));
    }

    private static QaAnswer processing(int calls) {
        return new QaAnswer("相关资料正在处理中，可在索引就绪后重新提问。", null, "PROCESSING", "MATERIAL_PROCESSING",
                "PROCESSING", null, List.of(), Map.of("passed", false, "reason", "MATERIAL_PROCESSING", "modelCalls", calls));
    }

    private static Source materialSource(Hit hit) {
        var citation = new LinkedHashMap<String, Object>();
        citation.put("sourceId", hit.sourceId());
        citation.put("sourceType", "material_segment");
        citation.put("title", hit.materialTitle());
        citation.put("locator", hit.locator());
        citation.put("excerpt", hit.text());
        citation.put("materialId", hit.materialId());
        citation.put("version", hit.version());
        citation.put("segmentId", hit.segmentId());
        citation.put("contentHash", hit.contentHash());
        return new Source(hit.sourceId(), hit.materialTitle(), hit.text(), citation);
    }

    private static int modelCalls(Result result) {
        return ((Number) result.trust().getOrDefault("modelCalls", 0)).intValue();
    }

    private static Map<String, Object> trust(Result result, int previousCalls) {
        var trust = new LinkedHashMap<>(result.trust());
        trust.put("modelCalls", previousCalls + modelCalls(result));
        return trust;
    }

    private static String reason(Result result) {
        return String.valueOf(result.trust().getOrDefault("reason", ""));
    }
}
