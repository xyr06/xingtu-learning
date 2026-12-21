package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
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
import java.lang.reflect.Proxy;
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
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 练习提交与错题导入的一致性回归测试。
 *
 * 使用独立的本地 MySQL 实例（默认 127.0.0.1:3308 / software_cup_isolated）验证真实的
 * 唯一索引、行锁、事务回滚与并发行为；模型判分使用替身，不产生付费调用。
 * 数据库不可达时整类跳过，不会影响普通单元测试。
 *
 * 说明：容器用手工 {@link AnnotationConfigApplicationContext} 启动，避免依赖 Spring Test
 * 上下文与 Mockito（部分受限环境无法加载 Mockito 的 agent），事务仍然由真实的
 * {@code @Transactional} 代理与 DataSourceTransactionManager 生效。
 */
class QuestionPlatformPracticeConsistencyIntegrationTest {
    private static final String COURSE = "计算机网络";
    private static final String DB_URL = System.getProperty(
            "practice.test.db.url",
            "jdbc:mysql://127.0.0.1:3308/software_cup_isolated"
                    + "?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai"
                    + "&allowPublicKeyRetrieval=true&useSSL=false"
    );
    private static final String DB_USER = System.getProperty("practice.test.db.user", "root");
    private static final String DB_PASSWORD = System.getProperty("practice.test.db.password", "");

    private static ConfigurableApplicationContext context;

    private QuestionPlatformService service;
    private JdbcTemplate jdbc;
    private JudgeDouble judge;

    private final List<String> createdUsers = new ArrayList<>();

    /** 主观题判分替身：只统计调用次数与模拟失败，不产生任何付费调用。 */
    static class JudgeDouble {

        interface Behavior {
            Map<String, Object> judge(String stem, String standardAnswer, String userAnswer, String analysis);
        }

        private final AtomicInteger calls = new AtomicInteger();
        private volatile Behavior behavior = (stem, standardAnswer, userAnswer, analysis) ->
                Map.of("provider", "deepseek-r1", "score", 70, "isCorrect", true,
                        "comment", "模型判分说明", "analysis", "解析");

        void respondsWith(Behavior behavior) {
            this.behavior = behavior;
        }

        void respondsWithScore(String provider, int score, boolean correct) {
            respondsWith((stem, standardAnswer, userAnswer, analysis) -> Map.of(
                    "provider", provider,
                    "score", score,
                    "isCorrect", correct,
                    "comment", "模型判分说明",
                    "analysis", "解析"
            ));
        }

        void failsWith(RuntimeException failure) {
            respondsWith((stem, standardAnswer, userAnswer, analysis) -> {
                throw failure;
            });
        }

        int calls() {
            return calls.get();
        }

        void resetCalls() {
            calls.set(0);
        }

