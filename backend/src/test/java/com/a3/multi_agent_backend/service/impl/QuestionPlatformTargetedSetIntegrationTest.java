package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.config.DatabaseSchemaInitializer;
import com.a3.multi_agent_backend.service.ModelRouterService;
import com.a3.multi_agent_backend.service.OssStorageService;
import com.a3.multi_agent_backend.service.QuestionPlatformService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 定向个性化组卷（D4 契约 v1）的真实数据库回归。
 *
 * 覆盖：题库复用与生成补齐的来源区分、两组不同薄弱点产生不同题目、候选不足、无模型、
 * 模型输出无效、知识点无法验证、幂等键复用与冲突、并发确认只组卷一次、双账号读写隔离、
 * 旧入口兼容，以及“组卷 → 练习 → 成绩 → 错题”的整链。
 *
 * 数据库不可达时整类跳过；模型使用本地替身，不产生付费调用。
 */
class QuestionPlatformTargetedSetIntegrationTest {

    private static final String COURSE = "计算机网络";
    private static final String POINT_CONGESTION = "TCP 拥塞控制";
    private static final String POINT_DNS = "DNS 解析";
    private static final String POINT_WITHOUT_QUESTIONS = "子网划分";

    private static final String DB_URL = System.getProperty(
            "targeted.test.db.url",
            "jdbc:mysql://127.0.0.1:3308/software_cup_isolated"
                    + "?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai"
                    + "&allowPublicKeyRetrieval=true&useSSL=false"
    );
    private static final String DB_USER = System.getProperty("targeted.test.db.user", "root");
    private static final String DB_PASSWORD = System.getProperty("targeted.test.db.password", "");

    private static ConfigurableApplicationContext context;

    private QuestionPlatformService service;
    private JdbcTemplate jdbc;
    private ModelDouble model;

    private final List<String> createdUsers = new ArrayList<>();
    private final List<String> createdSets = new ArrayList<>();
    private final List<String> createdQuestions = new ArrayList<>();

    /** 组卷/校验模型替身：可切换“已配置/未配置”“正常/降级输出/拒绝知识点”。 */
    static class ModelDouble {
        private final AtomicInteger generateCalls = new AtomicInteger();
        private final AtomicInteger validateCalls = new AtomicInteger();
        private volatile boolean configured = true;
        private volatile List<Map<String, Object>> generation = List.of();
        private volatile Map<String, Object> validation = Map.of(
                "belongs", true,
                "normalizedKnowledgePoint", "",
                "reason", "模型判定属于本课程",
                "provider", "stub"
        );

        void configured(boolean value) {
            this.configured = value;
        }

        void generateQuestions(List<Map<String, Object>> questions) {
            this.generation = questions == null ? List.of() : questions;
        }

        void rejectKnowledgePoints(String reason) {
            this.validation = Map.of(
                    "belongs", false,
                    "normalizedKnowledgePoint", "",
                    "reason", reason,
                    "provider", "stub"
            );
        }

        void acceptKnowledgePoints() {
            this.validation = Map.of(
                    "belongs", true,
                    "normalizedKnowledgePoint", "",
                    "reason", "模型判定属于本课程",
                    "provider", "stub"
            );
        }

        int generateCalls() {
            return generateCalls.get();
        }

        int validateCalls() {
            return validateCalls.get();
        }

        void reset() {
            generateCalls.set(0);
            validateCalls.set(0);
            configured = true;
            generation = List.of();
            acceptKnowledgePoints();
        }

