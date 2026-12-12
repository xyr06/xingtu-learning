package com.a3.multi_agent_backend.config;

import com.a3.multi_agent_backend.service.QuestionPlatformService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Original, non-user sample content; only added in the local demo profile.
 *
 * <p>初始化必须可重复执行：空库启动即得到完整目录与题库；已存在的旧库只补齐缺失记录，
 * 不覆盖已有用户数据、不重复插入题目。题目写入统一走
 * {@link QuestionPlatformService#seedDemoQuestions(String, String, List)}，按题集内内容哈希去重。</p>
 */
@Component
@Profile({"local", "dev", "demo"})
@Order(Ordered.LOWEST_PRECEDENCE)
public class DemoDataInitializer implements ApplicationRunner {
    /** 演示数据版本，交付与联调时用于确认星图侧看到的是同一批内置数据。 */
    public static final String DEMO_DATA_VERSION = "d8-2026.12";

    private static final String NETWORK_COURSE = "计算机网络";
    private static final String DATA_STRUCTURES_COURSE = "数据结构";
    /** 内置目录台账：目录版本记录键与文章条目键前缀。 */
    private static final String CATALOG_LEDGER_KEY = "catalog";
    private static final String ARTICLE_LEDGER_PREFIX = "article:";
    /** 显式重置标记：独立演示环境需要恢复默认内容时写这一行，消费一次后失效。 */
    private static final String RESET_LEDGER_KEY = "reset-catalog";
    /**
     * 人工声明的「本库早就有内置目录」。用于无法从剩余数据判定历史的旧库：
     * 写入 state=declared_present 后，缺失的内置文章一律按「已撤回」处理，绝不重新发布。
     */
    private static final String PRESENCE_LEDGER_KEY = "catalog-presence";
    /** 人工确认恢复单篇：写入 state=requested 后重启，只重新发布该篇，消费一次后失效。 */
    private static final String RESTORE_LEDGER_PREFIX = "restore-article:";
    /** 旧库探测到的历史信号逐条记账，供审计「这份判定是怎么来的」。 */
    private static final String LEGACY_SIGNAL_PREFIX = "legacy-signal:";
    /** 目录表状态：本库由旧版本（D6 及更早）的演示目录迁移而来，而非本版本首次写入。 */
    private static final String CATALOG_STATE_ADOPTED_LEGACY = "adopted_legacy";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final QuestionPlatformService questions;

    public DemoDataInitializer(JdbcTemplate jdbc, ObjectMapper json, QuestionPlatformService questions) {
        this.jdbc = jdbc;
        this.json = json;
        this.questions = questions;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void run(ApplicationArguments args) throws Exception {
        seedCourseGraph("demo/course-knowledge.json", NETWORK_COURSE, "原创演示知识");
        seedCourseGraph("demo/course-knowledge-data-structures.json", DATA_STRUCTURES_COURSE, "原创演示知识 · D5");
        seedCourseRelations();
        seedPublicArticles();
        seedPublicQuestionSet("DEMO_NETWORK_BASICS", NETWORK_COURSE,
                "网络基础 · 原创演示题集", "comprehensive",
                "demo/question-set.json", "项目原创示例");
        seedPublicQuestionSet("DEMO_DS_BINARY_SEARCH", DATA_STRUCTURES_COURSE,
                "数据结构 · 二分查找专项演示题集", "special",
                "demo/question-set-data-structures.json", "项目原创示例 · D5");
        seedPublicQuestionSet("DEMO_NETWORK_TARGETED", NETWORK_COURSE,
                "计算机网络 · TCP 与 DNS 专项示例", "special",
                "demo/targeted-question-set.json", "项目原创示例 · D4");
        seedArticleAndVideo();
    }

    /**
     * 课程先修关系：按 (course_name, course_version, knowledge_point_name, prerequisite_name) 唯一键写入，
     * 重复执行不产生重复行，也不改动其它课程或用户自建的关系。
     */
    private void seedCourseRelations() throws Exception {
        Map<String, Object> manifest;
        try (var in = new ClassPathResource("demo/course-relations.json").getInputStream()) {
            manifest = json.readValue(in, new TypeReference<>() {});
        }
        for (Map<String, Object> relation : castMaps(manifest.get("relations"))) {
            jdbc.update("""
                    INSERT IGNORE INTO knowledge_prerequisite(course_name,course_version,knowledge_point_name,prerequisite_name,relation_type)
                    VALUES (?,?,?,?,?)
                    """, relation.get("courseName"),
                    String.valueOf(relation.getOrDefault("courseVersion", "v1")),
                    relation.get("knowledgePointName"), relation.get("prerequisiteName"),
                    String.valueOf(relation.getOrDefault("relationType", "prerequisite")));
        }
    }

    /**
     * 公开演示文章：按固定 article_id 写入，已存在则保留原样（不覆盖标题/正文/类型）。
     * 标题取 Markdown 首个一级标题，正文即整份 Markdown，便于星图按固定 ID 打开并核对内容哈希。
     *
     * <p>撤回持久性（D7，D8 补旧库边界）：用 {@code demo_seed_ledger} 记录「这份内置目录已经处理过哪些条目」。
     * 撤回在现行产品语义里就是删除 article 行，因此只要台账里已有该条目的记录，
     * 后续启动就不再补写——正常重启和旧库升级都不会把用户明确撤回的文章重新发布。</p>
     *
     * <p>D8 补的边界：D6 及更早的库没有 {@code demo_seed_ledger}，如果三篇内置文章被全部撤回，
     * 剩下一篇文章无法说明「这个库曾经发布过内置目录」。因此「目录曾经写过」的判据不再只看
     * {@code DEMO_C7_*} 文章，还包括**在本次启动之前**就已存在的同批演示数据信号
     * （演示题集、TCP/UDP 演示文章、演示视频；它们由本初始化器在文章之后写入，新空库启动时一定还不存在）。
     * 探测到的信号逐条写入 {@code legacy-signal:*} 台账行，判定结果写入 {@code catalog} 行的
     * {@value #CATALOG_STATE_ADOPTED_LEGACY} 状态，形成可审计的迁移记录。</p>
     *
     * <p>仍然无法判定（例如连演示题集也被清理）时，交人工确认入口，全部只用一张台账表，不改接口：</p>
     * <ul>
     *   <li>{@code catalog-presence = declared_present}：声明「本库早有内置目录」，缺失的内置文章按已撤回处理；</li>
     *   <li>{@code restore-article:&lt;id&gt; = requested}：人工确认恢复指定的一篇，重启后补写并消费该请求；</li>
     *   <li>{@code reset-catalog = requested}：整份目录一次性重置（独立演示环境）。</li>
     * </ul>
     */
    private void seedPublicArticles() throws Exception {
        Map<String, Object> manifest;
        try (var in = new ClassPathResource("demo/articles.json").getInputStream()) {
            manifest = json.readValue(in, new TypeReference<>() {});
        }
        String dataVersion = String.valueOf(manifest.getOrDefault("dataVersion", DEMO_DATA_VERSION));
        String appliedVersion = ledgerValue(CATALOG_LEDGER_KEY);
        // 独立演示环境的显式重置：插入 reset-catalog=requested 后重启，缺失的条目会被重新发布一次。
        boolean resetRequested = "requested".equals(ledgerState(RESET_LEDGER_KEY));
        if (resetRequested) {
            appliedVersion = null;
        }
        // 旧库历史信号：与 article 行无关，因此「三篇都撤回」的旧库同样能被识别。
        List<String> legacySignals = resetRequested ? List.of() : detectLegacyCatalogSignals();
        for (String signal : legacySignals) {
            recordLedgerKeepingState(LEGACY_SIGNAL_PREFIX + signal, "catalog", dataVersion, "detected");
        }
        boolean presenceDeclared = !resetRequested
                && "declared_present".equals(ledgerState(PRESENCE_LEDGER_KEY));
        // 「这份内置目录曾经写过」的判据：目录台账、人工声明、旧库信号，或库里仍有任一 DEMO_C7_* 文章。
        boolean catalogApplied = !resetRequested && (appliedVersion != null || presenceDeclared
                || !legacySignals.isEmpty() || countDemoC7Articles() > 0);
        boolean legacyAdopted = catalogApplied && appliedVersion == null;

        for (Map<String, Object> article : castMaps(manifest.get("articles"))) {
            String articleId = String.valueOf(article.get("articleId"));
            String seedKey = ARTICLE_LEDGER_PREFIX + articleId;
            // 人工确认恢复单篇：只对这一篇忽略台账，补写成功后消费请求。
            boolean restoreRequested = !resetRequested
                    && "requested".equals(ledgerState(RESTORE_LEDGER_PREFIX + articleId));
            if (!resetRequested && !restoreRequested && ledgerValue(seedKey) != null) {
                // 已处理过：要么正常插入过、要么用户撤回后被记账，一律不再补写。
                // 例外：显式重置（reset-catalog）或人工确认恢复（restore-article:<id>）。
                continue;
            }
            if (articleExists(articleId)) {
                recordLedger(seedKey, "article", dataVersion, "existing");
                consumeRestoreRequest(articleId, dataVersion);
                continue;
            }
            String introducedIn = String.valueOf(article.getOrDefault("introducedIn", dataVersion));
            boolean introducedByThisRelease = introducedIn.equals(dataVersion) && !dataVersion.equals(appliedVersion);
            if (catalogApplied && !introducedByThisRelease && !restoreRequested) {
                // 目录写过但这一条不在库里：视为用户已撤回，记账但保持不可访问。
                recordLedger(seedKey, "article", dataVersion, "withdrawn_assumed");
                continue;
            }
            String file = String.valueOf(article.get("file"));
            var resource = new ClassPathResource("demo/" + file);
            if (!resource.exists()) {
                continue;
            }
            String markdown;
            try (var in = resource.getInputStream()) {
                markdown = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            jdbc.update("""
                    INSERT IGNORE INTO article(article_id,article_no,title,content,type,image_url)
                    VALUES (?,?,?,?,?,NULL)
                    """, articleId, article.get("articleNo"),
                    articleTitle(String.valueOf(article.get("topic")), markdown),
                    markdown, article.get("type"));
            recordLedger(seedKey, "article", dataVersion,
                    restoreRequested ? "restored_manual" : "applied");
            consumeRestoreRequest(articleId, dataVersion);
        }
        // 状态保留首次判定的来源（applied / adopted_legacy），只刷新数据版本，便于审计「这个库是怎么来的」。
        recordLedgerKeepingState(CATALOG_LEDGER_KEY, "catalog", dataVersion,
                legacyAdopted ? CATALOG_STATE_ADOPTED_LEGACY : "applied");
        if (resetRequested) {
            // 重置请求是一次性的：消费后回到正常语义，避免每次重启都重新发布已撤回的内容。
            recordLedger(RESET_LEDGER_KEY, "catalog", dataVersion, "consumed");
        }
    }

    /**
     * 旧库历史信号：同批演示数据里**由本初始化器在文章之后写入**的条目。新空库启动到这一步时它们都还不存在，
     * 因此「存在」只能意味着上一次演示初始化已经跑过——即使三篇内置文章都已被撤回。
     */
    private List<String> detectLegacyCatalogSignals() {
        List<String> signals = new ArrayList<>();
        try {
            Integer questionSets = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM question_set
                    WHERE set_id IN ('DEMO_NETWORK_BASICS','DEMO_NETWORK_TARGETED','DEMO_DS_BINARY_SEARCH')
                    """, Integer.class);
            if (questionSets != null && questionSets > 0) {
                signals.add("question-set");
            }
            if (articleExists("DEMO_TRANSPORT_ARTICLE")) {
                signals.add("transport-article");
            }
            Integer video = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM learning_resource WHERE resource_id = 'DEMO_TRANSPORT_VIDEO'",
                    Integer.class);
            if (video != null && video > 0) {
                signals.add("demo-video");
            }
        } catch (org.springframework.dao.DataAccessException unavailable) {
            return List.of();
        }
        return signals;
    }

    private int countDemoC7Articles() {
        try {
            Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM article WHERE article_id LIKE 'DEMO\\_C7\\_%'", Integer.class);
            return count == null ? 0 : count;
        } catch (org.springframework.dao.DataAccessException unavailable) {
            return 0;
        }
    }

    private void consumeRestoreRequest(String articleId, String dataVersion) {
        if ("requested".equals(ledgerState(RESTORE_LEDGER_PREFIX + articleId))) {
            recordLedger(RESTORE_LEDGER_PREFIX + articleId, "article", dataVersion, "consumed");
        }
    }

    private boolean articleExists(String articleId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM article WHERE article_id = ?", Integer.class, articleId);
        return count != null && count > 0;
    }

    private String ledgerValue(String seedKey) {
        try {
            return jdbc.queryForList(
                    "SELECT data_version FROM demo_seed_ledger WHERE seed_key = ?", String.class, seedKey)
                    .stream().findFirst().orElse(null);
        } catch (org.springframework.dao.DataAccessException missingTable) {
            return null;
        }
    }

    private String ledgerState(String seedKey) {
        try {
            return jdbc.queryForList(
                    "SELECT state FROM demo_seed_ledger WHERE seed_key = ?", String.class, seedKey)
                    .stream().findFirst().orElse(null);
        } catch (org.springframework.dao.DataAccessException missingTable) {
            return null;
        }
    }

    private void recordLedger(String seedKey, String seedType, String dataVersion, String state) {
        jdbc.update("""
                INSERT INTO demo_seed_ledger(seed_key,seed_type,data_version,state) VALUES (?,?,?,?)
                ON DUPLICATE KEY UPDATE state = VALUES(state), data_version = VALUES(data_version)
                """, seedKey, seedType, dataVersion, state);
    }

    /** 只刷新数据版本，保留首次判定的状态与 created_at：用于审计「这个库的内置目录从哪来」。 */
    private void recordLedgerKeepingState(String seedKey, String seedType, String dataVersion, String state) {
        jdbc.update("""
                INSERT INTO demo_seed_ledger(seed_key,seed_type,data_version,state) VALUES (?,?,?,?)
                ON DUPLICATE KEY UPDATE data_version = VALUES(data_version)
                """, seedKey, seedType, dataVersion, state);
    }

    /** 标题保留规范知识点名：优先用 Markdown 首个一级标题，缺失时回退为「主题：演示阅读」。 */
    private static String articleTitle(String topic, String markdown) {
        for (String line : markdown.split("\\R")) {
            String trimmed = line.strip();
            if (trimmed.startsWith("# ")) {
                return trimmed.substring(2).strip();
            }
        }
        return topic + "：演示阅读";
    }

    /** 课程知识图谱：章节与知识点按主键 INSERT IGNORE，图谱行只在缺失时写入。 */
    private void seedCourseGraph(String resource, String courseName, String chapterSummary) throws Exception {
        Map<String, Object> course;
        try (var in = new ClassPathResource(resource).getInputStream()) {
            course = json.readValue(in, new TypeReference<>() {});
        }
        String courseVersion = String.valueOf(course.getOrDefault("courseVersion", "v1"));
        Integer existed = jdbc.queryForObject(
                "SELECT COUNT(*) FROM course_knowledge_graph WHERE course_name = ?", Integer.class, courseName);
        List<Map<String, Object>> chapters = castMaps(course.get("chapters"));
        for (Map<String, Object> chapter : chapters) {
            jdbc.update("""
                    INSERT IGNORE INTO course_chapter(course_name,course_version,chapter_no,chapter_title,chapter_summary,sort_order)
                    VALUES (?,?,?,?,?,?)
                    """, courseName, courseVersion, chapter.get("chapterNo"), chapter.get("chapterTitle"),
                    chapterSummary, chapter.get("chapterNo"));
            for (Map<String, Object> point : castMaps(chapter.get("knowledgePoints"))) {
                jdbc.update("""
                        INSERT IGNORE INTO course_knowledge_point(knowledge_point_id,course_name,course_version,chapter_no,chapter_title,name,summary,difficulty,importance,common_mistakes,resource_types,raw_json)
                        VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
                        """, point.get("knowledgePointId"), courseName, courseVersion, chapter.get("chapterNo"),
                        chapter.get("chapterTitle"), point.get("name"), point.get("summary"),
                        point.get("difficulty"), point.get("importance"),
                        json.writeValueAsString(point.get("commonMistakes")),
                        json.writeValueAsString(point.get("resourceTypes")),
                        json.writeValueAsString(point));
            }
        }
        if (existed == null || existed == 0) {
            jdbc.update("""
                    INSERT IGNORE INTO course_knowledge_graph(course_name,course_version,graph_json,source_type,is_current)
                    VALUES (?,?,?,'original_demo',1)
                    """, courseName, courseVersion, json.writeValueAsString(course));
        }
    }

    /**
     * 公开演示题集：题集本身缺失时才创建，题目由服务层按内容哈希补齐。
     * 已存在的题集只刷新自身的解析状态与知识点汇总，不触碰用户题集或用户作答数据。
     */
    private void seedPublicQuestionSet(String setId, String courseName, String title, String setType,
                                       String resource, String sourceName) throws Exception {
        Map<String, Object> sample;
        try (var in = new ClassPathResource(resource).getInputStream()) {
            sample = json.readValue(in, new TypeReference<>() {});
        }
        Integer existed = jdbc.queryForObject(
                "SELECT COUNT(*) FROM question_set WHERE set_id = ?", Integer.class, setId);
        if (existed == null || existed == 0) {
            questions.saveQuestionSet(Map.of(
                    "setId", setId,
                    "courseName", courseName,
                    "title", title,
                    "setType", setType,
                    "scope", "public",
                    "summary", String.valueOf(sample.getOrDefault("summary", "项目内编写的原创演示题集"))));
        }
        List<Map<String, Object>> items = castMaps(sample.get("questions"));
        questions.seedDemoQuestions(setId, courseName, items);
        Set<String> points = new LinkedHashSet<>();
        for (Map<String, Object> item : items) {
            for (Object point : castObjects(item.get("knowledgePoints"))) {
                String name = String.valueOf(point);
                if (!name.isBlank()) {
                    points.add(name);
                }
            }
        }
        jdbc.update("""
                UPDATE question_set SET parse_status='parsed', parse_message=?, source_name=?, knowledge_points=?
                WHERE set_id=?
                """, "原创演示题集 · 数据版本 " + DEMO_DATA_VERSION + " · 共 " + items.size() + " 题",
                sourceName, json.writeValueAsString(points), setId);
    }

    private void seedArticleAndVideo() throws Exception {
        jdbc.update("""
                INSERT IGNORE INTO article(article_id,article_no,title,content,type,image_url)
                VALUES ('DEMO_TRANSPORT_ARTICLE','DEMO-001','TCP 与 UDP：从可靠传输开始复习',?,'网络基础','/demo/media/network-cover.svg')
                """, "# TCP 与 UDP\n\nTCP 通过序号、确认和重传等机制提供可靠、有序的字节流传输。UDP 提供无连接的数据报服务，不保证到达和顺序。\n\n## 复习方法\n\n先用自己的话说明两个协议的区别，再完成网络基础示例题集，把答错的题加入错题本。\n\n## 自检\n\nIP 地址与 MAC 地址分属网络层与数据链路层；可靠传输与不丢包不是同一个概念。\n\n本篇为项目内编写的公开演示内容。");
        var video = new ClassPathResource("demo/transport-demo.mp4");
        if (video.exists()) {
            jdbc.update("""
                    INSERT IGNORE INTO learning_resource(resource_id,course_name,title,resource_type,category,file_name,file_url,object_key,content_type,file_size,status)
                    VALUES ('DEMO_TRANSPORT_VIDEO','计算机网络','网络资料 · 本地视频播放示例','video','学习视频','transport-demo.mp4','/demo/media/transport-demo.mp4','original-demo-video','video/mp4',?,'published')
                    """, video.contentLength());
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castMaps(Object value) {
        if (value instanceof List<?> list) {
            List<Map<String, Object>> result = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    result.add((Map<String, Object>) map);
                }
            }
            return result;
        }
        return List.of();
    }

    private static List<?> castObjects(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }
}