        ModelRouterService service() {
            return (ModelRouterService) Proxy.newProxyInstance(
                    ModelRouterService.class.getClassLoader(),
                    new Class<?>[]{ModelRouterService.class},
                    (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "judgeSubjectiveQuestion" -> {
                                calls.incrementAndGet();
                                return behavior.judge(
                                        (String) args[0], (String) args[1], (String) args[2], (String) args[3]);
                            }
                            case "toString" -> {
                                return "JudgeDouble";
                            }
                            case "hashCode" -> {
                                return System.identityHashCode(proxy);
                            }
                            case "equals" -> {
                                return proxy == args[0];
                            }
                            default -> throw new UnsupportedOperationException(
                                    "测试替身不支持的方法调用：" + method.getName());
                        }
                    }
            );
        }
    }

    @Configuration
    @EnableTransactionManagement
    static class IsolatedDatabase {

        @Bean(destroyMethod = "close")
        HikariDataSource dataSource() {
            HikariDataSource dataSource = new HikariDataSource();
            dataSource.setPoolName("practice-consistency");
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
        JudgeDouble judgeDouble() {
            return new JudgeDouble();
        }

        @Bean
        ModelRouterService modelRouterService(JudgeDouble judgeDouble) {
            return judgeDouble.service();
        }

        @Bean
        OssStorageService ossStorageService() {
            return (OssStorageService) Proxy.newProxyInstance(
                    OssStorageService.class.getClassLoader(),
                    new Class<?>[]{OssStorageService.class},
                    (proxy, method, args) -> {
                        throw new UnsupportedOperationException(
                                "练习与错题链路不应调用对象存储：" + method.getName());
                    }
            );
        }

        @Bean("questionParseExecutor")
        Executor questionParseExecutor() {
            return Runnable::run;
        }


        @Bean
        QuestionPlatformService questionPlatformService(
                JdbcTemplate jdbcTemplate,
                ObjectMapper objectMapper,
                ModelRouterService modelRouterService,
                OssStorageService ossStorageService,
                @Qualifier("questionParseExecutor") Executor questionParseExecutor
        ) {
            return new QuestionPlatformServiceImpl(
                    jdbcTemplate,
                    objectMapper,
                    modelRouterService,
                    ossStorageService,
                    questionParseExecutor,
                    "target/practice-consistency-uploads"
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
        judge = context.getBean(JudgeDouble.class);
        judge.resetCalls();
        judge.respondsWithScore("deepseek-r1", 70, true);
    }

    @AfterEach
    void cleanUp() {
        if (jdbc == null) {
            return;
        }
        for (String userId : createdUsers) {
            jdbc.update("DELETE FROM mistake_record WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM practice_answer WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM practice_session WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM user_question_library WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM question_item WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM question_set WHERE user_id = ?", userId);
        }
        createdUsers.clear();
    }

    // ---------------------------------------------------------------- 错题导入

    @Test
    void duplicateImportOfSameAnswerCreatesSingleMistake() {
        String userId = newUser();
        String questionId = newQuestion(userId, "single", "传输层协议有哪些？", "A", List.of("A. TCP", "B. IP"));
        String sessionId = newSession(userId, List.of(questionId));
        String answerId = submit(sessionId, userId, Map.of(questionId, "B")).answerId(questionId);

        Map<String, Object> first = service.importPracticeAnswerToMistake(userId, answerId);
        Map<String, Object> second = service.importPracticeAnswerToMistake(userId, answerId);

        assertEquals(1, mistakeCount(userId, answerId), "同一答案重复导入只能产生一条错题");
        assertEquals(1, mistakeSourceCount(userId, answerId), "错题必须带有唯一的来源答题记录关联");
        assertEquals(first.get("mistakeId"), second.get("mistakeId"), "重复导入应返回同一条错题");
        assertEquals(Boolean.FALSE, first.get("alreadyImported"));
        assertEquals(Boolean.TRUE, second.get("alreadyImported"));
        assertEquals(1, importedFlag(answerId));
    }

    @Test
    void concurrentImportOfSameAnswerCreatesSingleMistake() {
        String userId = newUser();
        String questionId = newQuestion(userId, "single", "并发导入题", "A", List.of("A. TCP", "B. IP"));
        String sessionId = newSession(userId, List.of(questionId));
        String answerId = submit(sessionId, userId, Map.of(questionId, "B")).answerId(questionId);

        List<Object> results = runConcurrently(8, index -> service.importPracticeAnswerToMistake(userId, answerId));

        assertEquals(1, mistakeCount(userId, answerId), "并发导入只能产生一条错题");
        assertEquals(1, mistakeSourceCount(userId, answerId), "并发导入只能留下一条来源关联");
        Object mistakeId = null;
        for (Object result : results) {
            assertFalse(result instanceof Throwable, () -> "并发导入不应失败：" + result);
            Map<?, ?> payload = (Map<?, ?>) result;
            assertEquals(Boolean.TRUE, payload.get("imported"));
            if (mistakeId == null) {
                mistakeId = payload.get("mistakeId");
            }
            assertEquals(mistakeId, payload.get("mistakeId"), "并发导入应返回同一条错题 ID");
        }
        assertEquals(1, importedFlag(answerId));
    }

    @Test
    void failedMistakeInsertRollsBackAndCanBeRetried() {
        String userId = newUser();
        String questionId = newQuestion(userId, "single", "写入异常题", "A", List.of("A. TCP", "B. IP"));
        String sessionId = newSession(userId, List.of(questionId));
        String answerId = submit(sessionId, userId, Map.of(questionId, "B")).answerId(questionId);

        jdbc.execute("""
                CREATE TRIGGER trg_practice_consistency_force_failure
                BEFORE INSERT ON mistake_record
                FOR EACH ROW
                BEGIN
                    IF NEW.user_id = '%s' THEN
                        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'forced mistake insert failure';
                    END IF;
                END
                """.formatted(userId));
        try {
            assertThrows(RuntimeException.class, () -> service.importPracticeAnswerToMistake(userId, answerId));
            assertEquals(0, mistakeCount(userId, answerId), "写入失败后不能留下错题记录");
            assertEquals(0, mistakeSourceCount(userId, answerId), "写入失败后不能留下来源关联");
            assertEquals(0, importedFlag(answerId), "写入失败后不能留下“已导入”标记");
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS trg_practice_consistency_force_failure");
        }

        Map<String, Object> retried = service.importPracticeAnswerToMistake(userId, answerId);
        assertEquals(Boolean.TRUE, retried.get("imported"));
        assertEquals(1, mistakeCount(userId, answerId));
        assertEquals(1, mistakeSourceCount(userId, answerId));
        assertEquals(1, importedFlag(answerId));
    }

    @Test
    void schemaUpgradeIsIncrementalAndKeepsLegacyMistakes() {
        String userId = newUser();
        // 模拟改造前的库：没有来源字段与唯一键，只有历史错题。
        jdbc.execute("ALTER TABLE mistake_record DROP INDEX uk_mistake_user_source_answer");
        jdbc.execute("ALTER TABLE mistake_record DROP COLUMN source_answer_id");
        jdbc.execute("ALTER TABLE mistake_record DROP COLUMN source_type");
        jdbc.execute("ALTER TABLE practice_answer DROP COLUMN judge_source");
        try {
            jdbc.update("""
                    INSERT INTO mistake_record
                        (mistake_id, user_id, record_date, knowledge_point, error_point, question, analysis, images)
                    VALUES (?, ?, CURRENT_DATE, '传输层', '历史错题', '改造前的历史错题', '历史解析', '[]')
                    """, "MIST-LEGACY-1", userId);
            jdbc.update("""
                    INSERT INTO mistake_record
                        (mistake_id, user_id, record_date, knowledge_point, error_point, question, analysis, images)
                    VALUES (?, ?, CURRENT_DATE, '传输层', '历史错题', '改造前的历史错题二', '历史解析', '[]')
                    """, "MIST-LEGACY-2", userId);

            DriverManagerDataSource schemaDataSource = new DriverManagerDataSource(DB_URL, DB_USER, DB_PASSWORD);
            schemaDataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
            new DatabaseSchemaInitializer(schemaDataSource).run(null);

            assertEquals(2, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM mistake_record WHERE user_id = ?", Integer.class, userId),
                    "增量变更不能清空历史错题");
            assertEquals(2, jdbc.queryForObject("""
                    SELECT COUNT(*) FROM mistake_record WHERE user_id = ? AND source_answer_id IS NULL
                    """, Integer.class, userId), "历史错题不能伪造来源关联");
            assertTrue(indexPresent("mistake_record", "uk_mistake_user_source_answer"), "唯一索引应被补齐");
            assertTrue(columnPresent("practice_answer", "judge_source"), "判分来源列应被补齐");
        } finally {
            DriverManagerDataSource schemaDataSource = new DriverManagerDataSource(DB_URL, DB_USER, DB_PASSWORD);
            schemaDataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
            new DatabaseSchemaInitializer(schemaDataSource).run(null);
        }
    }

    @Test
    void anotherAccountCannotImportSomeoneElsesAnswer() {
        String owner = newUser();
        String intruder = newUser();
        String questionId = newQuestion(owner, "single", "越权导入题", "A", List.of("A. TCP", "B. IP"));
        String sessionId = newSession(owner, List.of(questionId));
        String answerId = submit(sessionId, owner, Map.of(questionId, "B")).answerId(questionId);

        assertThrows(BusinessException.class, () -> service.importPracticeAnswerToMistake(intruder, answerId));
        assertEquals(0, mistakeCount(owner, answerId));
        assertEquals(0, importedFlag(answerId));
        assertTrue(mistakeCountForUser(intruder) == 0);
        // 越权读取/删除练习同样被拒绝，且不改变归属人数据。
        assertThrows(BusinessException.class, () -> service.getPractice(intruder, sessionId));
        assertThrows(BusinessException.class, () -> service.deletePractice(intruder, sessionId));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM practice_answer WHERE session_id = ?", Integer.class, sessionId));
    }

    // ---------------------------------------------------------------- 练习提交

    @Test
    void repeatedSubmitReturnsFrozenResultWithoutScoringAgain() {
        String userId = newUser();
        String questionId = newQuestion(userId, "subjective", "简述 TCP 三次握手", "SYN, SYN-ACK, ACK", List.of());
        String sessionId = newSession(userId, List.of(questionId));
        Map<String, Object> answers = Map.of(questionId, "第一次作答");

        Map<String, Object> first = service.submitPractice(userId, sessionId, Map.of("answers", answers));
        Map<String, Object> second = service.submitPractice(userId, sessionId, Map.of("answers", answers));

        assertEquals(totalScore(first), totalScore(second), "相同请求重试必须返回既有成绩");
        assertEquals(answerIds(first), answerIds(second), "重试不能生成新的答题记录");
        assertEquals(1, judge.calls(), "重复提交不能重复调用模型判分");
        assertEquals("submitted", jdbc.queryForObject(
                "SELECT status FROM practice_session WHERE session_id = ?", String.class, sessionId));
    }

    @Test
    void resubmittingAfterSuccessCannotRewriteTheFrozenScore() {
        String userId = newUser();
        String questionId = newQuestion(userId, "single", "已提交后改答案", "A", List.of("A. TCP", "B. IP"));
        String sessionId = newSession(userId, List.of(questionId));

        Map<String, Object> correctSubmission = service.submitPractice(
                userId, sessionId, Map.of("answers", Map.of(questionId, "A")));
        assertEquals(0, new BigDecimal("100").compareTo(totalScore(correctSubmission)));

        Map<String, Object> replay = service.submitPractice(
                userId, sessionId, Map.of("answers", Map.of(questionId, "B")));

        assertEquals(0, new BigDecimal("100").compareTo(totalScore(replay)), "已提交测验不能因重交而改写成绩");
        assertEquals("A", jdbc.queryForObject(
                "SELECT user_answer FROM practice_answer WHERE session_id = ? AND question_item_id = ?",
                String.class, sessionId, questionId));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM practice_answer WHERE session_id = ?", Integer.class, sessionId));
    }

    @Test
    void concurrentSubmitKeepsSingleConsistentResult() throws Exception {
        String userId = newUser();
        String subjectiveId = newQuestion(userId, "subjective", "并发主观题", "三次握手", List.of());
        String objectiveId = newQuestion(userId, "single", "并发客观题", "A", List.of("A. TCP", "B. IP"));
        String sessionId = newSession(userId, List.of(subjectiveId, objectiveId));

        CountDownLatch modelEntered = new CountDownLatch(1);
        judge.respondsWith((stem, standardAnswer, userAnswer, analysis) -> {
            modelEntered.countDown();
            try {
                Thread.sleep(400);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return Map.of("provider", "deepseek-r1", "score", 60, "isCorrect", true,
                    "comment", "模型判分说明", "analysis", "解析");
        });

        List<Map<String, Object>> submissions = List.of(
                Map.of(subjectiveId, "客户端发送 SYN", objectiveId, "A"),
                Map.of(subjectiveId, "服务端返回 SYN-ACK", objectiveId, "B")
        );
        List<Object> results = runConcurrently(2, index ->
                service.submitPractice(userId, sessionId, Map.of("answers", submissions.get(index))));
        assertTrue(modelEntered.await(5, TimeUnit.SECONDS), "主观题判分应被调用一次以进入并发窗口");

        List<Object> successes = new ArrayList<>();
        for (Object result : results) {
            if (result instanceof Map<?, ?> map) {
                successes.add(map);
            } else {
                assertTrue(result instanceof BusinessException,
                        () -> "并发提交失败方必须是可理解的业务异常：" + result);
            }
        }
        assertFalse(successes.isEmpty(), "并发提交至少要有一方成功");

        BigDecimal storedTotal = jdbc.queryForObject(
                "SELECT total_score FROM practice_session WHERE session_id = ?", BigDecimal.class, sessionId);
        assertEquals("submitted", jdbc.queryForObject(
                "SELECT status FROM practice_session WHERE session_id = ?", String.class, sessionId));
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM practice_answer WHERE session_id = ?", Integer.class, sessionId));
        assertEquals(0, storedTotal.compareTo(persistedScoreTotal(sessionId)),
                "总分必须与已保存的逐题得分一致");
        for (Object success : successes) {
            assertEquals(0, storedTotal.compareTo(totalScore((Map<String, Object>) success)),
                    "所有成功响应都必须返回同一份成绩");
        }
        assertEquals(1, judge.calls(), "并发提交只能触发一次主观题判分");
    }

    @Test
    void subjectiveModelFailureIsNotSavedAsAScore() {
        String userId = newUser();
        String questionId = newQuestion(userId, "subjective", "模型故障主观题", "SYN, SYN-ACK, ACK", List.of());
        String sessionId = newSession(userId, List.of(questionId));
        Map<String, Object> answers = Map.of(questionId, "客户端和服务端交换三次报文");

        judge.failsWith(new IllegalStateException("judge service unavailable"));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.submitPractice(userId, sessionId, Map.of("answers", answers)));
        assertTrue(String.valueOf(failure.getMessage()).contains("评分"),
                () -> "失败原因需要明确指出自动评分不可用：" + failure.getMessage());
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM practice_answer WHERE session_id = ?", Integer.class, sessionId),
                "评分失败不能保存任何成绩");
        assertEquals("not_started", jdbc.queryForObject(
                "SELECT status FROM practice_session WHERE session_id = ?", String.class, sessionId),
                "评分失败后测验应恢复为可重试状态");
        assertTrue(jdbc.queryForObject(
                "SELECT total_score FROM practice_session WHERE session_id = ?", BigDecimal.class, sessionId) == null);

        judge.respondsWithScore("deepseek-r1", 80, true);
        Map<String, Object> retried = service.submitPractice(userId, sessionId, Map.of("answers", answers));

        assertEquals(0, new BigDecimal("80").compareTo(totalScore(retried)), "重试后应保存真实评分");
        assertEquals("submitted", jdbc.queryForObject(
                "SELECT status FROM practice_session WHERE session_id = ?", String.class, sessionId));
        assertEquals(2, judge.calls(), "失败一次 + 重试一次，共两次模型调用");
    }

    @Test
    void heuristicFallbackOfAFailedModelCallIsNotTreatedAsANormalScore() {
        String userId = newUser();
        String questionId = newQuestion(userId, "subjective", "降级判分主观题", "SYN, SYN-ACK, ACK", List.of());
        String sessionId = newSession(userId, List.of(questionId));

        judge.respondsWithScore("deepseek-r1-fallback", 30, false);

        assertThrows(BusinessException.class, () -> service.submitPractice(
                userId, sessionId, Map.of("answers", Map.of(questionId, "只写了一句话"))));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM practice_answer WHERE session_id = ?", Integer.class, sessionId),
                "模型降级结果不能当作正常得分保存");
    }

    @Test
    void localDeterministicJudgingIsStillAcceptedAsANormalScore() {
        String userId = newUser();
        String questionId = newQuestion(userId, "subjective", "本地判分主观题", "SYN, SYN-ACK, ACK", List.of());
        String sessionId = newSession(userId, List.of(questionId));

        judge.respondsWithScore("mock-deepseek-r1", 60, true);

        Map<String, Object> submitted = service.submitPractice(
                userId, sessionId, Map.of("answers", Map.of(questionId, "SYN、SYN-ACK、ACK")));
        assertEquals(0, new BigDecimal("60").compareTo(totalScore(submitted)));
    }

    @Test
    void submitRejectsUnknownQuestionsAndReportsMissingSession() {
        String userId = newUser();
        String questionId = newQuestion(userId, "single", "参数校验题", "A", List.of("A. TCP", "B. IP"));
        String sessionId = newSession(userId, List.of(questionId));

        BusinessException unknownQuestion = assertThrows(BusinessException.class, () -> service.submitPractice(
                userId, sessionId, Map.of("answers", Map.of("Q-NOT-IN-SESSION", "A"))));
        assertEquals(400, unknownQuestion.getCode());
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM practice_answer WHERE session_id = ?", Integer.class, sessionId));

        BusinessException missingSession = assertThrows(BusinessException.class, () -> service.submitPractice(
                userId, "PRAC-NOT-EXISTS", Map.of("answers", Map.of())));
        assertEquals(404, missingSession.getCode());

        BusinessException otherAccount = assertThrows(BusinessException.class, () -> service.submitPractice(
                newUser(), sessionId, Map.of("answers", Map.of(questionId, "A"))));
        assertEquals(404, otherAccount.getCode(), "越权访问不能泄露测验是否存在");
        assertEquals("not_started", jdbc.queryForObject(
                "SELECT status FROM practice_session WHERE session_id = ?", String.class, sessionId));
    }

    @Test
    void missingAnswersScoreZeroWithoutCallingTheModel() {
        String userId = newUser();
        String questionId = newQuestion(userId, "subjective", "缺答案主观题", "SYN, SYN-ACK, ACK", List.of());
        String sessionId = newSession(userId, List.of(questionId));

        Map<String, Object> submitted = service.submitPractice(userId, sessionId, Map.of("answers", Map.of()));

        assertEquals(0, BigDecimal.ZERO.compareTo(totalScore(submitted)));
        assertEquals("", jdbc.queryForObject(
                "SELECT user_answer FROM practice_answer WHERE session_id = ?", String.class, sessionId));
        assertEquals(0, judge.calls(), "未作答不应调用模型判分");
    }

    // ---------------------------------------------------------------- 原有业务链路

    @Test
    void createSubmitAndImportFlowStillWorksEndToEnd() {
        String userId = newUser();
        String setId = newSet(userId);
        String rightId = newQuestionInSet(setId, userId, "single", "端到端正确题", "A", List.of("A. TCP", "B. IP"));
        String wrongId = newQuestionInSet(setId, userId, "single", "端到端错题", "A", List.of("A. TCP", "B. IP"));
        jdbc.update("INSERT INTO user_question_library (user_id, question_item_id, set_id, relation_type) VALUES (?, ?, ?, 'favorite')",
                userId, rightId, setId);
        jdbc.update("INSERT INTO user_question_library (user_id, question_item_id, set_id, relation_type) VALUES (?, ?, ?, 'favorite')",
                userId, wrongId, setId);

        Map<String, Object> practice = service.createPractice(userId, Map.of("setId", setId));
        String sessionId = String.valueOf(practice.get("sessionId"));
        Submissions submission = submit(sessionId, userId, Map.of(rightId, "A", wrongId, "B"));

        assertEquals("submitted", jdbc.queryForObject(
                "SELECT status FROM practice_session WHERE session_id = ?", String.class, sessionId));
        assertTrue(totalScore(submission.response).compareTo(BigDecimal.ZERO) > 0);

        String wrongAnswerId = submission.answerId(wrongId);
        Map<String, Object> imported = service.importPracticeAnswerToMistake(userId, wrongAnswerId);
        Map<String, Object> reimported = service.importPracticeAnswerToMistake(userId, wrongAnswerId);

        assertEquals(Boolean.TRUE, imported.get("imported"));
        assertEquals(Boolean.TRUE, reimported.get("alreadyImported"));
        assertEquals(1, mistakeCount(userId, wrongAnswerId));
        assertNotNull(jdbc.queryForObject(
                "SELECT question FROM mistake_record WHERE user_id = ? AND source_answer_id = ?",
                String.class, userId, wrongAnswerId));
        assertTrue(jdbc.queryForObject(
                "SELECT question FROM mistake_record WHERE user_id = ? AND source_answer_id = ?",
                String.class, userId, wrongAnswerId).contains("端到端错题"));
    }

    // ---------------------------------------------------------------- helpers

    private record Submissions(Map<String, Object> response, Map<String, String> answerIds) {
        String answerId(String questionId) {
            String answerId = answerIds.get(questionId);
            assertNotNull(answerId, () -> "缺少题目 " + questionId + " 的答题记录");
            return answerId;
        }
    }

    private Submissions submit(String sessionId, String userId, Map<String, String> answers) {
        Map<String, Object> response = service.submitPractice(userId, sessionId, Map.of("answers", answers));
        Map<String, String> answerIds = new LinkedHashMap<>();
        for (Map<String, Object> row : answerRows(response)) {
            answerIds.put(String.valueOf(row.get("questionItemId")), String.valueOf(row.get("answerId")));
        }
        return new Submissions(response, answerIds);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> answerRows(Map<String, Object> practice) {
        Object answers = practice.get("answers");
        return answers instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }

    private BigDecimal totalScore(Map<String, Object> practice) {
        Object value = practice.get("totalScore");
        return value == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(value));
    }

    private List<String> answerIds(Map<String, Object> practice) {
        return answerRows(practice).stream().map(row -> String.valueOf(row.get("answerId"))).sorted().toList();
    }

    private BigDecimal persistedScoreTotal(String sessionId) {
        return jdbc.queryForObject(
                "SELECT COALESCE(SUM(score), 0) FROM practice_answer WHERE session_id = ?",
                BigDecimal.class, sessionId);
    }

    /** 按题干统计该用户对应的错题条数，修复前（无来源字段）也能真实反映重复插入。 */
    private int mistakeCount(String userId, String answerId) {
        String stem = jdbc.queryForObject("""
                SELECT q.stem FROM practice_answer a
                JOIN question_item q ON q.question_item_id = a.question_item_id
                WHERE a.answer_id = ?
                """, String.class, answerId);
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM mistake_record WHERE user_id = ? AND question LIKE ?",
                Integer.class, userId, "%" + stem + "%");
    }

    private int mistakeSourceCount(String userId, String answerId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM mistake_record WHERE user_id = ? AND source_answer_id = ?",
                Integer.class, userId, answerId);
    }

    private boolean columnPresent(String tableName, String columnName) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?
                """, Integer.class, tableName, columnName);
        return count != null && count > 0;
    }

    private boolean indexPresent(String tableName, String indexName) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ?
                """, Integer.class, tableName, indexName);
        return count != null && count > 0;
    }

    private int mistakeCountForUser(String userId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM mistake_record WHERE user_id = ?", Integer.class, userId);
    }

    private int importedFlag(String answerId) {
        return jdbc.queryForObject(
                "SELECT imported_to_mistake FROM practice_answer WHERE answer_id = ?", Integer.class, answerId);
    }

    private String newUser() {        String userId = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        createdUsers.add(userId);
        return userId;
    }

    private String newSet(String userId) {
        String setId = "SET" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        jdbc.update("""
                INSERT INTO question_set
                    (set_id, user_id, course_name, title, set_type, scope, difficulty, question_count,
                     knowledge_points, summary, source_name, parse_status, parse_message)
                VALUES (?, ?, ?, '一致性测试题集', 'comprehensive', 'mine', '中等', 2, '[]', '测试题集', '测试', 'parsed', '已解析')
                """, setId, userId, COURSE);
        return setId;
    }

    private String newQuestion(String userId, String type, String stem, String answer, List<String> options) {
        return insertQuestion(null, userId, type, stem, answer, options);
    }

    private String newQuestionInSet(String setId, String userId, String type, String stem, String answer, List<String> options) {
        return insertQuestion(setId, userId, type, stem, answer, options);
    }

    private String insertQuestion(String setId, String userId, String type, String stem, String answer, List<String> options) {
        String questionId = "Q" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        jdbc.update("""
                INSERT INTO question_item
                    (question_item_id, display_order, set_id, user_id, course_name, question_type, stem,
                     options_json, answer, analysis, knowledge_points, image_urls, source_type)
                VALUES (?, 0, ?, ?, ?, ?, ?, ?, ?, ?, '["传输层"]', '[]', 'generated')
                """,
                questionId, setId, userId, COURSE, type, stem, toJson(options), answer, "解析：" + stem);
        return questionId;
    }

    private String newSession(String userId, List<String> questionIds) {
        String sessionId = "PRAC" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        Map<String, Double> allocation = new LinkedHashMap<>();
        double base = Math.floor((100.0 / questionIds.size()) * 10.0) / 10.0;
        double assigned = 0;
        for (int index = 0; index < questionIds.size(); index++) {
            double score = index == questionIds.size() - 1
                    ? Math.round((100.0 - assigned) * 10.0) / 10.0
                    : base;
            allocation.put(questionIds.get(index), score);
            assigned = Math.round((assigned + score) * 10.0) / 10.0;
        }
        jdbc.update("""
                INSERT INTO practice_session
                    (session_id, user_id, course_name, title, purpose, source_mode, knowledge_points,
                     question_ids, status, model_trace)
                VALUES (?, ?, ?, '一致性测验', '每日小练', 'hybrid', '["传输层"]', ?, 'not_started', ?)
                """,
                sessionId, userId, COURSE, toJson(questionIds),
                toJson(Map.of("scoreAllocation", allocation, "scoreMode", "local_even")));
        return sessionId;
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