        ModelRouterService service() {
            return new ModelRouterService() {
                @Override
                public Map<String, Object> answerLearningQuestion(String question, List<Map<String, Object>> evidence) {
                    throw new UnsupportedOperationException("定向组卷链路不调用课程问答");
                }

                @Override
                public Map<String, Object> parseMaterial(String courseName, String title, String text,
                                                         String promptContext,
                                                         List<Map<String, Object>> knowledgeCatalog) {
                    throw new UnsupportedOperationException("定向组卷链路不解析资料");
                }

                @Override
                public Map<String, Object> parseMaterialImages(String courseName, String title,
                                                               List<String> imageDataUrls, String promptContext,
                                                               List<Map<String, Object>> knowledgeCatalog) {
                    throw new UnsupportedOperationException("定向组卷链路不识别图片");
                }

                @Override
                public Map<String, Object> answerPhotoQuestion(String imageDataUrl, String prompt) {
                    throw new UnsupportedOperationException("定向组卷链路不处理拍照题");
                }

                @Override
                public List<Map<String, Object>> generatePersonalQuestions(String courseName, String userNeed,
                                                                           List<Map<String, Object>> notes,
                                                                           List<Map<String, Object>> mistakes) {
                    generateCalls.incrementAndGet();
                    return generation;
                }

                @Override
                public boolean personalQuestionModelConfigured() {
                    return configured;
                }

                @Override
                public Map<String, Object> validateKnowledgePoint(String courseName, String knowledgePoint) {
                    validateCalls.incrementAndGet();
                    Map<String, Object> result = new LinkedHashMap<>(validation);
                    if (!String.valueOf(result.get("normalizedKnowledgePoint")).isBlank()) {
                        return result;
                    }
                    result.put("normalizedKnowledgePoint", knowledgePoint);
                    return result;
                }

                @Override
                public Map<String, Double> allocatePracticeScores(String courseName, String title,
                                                                  List<Map<String, Object>> questions) {
                    Map<String, Double> scores = new LinkedHashMap<>();
                    questions.forEach(question -> scores.put(
                            String.valueOf(question.get("questionItemId")),
                            Math.floor((100.0 / questions.size()) * 10.0) / 10.0));
                    return scores;
                }

                @Override
                public Map<String, Object> judgeSubjectiveQuestion(String stem, String standardAnswer,
                                                                   String userAnswer, String analysis) {
                    return Map.of(
                            "provider", "deepseek-r1",
                            "score", 80,
                            "isCorrect", true,
                            "comment", "替身判分通过",
                            "analysis", "替身解析"
                    );
                }
            };
        }
    }

    @Configuration
    @EnableTransactionManagement
    static class IsolatedDatabase {

        @Bean(destroyMethod = "close")
        HikariDataSource dataSource() {
            HikariDataSource dataSource = new HikariDataSource();
            dataSource.setPoolName("targeted-set");
            dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
            dataSource.setJdbcUrl(DB_URL);
            dataSource.setUsername(DB_USER);
            dataSource.setPassword(DB_PASSWORD);
            dataSource.setMaximumPoolSize(12);
            dataSource.setConnectionTimeout(5000);
            return dataSource;
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }

        @Bean
        PlatformTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }

        @Bean
        com.a3.multi_agent_backend.service.LearningPathService studyPaths() {
            return org.mockito.Mockito.mock(com.a3.multi_agent_backend.service.LearningPathService.class);
        }

        @Bean
        com.a3.multi_agent_backend.agent.material.AgentMaterialCitationAccess studyCitations(JdbcTemplate jdbc) {
            return new com.a3.multi_agent_backend.agent.material.AgentMaterialCitationAccess(jdbc);
        }

        @Bean
        ModelDouble modelDouble() {
            return new ModelDouble();
        }

        @Bean
        ModelRouterService modelRouterService(ModelDouble modelDouble) {
            return modelDouble.service();
        }

        @Bean
        OssStorageService ossStorageService() {
            return (OssStorageService) java.lang.reflect.Proxy.newProxyInstance(
                    OssStorageService.class.getClassLoader(),
                    new Class<?>[]{OssStorageService.class},
                    (proxy, method, args) -> {
                        throw new UnsupportedOperationException(
                                "定向组卷链路不应调用对象存储：" + method.getName());
                    }
            );
        }

        @Bean("questionParseExecutor")
        java.util.concurrent.Executor questionParseExecutor() {
            return Runnable::run;
        }

