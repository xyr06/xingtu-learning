package com.a3.multi_agent_backend.agent.planning;

import com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog.Course;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.service.ArticleService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class StudyResourceExtensions {
    static final String MIND_MAP = "KNOWLEDGE_MIND_MAP";
    static final String READING = "EXTENDED_READING";
    private final JdbcTemplate jdbc;
    private final StudyPlanDetails details;
    private final PublicCourseCatalog courses;
    private final ArticleService articles;

    public StudyResourceExtensions(JdbcTemplate jdbc, StudyPlanDetails details, PublicCourseCatalog courses,
                                   ArticleService articles) {
        this.jdbc = jdbc;
        this.details = details;
        this.courses = courses;
        this.articles = articles;
    }

    Map<String, Object> mindMap(Course course, String focus, Map<String, StudyPlanDetails.ResourceRef> catalog) {
        var relations = jdbc.query("""
                SELECT knowledge_point_name, prerequisite_name FROM knowledge_prerequisite
                WHERE course_name=? AND course_version=?
                  AND (knowledge_point_name=? OR prerequisite_name=?) ORDER BY id LIMIT 12
                """, (rs, row) -> new Relation(rs.getString(2), rs.getString(1)), course.courseName(), course.courseVersion(),
                focus, focus);
        var nodes = new LinkedHashMap<String, Map<String, Object>>();
        nodes.put(focus, node(course, catalog.get(focus).id()));
        List<Map<String, Object>> edges = new ArrayList<>();
        for (var relation : relations) {
            if (!catalog.containsKey(relation.from()) || !catalog.containsKey(relation.to()) || relation.from().equals(relation.to())) continue;
            String neighbor = focus.equals(relation.from()) ? relation.to() : relation.from();
            if (nodes.size() >= 6 && !nodes.containsKey(neighbor)) continue;
            nodes.computeIfAbsent(neighbor, key -> node(course, catalog.get(key).id()));
            edges.add(Map.of("from", nodes.get(relation.from()).get("id"), "to", nodes.get(relation.to()).get("id"),
                    "relation", "PREREQUISITE"));
        }
        var root = nodes.get(focus);
        boolean verified = !edges.isEmpty();
        List<String> lines = verified ? List.of("先看箭头起点，再学习箭头终点。点开各知识点核对课程出处。")
                : List.of(root.get("summary").toString());
        Map<String, Object> graph = Map.of("rootNodeId", root.get("id"), "nodes", List.copyOf(nodes.values()), "edges", edges,
                "status", verified ? "VERIFIED_RELATIONS" : "TOPIC_STRUCTURE");
        return Map.of("kind", MIND_MAP, "title", focus + "思维导图", "graph", graph,
                "sections", List.of(section(verified ? "课程先修关系" : "主题结构 · 当前无已核验关系", lines)));
    }

    Map<String, Object> reading(String focus, String goal, Map<String, Object> source) {
        var names = new ArrayList<String>();
        names.add(focus);
        if ("TCP连接管理".equals(focus)) names.add("三次握手");
        if ("DNS域名解析".equals(focus)) names.add("DNS缓存");
        var matches = List.copyOf(names);
        String alternate = matches.get(matches.size() - 1);
        var published = jdbc.queryForList("""
                SELECT article_id articleId, title, content FROM article
                WHERE LOCATE(?, title)>0 OR LOCATE(?, content)>0
                   OR LOCATE(?, title)>0 OR LOCATE(?, content)>0
                ORDER BY update_time DESC, article_id LIMIT 12
                """, focus, focus, alternate, alternate);
        var candidate = published.stream().filter(article -> article.get("content") instanceof String content && !content.isBlank())
                .max(Comparator.comparingInt(article -> matches.stream().anyMatch(text -> article.get("title").toString().contains(text)) ? 1 : 0));
        List<Map<String, Object>> steps = new ArrayList<>();
        steps.add(Map.of("kind", "COURSE_SUMMARY", "title", focus, "reason", "当前路径的可核验知识点，先建立概念。",
                "source", source));
        candidate.ifPresent(article -> steps.add(Map.of("kind", "PUBLISHED_ARTICLE", "title", article.get("title"),
                "articleId", article.get("articleId"), "reason", "已发布内容明确提及当前课程主题，读后与课内摘要对照。",
                "hash", articleHash(article))));
        return Map.of("kind", READING, "title", focus + "拓展阅读",
                "readingStatus", candidate.isPresent() ? "MATCHED_ARTICLE" : "COURSE_ONLY", "readingOrder", steps,
                "sections", List.of(section("阅读顺序", candidate.isPresent()
                                ? List.of("先读课程摘要，再打开匹配文章。", "比较两份资料对当前学习主题的解释。")
                                : List.of("暂未匹配到合适的已发布文章。阅读当前课程摘要，再完成自检。")),
                        section("自检", List.of("结合学习目标「" + goal + "」，用自己的话解释「" + focus + "」。",
                                "写出一条能由所读资料支持的结论，再写出一个尚待核对的问题。"))));
    }

    boolean valid(JsonNode item) {
        try {
            return switch (item.path("kind").asText()) {
                case MIND_MAP -> validGraph(item.path("graph"));
                case READING -> validReading(item.path("readingOrder"));
                default -> true;
            };
        } catch (BusinessException unavailable) {
            return false;
        }
    }

    private boolean validGraph(JsonNode graph) {
        var nodes = graph.path("nodes");
        var edges = graph.path("edges");
        if (!nodes.isArray() || nodes.isEmpty() || nodes.size() > 6 || !edges.isArray()) return false;
        var byId = new LinkedHashMap<String, JsonNode>();
        for (var node : nodes) {
            if (!validCourseSource(node) || !node.path("id").asText().equals(Long.toString(node.path("resourceId").asLong()))
                    || byId.putIfAbsent(node.path("id").asText(), node) != null) return false;
        }
        String root = graph.path("rootNodeId").asText();
        if (!byId.containsKey(root)) return false;
        var rootSource = byId.get(root);
        var course = courses.require(rootSource.path("courseId").asLong());
        if (nodes.size() == 1) return edges.isEmpty() && "TOPIC_STRUCTURE".equals(graph.path("status").asText());
        if (edges.size() != nodes.size() - 1 || !"VERIFIED_RELATIONS".equals(graph.path("status").asText())) return false;
        var neighbors = new HashSet<String>();
        for (var edge : edges) {
            String from = edge.path("from").asText();
            String to = edge.path("to").asText();
            if (from.equals(to) || !byId.containsKey(from) || !byId.containsKey(to)
                    || !edge.path("relation").asText().equals("PREREQUISITE")
                    || !(root.equals(from) || root.equals(to)) || !neighbors.add(root.equals(from) ? to : from)) return false;
            var fromNode = byId.get(from);
            var toNode = byId.get(to);
            if (fromNode.path("courseId").asLong() != course.id() || toNode.path("courseId").asLong() != course.id()) return false;
            if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM knowledge_prerequisite WHERE course_name=? AND course_version=?
                      AND prerequisite_name=? AND knowledge_point_name=?)
                    """, Boolean.class, course.courseName(), course.courseVersion(), fromNode.path("title").asText(),
                    toNode.path("title").asText()))) return false;
        }
        return true;
    }

    private boolean validReading(JsonNode steps) {
        if (!steps.isArray() || steps.isEmpty() || steps.size() > 2 || !validCourseSource(steps.path(0).path("source"))) return false;
        if (steps.size() == 1) return true;
        var ref = steps.path(1);
        if (!"PUBLISHED_ARTICLE".equals(ref.path("kind").asText())) return false;
        var current = articles.getArticle(ref.path("articleId").asText());
        return ref.path("hash").asText().equals(articleHash(current));
    }

    private boolean validCourseSource(JsonNode ref) {
        var course = courses.require(ref.path("courseId").asLong());
        if (!course.courseVersion().equals(ref.path("courseVersion").asText())) return false;
        var item = details.resource(course, ref.path("resourceId").asLong());
        return item.get("title").equals(ref.path("title").asText())
                && Bm25CourseRetrieval.sha256(item.get("summary").toString()).equals(ref.path("contentHash").asText());
    }

    private Map<String, Object> node(Course course, long id) {
        var resource = details.resource(course, id);
        String summary = resource.get("summary").toString();
        return Map.of("id", Long.toString(id), "courseId", course.id(), "courseVersion", course.courseVersion(),
                "resourceId", id, "title", resource.get("title"), "summary", summary, "contentHash", Bm25CourseRetrieval.sha256(summary));
    }

    private static String articleHash(Map<String, Object> article) {
        return Bm25CourseRetrieval.sha256(article.get("title") + "\n" + article.get("content"));
    }

    private static Map<String, Object> section(String label, List<String> lines) {
        return Map.of("label", label, "lines", lines);
    }

    private record Relation(String from, String to) {}
}
