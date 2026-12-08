package com.a3.multi_agent_backend.agent.retrieval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Rechecks persisted course answers against the currently public corpus. */
@Service
public class CourseCitationAccess {
    public static final String WITHHELD = "原答复所用的课程资料已更新、下架或无法核对。请重新提问。";
    private static final int MAX_CITATIONS = 20;
    private static final Pattern CONTENT_HASH = Pattern.compile("[a-f0-9]{64}");
    private final PublicCourseCatalog catalog;
    private final Bm25CourseRetrieval retrieval;
    private final ObjectMapper json;

    public CourseCitationAccess(PublicCourseCatalog catalog, Bm25CourseRetrieval retrieval, ObjectMapper json) {
        this.catalog = catalog;
        this.retrieval = retrieval;
        this.json = json;
    }

    public JsonNode visibleRunResult(JsonNode result) {
        if (result == null || !result.has("citations")) {
            return result;
        }
        var citations = result.path("citations");
        if ((citations.isArray() && citations.isEmpty()) || withheldAnswers(Map.of("run", citations)).isEmpty()) {
            return result;
        }
        var visible = json.createObjectNode().put("answer", WITHHELD);
        visible.putObject("trust").put("passed", false).put("reason", "EVIDENCE_CHANGED");
        visible.putArray("citations");
        return visible;
    }

    /** Returns the message IDs that cannot be served. Work is batched by course and version. */
    public Set<String> withheldAnswers(Map<String, ?> answers) {
        var withheld = new HashSet<String>();
        var references = new HashMap<CourseVersion, List<ReferencedCitation>>();
        answers.forEach((id, citations) -> {
            var nodes = json.valueToTree(citations);
            if (!nodes.isArray() || nodes.isEmpty() || nodes.size() > MAX_CITATIONS) {
                withheld.add(id);
                return;
            }
            for (JsonNode node : nodes) {
                var citation = readCitation(node);
                if (citation == null) {
                    withheld.add(id);
                } else {
                    references.computeIfAbsent(citation.course(), ignored -> new ArrayList<>())
                            .add(new ReferencedCitation(id, citation));
                }
            }
        });
        references.forEach((scope, entries) -> {
            var course = catalog.findCurrent(scope.name(), scope.version());
            if (course == null || !scope.name().equals(course.courseName()) || !scope.version().equals(course.courseVersion())) {
                entries.forEach(entry -> withheld.add(entry.answerId()));
                return;
            }
            var sourceIds = new HashSet<String>();
            entries.forEach(entry -> sourceIds.add(entry.citation().sourceId()));
            var sources = retrieval.currentCitations(course, sourceIds);
            for (var entry : entries) {
                Snapshot citation = entry.citation();
                var candidates = sources.getOrDefault(citation.sourceId(), List.of());
                if ((citation.courseId() != null && citation.courseId() != course.id())
                        || candidates.stream().filter(citation::matches).count() != 1) {
                    withheld.add(entry.answerId());
                }
            }
        });
        return withheld;
    }

    /** Reuse the public course/version/knowledge-point entry and its snapshot validation. */
    public Map<String, Object> source(JsonNode node) {
        var snapshot = readCitation(node);
        if (snapshot == null) return Map.of("status", "INVALID_REQUEST", "message", "旧引用缺少课程定位，请重新提问。");
        var course = catalog.findCurrent(snapshot.course().name(), snapshot.course().version());
        if (course == null) return Map.of("status", "EVIDENCE_CHANGED", "message", WITHHELD);
        var current = retrieval.currentCitations(course, Set.of(snapshot.sourceId()))
                .getOrDefault(snapshot.sourceId(), List.of()).stream().filter(snapshot::matches).toList();
        if (snapshot.courseId() != null && snapshot.courseId() != course.id() || current.size() != 1
                || !catalog.stillAvailable(course)) return Map.of("status", "EVIDENCE_CHANGED", "message", WITHHELD);
        var source = new java.util.LinkedHashMap<String, Object>();
        source.put("courseId", course.id()); source.put("courseName", course.courseName());
        source.put("courseVersion", course.courseVersion()); source.put("sourceId", snapshot.sourceId());
        source.put("title", snapshot.title()); source.put("locator", snapshot.chapterTitle());
        source.put("chapterNo", snapshot.chapterNo()); source.put("text", current.get(0).text());
        source.put("contentHash", snapshot.hash());
        return Map.of("status", "VALID", "source", source);
    }

    private static Snapshot readCitation(JsonNode node) {
        String name = node.path("courseName").asText("");
        String version = node.path("courseVersion").asText("");
        String sourceId = node.path("sourceId").asText("");
        String hash = node.path("contentHash").asText("");
        String excerpt = node.path("excerpt").asText("");
        JsonNode graphId = node.path("courseId");
        JsonNode chapter = node.path("chapterNo");
        if (!"course_knowledge_point".equals(node.path("sourceType").asText()) || name.isBlank() || version.isBlank()
                || !sourceId.startsWith(Bm25CourseRetrieval.KNOWLEDGE_POINT_PREFIX)
                || sourceId.length() <= Bm25CourseRetrieval.KNOWLEDGE_POINT_PREFIX.length()
                || !CONTENT_HASH.matcher(hash).matches() || excerpt.isBlank()
                || (!graphId.isMissingNode() && (!graphId.isIntegralNumber() || !graphId.canConvertToLong()))
                || (!chapter.isNull() && (!chapter.isIntegralNumber() || !chapter.canConvertToInt()))
                || !node.path("title").isTextual() || !node.path("chapterTitle").isTextual()) {
            return null;
        }
        return new Snapshot(new CourseVersion(name, version), graphId.isMissingNode() ? null : graphId.longValue(),
                sourceId, hash, excerpt, chapter.isNull() ? null : chapter.intValue(),
                node.path("chapterTitle").textValue(), node.path("title").textValue());
    }

    private record CourseVersion(String name, String version) {
    }

    private record ReferencedCitation(String answerId, Snapshot citation) {
    }

    private record Snapshot(CourseVersion course, Long courseId, String sourceId, String hash, String excerpt,
                            Integer chapterNo, String chapterTitle, String title) {
        boolean matches(Bm25CourseRetrieval.CurrentCitation current) {
            var evidence = current.evidence();
            return hash.equals(evidence.contentHash()) && title.equals(evidence.title())
                    && chapterTitle.equals(evidence.chapterTitle()) && Objects.equals(chapterNo, evidence.chapterNo())
                    && current.text().contains(excerpt);
        }
    }
}