        @Bean
        QuestionPlatformService questionPlatformService(
                JdbcTemplate jdbcTemplate,
                ObjectMapper objectMapper,
                ModelRouterService modelRouterService,
                OssStorageService ossStorageService,
                @Qualifier("questionParseExecutor") java.util.concurrent.Executor questionParseExecutor
        ) {
            return new QuestionPlatformServiceImpl(
                    jdbcTemplate,
                    objectMapper,
                    modelRouterService,
                    ossStorageService,
                    questionParseExecutor,
                    "target/targeted-set-uploads"
            );
        }
    }

    @BeforeAll
    static void prepareIsolatedSchema() {
        assumeTrue(reachable(), () -> "隔离测试库不可达，已跳过：" + DB_URL);
        DriverManagerDataSource schemaDataSource = new DriverManagerDataSource(DB_URL, DB_USER, DB_PASSWORD);
        schemaDataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        new DatabaseSchemaInitializer(schemaDataSource).run(null);
        context = new AnnotationConfigApplicationContext(IsolatedDatabase.class);
    }

    @AfterAll
    static void closeContext() {
        if (context != null) {
            context.close();
            context = null;
        }
    }

    @BeforeEach
    void wireBeans() {
        assumeTrue(context != null, "隔离测试库不可达，已跳过");
        service = context.getBean(QuestionPlatformService.class);
        jdbc = context.getBean(JdbcTemplate.class);
        model = context.getBean(ModelDouble.class);
        model.reset();
    }

    @AfterEach
    void cleanUp() {
        if (jdbc == null) {
            return;
        }
        for (String setId : createdSets) {
            jdbc.update("DELETE FROM question_item WHERE set_id = ?", setId);
            jdbc.update("DELETE FROM question_set WHERE set_id = ?", setId);
        }
        for (String questionId : createdQuestions) {
            jdbc.update("DELETE FROM question_item WHERE question_item_id = ?", questionId);
        }
        for (String userId : createdUsers) {
            jdbc.update("DELETE FROM practice_answer WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM practice_session WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM user_question_library WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM question_set_request WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM question_item WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM question_set WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM mistake_record WHERE user_id = ?", userId);
        }
        createdSets.clear();
        createdQuestions.clear();
        createdUsers.clear();
    }

    // ------------------------------------------------------------ 题库复用与来源区分

    @Test
    void bankModeReusesExistingQuestionsAndMarksOrigin() {
        String userId = newUser();
        String bankSetId = newPublicSetWithQuestions();

        Map<String, Object> result = service.generateTargetedPersonalSet(userId, Map.of(
                "courseName", COURSE,
                "knowledgePoints", List.of(POINT_CONGESTION),
                "count", 2,
                "source", "bank"
        ));

        assertEquals("existing_bank", result.get("source"), "只复用量库题目时应标记为 existing_bank");
        assertEquals(2, result.get("count"));
        assertEquals(Boolean.FALSE, result.get("insufficient"));
        assertEquals(0, model.generateCalls(), "bank 模式不允许调用模型");
        assertEquals(0, model.validateCalls(), "知识点已命中题库标签，不应调用模型校验");

        @SuppressWarnings("unchecked")
        Map<String, Object> composition = (Map<String, Object>) result.get("composition");
        assertEquals(2, composition.get("bankUsed"));
        assertEquals(0, composition.get("generatedUsed"));
        assertTrue(((List<?>) composition.get("bankSetIds")).contains(bankSetId));

        List<Map<String, Object>> origins = originRows(result);
        assertEquals(2, origins.size());
        origins.forEach(origin -> {
            assertEquals("bank", origin.get("origin"));
            assertEquals(bankSetId, origin.get("sourceSetId"));
            assertFalse(String.valueOf(origin.get("questionItemId")).isBlank(), "复用题必须回显新题集内的题目 ID");
        });

        // 题集本人生成、已解析、可直接练习
        Map<String, Object> detail = service.getQuestionSetDetail(String.valueOf(result.get("setId")), userId);
        assertEquals("parsed", detail.get("parseStatus"));
        assertEquals("mine", String.valueOf(detail.get("scope")));
        assertEquals(2, ((List<?>) detail.get("questions")).size());
    }

    @Test
    void twoWeakPointsOfSameCourseProduceDifferentQuestions() {
        String userId = newUser();
        newPublicSetWithQuestions();

        Map<String, Object> congestion = service.generateTargetedPersonalSet(userId, Map.of(
                "courseName", COURSE,
                "knowledgePoints", List.of(POINT_CONGESTION),
                "count", 2,
                "source", "bank"
        ));
        Map<String, Object> dns = service.generateTargetedPersonalSet(userId, Map.of(
                "courseName", COURSE,
                "knowledgePoints", List.of(POINT_DNS),
                "count", 2,
                "source", "bank"
        ));

        List<String> congestionStems = stems(userId, String.valueOf(congestion.get("setId")));
        List<String> dnsStems = stems(userId, String.valueOf(dns.get("setId")));
        assertNotEquals(congestion.get("setId"), dns.get("setId"));
        assertEquals(2, congestionStems.size());
        assertEquals(2, dnsStems.size());
        assertTrue(congestionStems.stream().noneMatch(dnsStems::contains),
                () -> "两组薄弱点不应拿到同一批题：拥塞=" + congestionStems + " DNS=" + dnsStems);
        assertTrue(congestionStems.stream().anyMatch(stem -> stem.contains("拥塞")));
        assertTrue(dnsStems.stream().anyMatch(stem -> stem.contains("DNS")));
    }

    @Test
    void generatedQuestionsFillShortageAndAreMarkedMixed() {
        String userId = newUser();
        newPublicSetWithQuestions();
        model.generateQuestions(List.of(
                modelQuestion("single", "关于“TCP 拥塞控制”的迁移应用题？", "A", 1),
                modelQuestion("judge", "拥塞窗口在超时后应减半。", "正确", 2)
        ));

        Map<String, Object> result = service.generateTargetedPersonalSet(userId, Map.of(
                "courseName", COURSE,
                "knowledgePoints", List.of(POINT_CONGESTION),
                "count", 4,
                "source", "auto"
        ));

        assertEquals("mixed", result.get("source"));
        assertEquals(4, result.get("count"));
        assertEquals(1, model.generateCalls());
        @SuppressWarnings("unchecked")
        Map<String, Object> composition = (Map<String, Object>) result.get("composition");
        assertEquals(2, composition.get("bankUsed"));
        assertEquals(2, composition.get("generatedUsed"));
        List<Map<String, Object>> origins = originRows(result);
        assertEquals(2, origins.stream().filter(row -> "bank".equals(row.get("origin"))).count());
        assertEquals(2, origins.stream().filter(row -> "generated".equals(row.get("origin"))).count());
        @SuppressWarnings("unchecked")
        Map<String, Object> modelTrace = (Map<String, Object>) result.get("modelTrace");
        assertEquals("deepseek-r1-stub", modelTrace.get("generatorProvider"));
        assertEquals(Boolean.FALSE, modelTrace.get("degraded"));
    }

    @Test
    void generatedOnlyModeIgnoresBankQuestions() {
        String userId = newUser();
        newPublicSetWithQuestions();
        model.generateQuestions(List.of(
                modelQuestion("single", "纯生成模式题目一", "A", 1),
                modelQuestion("single", "纯生成模式题目二", "B", 2)
        ));

        Map<String, Object> result = service.generateTargetedPersonalSet(userId, Map.of(
                "courseName", COURSE,
                "knowledgePoints", List.of(POINT_CONGESTION),
                "count", 2,
                "source", "generated"
        ));

        assertEquals("generated", result.get("source"));
        assertEquals(2, result.get("count"));
        assertTrue(originRows(result).stream().allMatch(row -> "generated".equals(row.get("origin"))));
        @SuppressWarnings("unchecked")
        Map<String, Object> composition = (Map<String, Object>) result.get("composition");
        assertEquals(0, composition.get("bankUsed"));
    }

    @Test
    void crossDayPracticeKeepsTheActualDatesAndReturnsToTheOwnedDay() {
        String owner = newUser();
        String other = newUser();
        var paths = context.getBean(com.a3.multi_agent_backend.service.LearningPathService.class);
        org.mockito.Mockito.when(paths.getCurrentPath("PRO-FIXTURE")).thenReturn(Map.of(
                "courseName", COURSE, "dailyPlans", List.of(
                Map.of("dailyPlanId", "DAY-A", "date", "2026-12-18", "knowledgePoint", POINT_DNS),
                Map.of("dailyPlanId", "DAY-B", "date", "2026-12-21", "knowledgePoint", POINT_CONGESTION))));
        model.generateQuestions(List.of(modelQuestion("single", "跨日复习例题", "A", 1, "stub")));
        var set = service.generateStudyDaySet(owner, "PRO-FIXTURE", "DAY-B", 3, false);
        String setId = set.get("setId").toString();
        assertEquals(setId, service.generateStudyDaySet(owner, "PRO-FIXTURE", "DAY-B", 3, false).get("setId"));
        var practice = service.createPractice(owner, Map.of("setId", setId));
        String session = practice.get("sessionId").toString();
        var persisted = service.getPractice(owner, session);
        var origin = (Map<?, ?>) persisted.get("studyDay");
        assertEquals(List.of("2026-12-18", "2026-12-21"), origin.get("dates"));
        assertEquals("DAY-B", origin.get("dailyPlanId"));
        assertThrows(BusinessException.class, () -> service.getPractice(other, session));
        assertThrows(BusinessException.class, () -> service.generateStudyDaySet(owner, "PRO-FIXTURE", "DAY-X", 1, false));
    }

    // ------------------------------------------------------------ 失败语义

    @Test
    void bankModeWithoutCandidatesReportsNoMatch() {
        String userId = newUser();
        registerKnowledgePoint(POINT_WITHOUT_QUESTIONS);

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.generateTargetedPersonalSet(userId, Map.of(
                        "courseName", COURSE,
                        "knowledgePoints", List.of(POINT_WITHOUT_QUESTIONS),
                        "count", 3,
                        "source", "bank"
                )));
        assertEquals(ErrorCode.PERSONAL_SET_NO_MATCH.getCode(), failure.getCode());
        assertEquals(0, model.generateCalls());
    }

    @Test
    void autoModeWithoutModelReportsModelUnavailable() {
        String userId = newUser();
        registerKnowledgePoint(POINT_WITHOUT_QUESTIONS);
        model.configured(false);

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.generateTargetedPersonalSet(userId, Map.of(
                        "courseName", COURSE,
                        "knowledgePoints", List.of(POINT_WITHOUT_QUESTIONS),
                        "count", 3,
                        "source", "auto"
                )));
        assertEquals(ErrorCode.PERSONAL_SET_MODEL_UNAVAILABLE.getCode(), failure.getCode());
        assertEquals(0, model.generateCalls(), "没有模型时不应发起生成调用");
    }

    @Test
    void invalidModelOutputWithoutBankReportsInvalidOutput() {
        String userId = newUser();
        registerKnowledgePoint(POINT_WITHOUT_QUESTIONS);
        // 模型降级为本地模板题（provider 带 fallback）：不能当成模型新题保存。
        model.generateQuestions(List.of(
                modelQuestion("single", "模板兜底题一", "A", 1, "deepseek-r1-fallback"),
                modelQuestion("single", "模板兜底题二", "B", 2, "deepseek-r1-fallback")
        ));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.generateTargetedPersonalSet(userId, Map.of(
                        "courseName", COURSE,
                        "knowledgePoints", List.of(POINT_WITHOUT_QUESTIONS),
                        "count", 3,
                        "source", "auto"
                )));
        assertEquals(ErrorCode.PERSONAL_SET_MODEL_INVALID_OUTPUT.getCode(), failure.getCode());
    }

    @Test
    void invalidModelOutputFallsBackToBankQuestionsWithDegradedTrace() {
        String userId = newUser();
        newPublicSetWithQuestions();
        model.generateQuestions(List.of(modelQuestion("single", "模板兜底题", "A", 1, "mock-deepseek-r1")));

        Map<String, Object> result = service.generateTargetedPersonalSet(userId, Map.of(
                "courseName", COURSE,
                "knowledgePoints", List.of(POINT_CONGESTION),
                "count", 4,
                "source", "auto"
        ));

        assertEquals(2, result.get("count"), "只有题库兜底的 2 题");
        assertEquals(Boolean.TRUE, result.get("insufficient"));
        assertEquals(2, result.get("shortage"));
        assertEquals("existing_bank", result.get("source"), "降级模板题不计入生成来源");
        @SuppressWarnings("unchecked")
        Map<String, Object> modelTrace = (Map<String, Object>) result.get("modelTrace");
        assertEquals(Boolean.TRUE, modelTrace.get("degraded"));
        assertTrue(String.valueOf(modelTrace.get("degradeReason")).contains("输出无效"));
    }

    @Test
    void insufficientCandidatesAreReportedInsteadOfFailing() {
        String userId = newUser();
        newPublicSetWithQuestions();
        model.configured(false);

        Map<String, Object> result = service.generateTargetedPersonalSet(userId, Map.of(
                "courseName", COURSE,
                "knowledgePoints", List.of(POINT_DNS),
                "count", 5,
                "source", "auto"
        ));
        assertEquals(2, result.get("count"));
        assertEquals(Boolean.TRUE, result.get("insufficient"));
        assertEquals(3, result.get("shortage"));
    }

    @Test
    void strictCountTurnsShortageIntoFailure() {
        String userId = newUser();
        newPublicSetWithQuestions();
        model.configured(false);

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.generateTargetedPersonalSet(userId, Map.of(
                        "courseName", COURSE,
                        "knowledgePoints", List.of(POINT_DNS),
                        "count", 5,
                        "source", "auto",
                        "strictCount", true
                )));
        assertEquals(ErrorCode.PERSONAL_SET_CANDIDATES_INSUFFICIENT.getCode(), failure.getCode());
    }

    @Test
    void knowledgePointRejectedByModelIsReported() {
        String userId = newUser();
        registerKnowledgePoint(POINT_WITHOUT_QUESTIONS);
        model.rejectKnowledgePoints("与本课程无关");

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.generateTargetedPersonalSet(userId, Map.of(
                        "courseName", COURSE,
                        "knowledgePoints", List.of("完全无关的领域知识"),
                        "count", 2,
                        "source", "auto"
                )));
        assertEquals(ErrorCode.PERSONAL_SET_KNOWLEDGE_UNVERIFIED.getCode(), failure.getCode());
    }

    @Test
    void missingCourseNameIsRejectedWithoutTouchingDatabase() {
        String userId = newUser();
        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.generateTargetedPersonalSet(userId, Map.of(
                        "knowledgePoints", List.of(POINT_CONGESTION),
                        "count", 2
                )));
        assertEquals(ErrorCode.PARAMS_ERROR.getCode(), failure.getCode());
    }

    // ------------------------------------------------------------ 幂等与并发

    @Test
    void sameIdempotencyKeyReturnsSameSetWithoutRegenerating() {
        String userId = newUser();
        newPublicSetWithQuestions();
        model.generateQuestions(List.of(
                modelQuestion("single", "幂等测试生成题一", "A", 1),
                modelQuestion("single", "幂等测试生成题二", "B", 2)
        ));
        Map<String, Object> payload = Map.of(
                "courseName", COURSE,
                "knowledgePoints", List.of(POINT_CONGESTION),
                "count", 4,
                "source", "auto",
                "idempotencyKey", "idem-" + UUID.randomUUID().toString().substring(0, 8)
        );

        Map<String, Object> first = service.generateTargetedPersonalSet(userId, payload);
        int callsAfterFirst = model.generateCalls();
        Map<String, Object> second = service.generateTargetedPersonalSet(userId, payload);

        assertEquals(first.get("setId"), second.get("setId"), "同一幂等键必须复用同一题集");
        assertEquals(Boolean.FALSE, first.get("reused"));
        assertEquals(Boolean.TRUE, second.get("reused"));
        assertEquals(callsAfterFirst, model.generateCalls(), "复用不得再次调用模型");
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM question_set WHERE user_id = ? AND set_id = ?
                """, Integer.class, userId, first.get("setId")));
    }

    @Test
    void sameIdempotencyKeyWithDifferentPayloadConflicts() {
        String userId = newUser();
        newPublicSetWithQuestions();
        String key = "idem-" + UUID.randomUUID().toString().substring(0, 8);
        service.generateTargetedPersonalSet(userId, Map.of(
                "courseName", COURSE,
                "knowledgePoints", List.of(POINT_CONGESTION),
                "count", 2,
                "source", "bank",
                "idempotencyKey", key
        ));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.generateTargetedPersonalSet(userId, Map.of(
                        "courseName", COURSE,
                        "knowledgePoints", List.of(POINT_CONGESTION),
                        "count", 3,
                        "source", "bank",
                        "idempotencyKey", key
                )));
        assertEquals(ErrorCode.PERSONAL_SET_REQUEST_CONFLICT.getCode(), failure.getCode());
    }

    @Test
    void concurrentConfirmationsCreateSingleSet() {
        String userId = newUser();
        newPublicSetWithQuestions();
        model.generateQuestions(List.of(
                modelQuestion("single", "并发生成题一", "A", 1),
                modelQuestion("single", "并发生成题二", "B", 2)
        ));
        Map<String, Object> payload = Map.of(
                "courseName", COURSE,
                "knowledgePoints", List.of(POINT_CONGESTION),
                "count", 4,
                "source", "auto",
                "idempotencyKey", "idem-concurrent-" + UUID.randomUUID().toString().substring(0, 8)
        );

        List<Object> results = runConcurrently(3, index -> service.generateTargetedPersonalSet(userId, payload));

        Object setId = null;
        for (Object result : results) {
            assertFalse(result instanceof Throwable, () -> "并发确认不应失败：" + result);
            Map<?, ?> payloadResult = (Map<?, ?>) result;
            if (setId == null) {
                setId = payloadResult.get("setId");
            }
            assertEquals(setId, payloadResult.get("setId"), "并发确认必须落到同一题集");
        }
        assertNotNull(setId);
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM question_set_request WHERE user_id = ?
                """, Integer.class, userId));
        assertEquals(1, model.generateCalls(), "并发确认只允许一次真实生成");
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM question_set WHERE user_id = ?", Integer.class, userId));
    }

    @Test
    void anotherAccountCannotReadSomeoneElsesTargetedSet() {
        String owner = newUser();
        String intruder = newUser();
        newPublicSetWithQuestions();
        Map<String, Object> result = service.generateTargetedPersonalSet(owner, Map.of(
                "courseName", COURSE,
                "knowledgePoints", List.of(POINT_CONGESTION),
                "count", 2,
                "source", "bank"
        ));
        String setId = String.valueOf(result.get("setId"));

        assertThrows(BusinessException.class, () -> service.getQuestionSetDetail(setId, intruder));
        assertThrows(BusinessException.class, () -> service.createPractice(intruder, Map.of("setId", setId)));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM practice_session WHERE user_id = ?", Integer.class, intruder));

        // 本人仍然可读可练
        assertNotNull(service.getQuestionSetDetail(setId, owner));
        Map<String, Object> practice = service.createPractice(owner, Map.of("setId", setId));
        assertNotNull(String.valueOf(practice.get("sessionId")));
    }

    // ------------------------------------------------------------ 整链与旧入口

    @Test
    void targetedSetRunsThroughPracticeScoreAndMistake() {
        String userId = newUser();
        newPublicSetWithQuestions();
        Map<String, Object> result = service.generateTargetedPersonalSet(userId, Map.of(
                "courseName", COURSE,
                "knowledgePoints", List.of(POINT_CONGESTION),
                "count", 2,
                "source", "bank"
        ));
        String setId = String.valueOf(result.get("setId"));

        Map<String, Object> practice = service.createPractice(userId, Map.of("setId", setId));
        String sessionId = String.valueOf(practice.get("sessionId"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> questions = (List<Map<String, Object>>) practice.get("questions");
        assertEquals(2, questions.size());

        Map<String, String> answers = new LinkedHashMap<>();
        answers.put(String.valueOf(questions.get(0).get("questionItemId")), "A");
        answers.put(String.valueOf(questions.get(1).get("questionItemId")), "B");
        Map<String, Object> submitted = service.submitPractice(userId, sessionId, Map.of("answers", answers));

        assertEquals("submitted", jdbc.queryForObject(
                "SELECT status FROM practice_session WHERE session_id = ?", String.class, sessionId));
        assertNotNull(submitted.get("totalScore"));
        assertTrue(new BigDecimal(String.valueOf(submitted.get("totalScore"))).compareTo(BigDecimal.ZERO) > 0);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> answerRows = (List<Map<String, Object>>) submitted.get("answers");
        String wrongAnswerId = answerRows.stream()
                .filter(row -> Integer.valueOf(0).equals(row.get("isCorrect")) || Boolean.FALSE.equals(row.get("isCorrect")))
                .map(row -> String.valueOf(row.get("answerId")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("应至少存在一条未得分的答题记录"));
        Map<String, Object> imported = service.importPracticeAnswerToMistake(userId, wrongAnswerId);
        assertTrue(Boolean.TRUE.equals(imported.get("imported")) || Boolean.TRUE.equals(imported.get("alreadyImported")));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM mistake_record WHERE user_id = ? AND source_answer_id = ?",
                Integer.class, userId, wrongAnswerId));
    }

    @Test
    void legacyPersonalSetEntriesStillWork() {
        String userId = newUser();
        Map<String, Object> imported = service.importPersonalSet(userId, Map.of(
                "courseName", COURSE,
                "title", "旧入口兼容题集",
                "questions", List.of(
                        Map.of("type", "single", "stem", "旧入口题目一", "options",
                                List.of("A. 甲", "B. 乙"), "answer", "A", "analysis", "解析一"),
                        Map.of("type", "judge", "stem", "旧入口题目二", "options",
                                List.of("正确", "错误"), "answer", "正确", "analysis", "解析二")
                )
        ));
        assertNotNull(imported.get("setId"));
        assertEquals(2, ((List<?>) imported.get("questions")).size());

        Map<String, Object> practice = service.createPractice(userId, Map.of("setId", imported.get("setId")));
        assertNotNull(practice.get("sessionId"));

        Map<String, Object> context = service.getAutoGenerationContext(userId, 5);
        assertEquals(Boolean.FALSE, context.get("canGenerate"), "无笔记/错题时自动组卷上下文应给出不可生成");
        assertTrue(service.listPracticeSessions(userId).size() >= 1);
    }

    // ------------------------------------------------------------ helpers

    private String newUser() {
        String userId = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        createdUsers.add(userId);
        return userId;
    }

    private void registerKnowledgePoint(String point) {
        jdbc.update("DELETE FROM course_knowledge_point WHERE course_name = ? AND name = ?", COURSE, point);
        jdbc.update("""
                INSERT INTO course_knowledge_point
                    (knowledge_point_id, course_name, course_version, chapter_no, chapter_title, name, summary)
                VALUES (?, ?, 'v1', 5, '网络安全基础', ?, '合成知识点，仅用于回归测试')
                """, "KP" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(), COURSE, point);
    }

    @Test
    void studySetDetailReturnsStoredCoverageAndCanonicalJudgeOptions() {
        String owner = newUser();
        String set = newPublicSetWithQuestions();
        jdbc.update("UPDATE question_set SET user_id=?, scope='mine', set_type='generated', model_trace=? WHERE set_id=?",
                owner, toJson(Map.of("studyDay", Map.of("dates", List.of("2027-01-05", "2027-01-07")))), set);
        jdbc.update("UPDATE question_item SET options_json='[]' WHERE set_id=? AND question_type='judge'", set);
        var details = service.getQuestionSetDetail(set, owner);
        org.junit.jupiter.api.Assertions.assertAll(
                () -> assertEquals(List.of("2027-01-05", "2027-01-07"), details.get("coveredDates")),
                () -> {
                    var questions = (List<?>) details.get("questions");
                    var judge = questions.stream().map(Map.class::cast).filter(q -> "judge".equals(q.get("questionType")))
                            .findFirst().orElseThrow();
                    assertEquals(List.of("正确", "错误"), judge.get("options"));
                });
    }

    /** 公开题集：拥塞控制 2 题 + DNS 2 题。 */
    private String newPublicSetWithQuestions() {
        String setId = "SET" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        jdbc.update("""
                INSERT INTO question_set
                    (set_id, user_id, course_name, title, set_type, scope, difficulty, question_count,
                     knowledge_points, summary, source_name, parse_status, parse_message)
                VALUES (?, NULL, ?, '定向组卷回归公开题集', 'comprehensive', 'public', '中等', 4,
                        ?, '回归用公开题集', '回归', 'parsed', '已解析')
                """, setId, COURSE, toJson(List.of(POINT_CONGESTION, POINT_DNS)));
        createdSets.add(setId);
        insertBankQuestion(setId, "single", "拥塞控制中慢启动阶段的窗口如何变化？", "A",
                List.of("A. 指数增长", "B. 线性增长", "C. 保持不变", "D. 先减半"), POINT_CONGESTION);
        insertBankQuestion(setId, "judge", "拥塞控制超时后拥塞窗口会降到 1。", "正确",
                List.of("正确", "错误"), POINT_CONGESTION);
        insertBankQuestion(setId, "single", "DNS 递归查询中本地域名服务器的作用是什么？", "B",
                List.of("A. 直接返回权威数据", "B. 代为逐级查询", "C. 缓存永久记录", "D. 解析 IP 到 MAC"), POINT_DNS);
        insertBankQuestion(setId, "multiple", "DNS 解析会用到下列哪些记录类型？", "AB",
                List.of("A. A 记录", "B. CNAME 记录", "C. ARP 记录", "D. FTP 记录"), POINT_DNS);
        return setId;
    }

    private void insertBankQuestion(String setId, String type, String stem, String answer,
                                    List<String> options, String knowledgePoint) {
        String questionId = "Q" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        jdbc.update("""
                INSERT INTO question_item
                    (question_item_id, content_hash, display_order, set_id, user_id, course_name, question_type,
                     stem, options_json, answer, analysis, knowledge_points, image_urls, source_type,
                     chapter_title, difficulty)
                VALUES (?, ?, 0, ?, NULL, ?, ?, ?, ?, ?, ?, ?, '[]', 'parsed', '传输层', '中等')
                """,
                questionId,
                "hash-" + questionId,
                setId,
                COURSE,
                type,
                stem,
                toJson(options),
                answer,
                "解析：" + stem,
                toJson(List.of(knowledgePoint)));
        createdQuestions.add(questionId);
    }

    private Map<String, Object> modelQuestion(String type, String stem, String answer, int index) {
        return modelQuestion(type, stem, answer, index, "deepseek-r1-stub");
    }

    private Map<String, Object> modelQuestion(String type, String stem, String answer, int index, String provider) {
        Map<String, Object> question = new LinkedHashMap<>();
        question.put("provider", provider);
        question.put("type", type);
        question.put("stem", stem);
        question.put("options", List.of("A. 选项甲", "B. 选项乙", "C. 选项丙", "D. 选项丁"));
        question.put("answer", answer);
        question.put("analysis", "生成题解析 " + index);
        question.put("difficulty", "中等");
        question.put("knowledgePoints", List.of(POINT_CONGESTION));
        return question;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> originRows(Map<String, Object> result) {
        Object origins = result.get("questionOrigins");
        return origins instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }

    @SuppressWarnings("unchecked")
    private List<String> stems(String userId, String setId) {
        Map<String, Object> detail = service.getQuestionSetDetail(setId, userId);
        List<Map<String, Object>> questions = (List<Map<String, Object>>) detail.get("questions");
        return questions.stream().map(question -> String.valueOf(question.get("stem"))).toList();
    }

    private String toJson(Object value) {
        try {
            return new ObjectMapper().findAndRegisterModules().writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private List<Object> runConcurrently(int count, IntFunction<Object> task) {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                int taskIndex = index;
                Callable<Object> callable = () -> {
                    start.await();
                    try {
                        return task.apply(taskIndex);
                    } catch (Throwable throwable) {
                        return throwable;
                    }
                };
                futures.add(pool.submit(callable));
            }
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> future : futures) {
                try {
                    results.add(future.get(60, TimeUnit.SECONDS));
                } catch (Exception e) {
                    results.add(e);
                }
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private static boolean reachable() {
        try (Connection ignored = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD)) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
