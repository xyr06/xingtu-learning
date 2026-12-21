package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.mapper.CourseKnowledgePointMapper;
import com.a3.multi_agent_backend.model.entity.CourseKnowledgePoint;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Retrieves small, traceable evidence snippets from the local course knowledge base. */
@Service
public class CourseEvidenceService {

    private static final int MAX_CANDIDATES = 200;
    private static final int DEFAULT_LIMIT = 8;

    private final CourseKnowledgePointMapper knowledgePointMapper;

    public CourseEvidenceService(CourseKnowledgePointMapper knowledgePointMapper) {
        this.knowledgePointMapper = knowledgePointMapper;
    }

    public List<Map<String, Object>> retrieve(String courseName,
                                               String courseVersion,
                                               String question) {
        return retrieve(courseName, courseVersion, question, DEFAULT_LIMIT);
    }

    public List<Map<String, Object>> retrieve(String courseName,
                                               String courseVersion,
                                               String question,
                                               int limit) {
        if (!StringUtils.hasText(courseName) || !StringUtils.hasText(question)) {
            return List.of();
        }
        List<CourseKnowledgePoint> candidates = knowledgePointMapper.selectList(
                new LambdaQueryWrapper<CourseKnowledgePoint>()
                        .eq(CourseKnowledgePoint::getCourseName, courseName.trim())
                        .eq(StringUtils.hasText(courseVersion), CourseKnowledgePoint::getCourseVersion, courseVersion)
                        .last("LIMIT " + MAX_CANDIDATES)
        );
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }

        String normalizedQuestion = normalize(question);
        Set<String> questionUnits = searchUnits(normalizedQuestion);
        int safeLimit = Math.max(1, Math.min(20, limit));

        return candidates.stream()
                .map(point -> new ScoredPoint(point, score(point, normalizedQuestion, questionUnits)))
                .filter(item -> item.score() > 0)
                .sorted(Comparator.comparingInt(ScoredPoint::score).reversed()
                        .thenComparing(item -> item.point().getChapterNo(), Comparator.nullsLast(Integer::compareTo)))
                .limit(safeLimit)
                .map(item -> toEvidence(item.point()))
                .toList();
    }

    private int score(CourseKnowledgePoint point, String question, Set<String> questionUnits) {
        String name = normalize(point.getName());
        String summary = normalize(point.getSummary());
        String chapter = normalize(point.getChapterTitle());
        int score = 0;
        if (StringUtils.hasText(name) && question.contains(name)) {
            score += 20;
        }
        for (String unit : searchUnits(name)) {
            if (questionUnits.contains(unit) || question.contains(unit)) {
                score += unit.length() >= 3 ? 4 : 2;
            }
        }
        for (String unit : questionUnits) {
            if (unit.length() >= 2 && (summary.contains(unit) || chapter.contains(unit))) {
                score += 1;
            }
        }
        return score;
    }

    private Map<String, Object> toEvidence(CourseKnowledgePoint point) {
        Map<String, Object> source = new LinkedHashMap<>();
        String pointId = StringUtils.hasText(point.getKnowledgePointId())
                ? point.getKnowledgePointId()
                : String.valueOf(point.getId());
        source.put("sourceId", "knowledge-point:" + pointId);
        source.put("sourceType", "course_knowledge_point");
        source.put("courseName", point.getCourseName());
        source.put("courseVersion", point.getCourseVersion());
        source.put("chapterNo", point.getChapterNo());
        source.put("chapterTitle", value(point.getChapterTitle()));
        source.put("title", value(point.getName()));
        source.put("content", value(point.getSummary()));
        source.put("commonMistakes", value(point.getCommonMistakes()));
        return source;
    }

    private Set<String> searchUnits(String text) {
        Set<String> units = new LinkedHashSet<>();
        if (!StringUtils.hasText(text)) {
            return units;
        }
        for (String token : text.split("[^\\p{L}\\p{N}]+")) {
            if (token.length() >= 2) {
                units.add(token);
            }
            if (token.matches(".*[\\u4e00-\\u9fff].*") && token.length() > 2) {
                for (int i = 0; i < token.length() - 1; i++) {
                    units.add(token.substring(i, i + 2));
                }
            }
        }
        return units;
    }

    private String normalize(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).trim();
    }

    private String value(String text) {
        return text == null ? "" : text;
    }

    private record ScoredPoint(CourseKnowledgePoint point, int score) {
    }
}
