package com.a3.multi_agent_backend.agent.retrieval;

import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog.Course;
import com.a3.multi_agent_backend.mapper.CourseKnowledgePointMapper;
import com.a3.multi_agent_backend.model.entity.CourseKnowledgePoint;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class Bm25CourseRetrieval {
    private static final int MAX_POINTS = 2_000;
    private static final int MAX_HITS = 5;
    private static final int MAX_EXCERPT = 1_000;
    static final String KNOWLEDGE_POINT_PREFIX = "knowledge-point:";
    private static final double K1 = 1.2;
    private static final double B = 0.75;
    private static final Pattern WORD = Pattern.compile("\\p{IsHan}+|[\\p{L}\\p{N}&&[^\\p{IsHan}]]+");
    private static final Set<String> QUESTION_WORDS = Set.of("什么", "如何", "怎么", "请问", "请解", "一下", "为什");

    private final CourseKnowledgePointMapper points;
    private final int hanNgram;

    public Bm25CourseRetrieval(CourseKnowledgePointMapper points,
                               @Value("${agent.native.qa.han-ngram:2}") int hanNgram) {
        if (hanNgram < 1 || hanNgram > 2) {
            throw new IllegalArgumentException("agent.native.qa.han-ngram must be 1 or 2");
        }
        this.points = points;
        this.hanNgram = hanNgram;
    }

    public List<Evidence> search(Course course, String query) {
        Set<String> terms = frequencies(query).keySet();
        if (terms.isEmpty()) {
            return List.of();
        }
        var rows = points.selectList(inCourse(course).orderByAsc(CourseKnowledgePoint::getId)
                .last("LIMIT " + (MAX_POINTS + 1)));
        if (rows.size() > MAX_POINTS) {
            throw new IllegalStateException("Course corpus exceeds the local retrieval limit");
        }
        List<Document> documents = new ArrayList<>();
        Map<String, Integer> documentFrequency = new HashMap<>();
        for (CourseKnowledgePoint row : rows) {
            if (row.getSummary() == null || row.getSummary().isBlank()) {
                continue;
            }
            Map<String, Integer> frequencies = frequencies(text(row.getName()) + " " + row.getSummary());
            int length = frequencies.values().stream().mapToInt(Integer::intValue).sum();
            if (length > 0) {
                documents.add(new Document(row, frequencies, length));
                frequencies.keySet().forEach(term -> documentFrequency.merge(term, 1, Integer::sum));
            }
        }
        double average = documents.stream().mapToInt(Document::length).average().orElse(1);
        Map<String, Evidence> hits = new LinkedHashMap<>();
        documents.stream()
                .map(document -> snapshot(course, document.row(), score(document, terms, documentFrequency,
                        documents.size(), average)))
                .filter(evidence -> evidence.score() > 0)
                .sorted(Comparator.comparingDouble(Evidence::score).reversed().thenComparing(Evidence::rowId))
                .forEach(evidence -> hits.putIfAbsent(evidence.sourceId(), evidence));
        return hits.values().stream().limit(MAX_HITS).toList();
    }

    /** Rereads the evidence considered by the verifier before publication. */
    public boolean stillCurrent(Course course, Collection<Evidence> evidence) {
        if (evidence.isEmpty()) {
            return false;
        }
        var ids = evidence.stream().map(Evidence::rowId).toList();
        var current = points.selectList(inCourse(course).in(CourseKnowledgePoint::getId, ids)).stream()
                .collect(Collectors.toMap(CourseKnowledgePoint::getId, row -> row));
        return evidence.stream().allMatch(source -> {
            CourseKnowledgePoint row = current.get(source.rowId());
            return row != null && Objects.equals(source, snapshot(course, row, source.score()));
        });
    }

    Map<String, List<CurrentCitation>> currentCitations(Course course, Set<String> sourceIds) {
        if (sourceIds.isEmpty()) {
            return Map.of();
        }
        var identifiers = sourceIds.stream().map(id -> id.substring(KNOWLEDGE_POINT_PREFIX.length())).toList();
        var numericIds = new ArrayList<Long>();
        for (String identifier : identifiers) {
            try {
                long id = Long.parseLong(identifier);
                if (id > 0) {
                    numericIds.add(id);
                }
            } catch (NumberFormatException ignored) {
                // The business identifier need not be numeric.
            }
        }
        var query = inCourse(course).and(scope -> {
            scope.in(CourseKnowledgePoint::getKnowledgePointId, identifiers);
            if (!numericIds.isEmpty()) {
                scope.or().in(CourseKnowledgePoint::getId, numericIds);
            }
        });
        return points.selectList(query).stream()
                .map(row -> new CurrentCitation(snapshot(course, row, 0), text(row.getSummary())))
                .filter(citation -> sourceIds.contains(citation.evidence().sourceId()))
                .collect(Collectors.groupingBy(citation -> citation.evidence().sourceId()));
    }

    private LambdaQueryWrapper<CourseKnowledgePoint> inCourse(Course course) {
        return new LambdaQueryWrapper<CourseKnowledgePoint>()
                .select(CourseKnowledgePoint::getId, CourseKnowledgePoint::getKnowledgePointId,
                        CourseKnowledgePoint::getName, CourseKnowledgePoint::getSummary,
                        CourseKnowledgePoint::getChapterNo, CourseKnowledgePoint::getChapterTitle)
                .eq(CourseKnowledgePoint::getCourseName, course.courseName())
                .eq(CourseKnowledgePoint::getCourseVersion, course.courseVersion());
    }

    private Map<String, Integer> frequencies(String input) {
        Map<String, Integer> result = new LinkedHashMap<>();
        var matcher = WORD.matcher(Normalizer.normalize(text(input), Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String token = matcher.group();
            if (Character.UnicodeScript.of(token.codePointAt(0)) == Character.UnicodeScript.HAN) {
                int[] codePoints = token.codePoints().toArray();
                int size = Math.min(hanNgram, codePoints.length);
                for (int i = 0; i <= codePoints.length - size; i++) {
                    addTerm(result, new String(codePoints, i, size));
                }
            } else {
                addTerm(result, token);
            }
        }
        return result;
    }

    private static void addTerm(Map<String, Integer> terms, String term) {
        if (!QUESTION_WORDS.contains(term)) {
            terms.merge(term, 1, Integer::sum);
        }
    }

    private static double score(Document doc, Set<String> terms, Map<String, Integer> documentFrequency,
                                int corpusSize, double averageLength) {
        double total = 0;
        for (String term : terms) {
            int frequency = doc.frequencies().getOrDefault(term, 0);
            if (frequency > 0) {
                int df = documentFrequency.get(term);
                double idf = Math.log1p((corpusSize - df + 0.5) / (df + 0.5));
                total += idf * frequency * (K1 + 1)
                        / (frequency + K1 * (1 - B + B * doc.length() / averageLength));
            }
        }
        return total;
    }

    private static Evidence snapshot(Course course, CourseKnowledgePoint row, double score) {
        String content = text(row.getSummary());
        int length = content.codePointCount(0, content.length());
        String excerpt = length <= MAX_EXCERPT ? content : content.substring(0, content.offsetByCodePoints(0, MAX_EXCERPT));
        String id = text(row.getKnowledgePointId());
        return new Evidence(row.getId(), KNOWLEDGE_POINT_PREFIX + (id.isEmpty() ? row.getId() : id),
                course.courseName(), course.courseVersion(), row.getChapterNo(), text(row.getChapterTitle()),
                text(row.getName()), excerpt, sha256(content), score);
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }

    public static String sha256(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private record Document(CourseKnowledgePoint row, Map<String, Integer> frequencies, int length) {
    }

    public record Evidence(long rowId, String sourceId, String courseName, String courseVersion, Integer chapterNo,
                           String chapterTitle, String title, String excerpt, String contentHash, double score) {
    }

    record CurrentCitation(Evidence evidence, String text) {
    }
}
