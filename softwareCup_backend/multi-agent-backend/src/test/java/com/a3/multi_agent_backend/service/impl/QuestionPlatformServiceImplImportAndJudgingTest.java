package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.service.ModelRouterService;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.service.OssStorageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuestionPlatformServiceImplImportAndJudgingTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Mock
    private ModelRouterService modelRouterService;

    @Mock
    private OssStorageService ossStorageService;

    @TempDir
    Path uploadDir;

    private QuestionPlatformServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new QuestionPlatformServiceImpl(
                jdbcTemplate,
                new ObjectMapper().findAndRegisterModules(),
                modelRouterService,
                ossStorageService,
                Runnable::run,
                uploadDir.toString()
        );
    }

    @Test
    void personalImportRejectsEmptyAndMalformedQuestionSetsBeforeWriting() {
        assertThrows(BusinessException.class, () -> service.importPersonalSet("user-1", Map.of("questions", List.of())));
        assertThrows(BusinessException.class, () -> service.importPersonalSet("user-1", Map.of("questions", List.of("invalid"))));
        assertThrows(BusinessException.class, () -> service.importPersonalSet("user-1", Map.of("questions", List.of(Map.of("stem", "missing answer")))));
        verifyNoInteractions(jdbcTemplate, modelRouterService);
    }

    @Test
    void personalImportRequiresAuthenticatedOwner() {
        assertThrows(BusinessException.class, () -> service.importPersonalSet(null, Map.of()));
        verifyNoInteractions(jdbcTemplate, modelRouterService);
    }

    @Test
    void importWritesParsedMetadataAndKeepsQuestionTypeAliasVisibleInMineList() {
        Map<String, Object> importedRow = importedSetRow();
        when(jdbcTemplate.queryForMap(anyString(), any(Object[].class))).thenReturn(importedRow);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class);
            return sql.contains("FROM question_set") ? List.of(importedRow) : List.of();
        });
        when(jdbcTemplate.queryForList(anyString(), eq(String.class), any(Object[].class))).thenReturn(List.of());
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class);
            return sql.contains("FROM question_set") ? 1 : 0;
        });

        Map<String, Object> question = new LinkedHashMap<>();
        question.put("questionType", "multiple");
        question.put("stem", "以下哪些属于传输层协议？");
        question.put("options", List.of("A. TCP", "B. IP", "C. UDP"));
        question.put("answer", "A,C");
        question.put("analysis", "TCP 与 UDP 均属于传输层协议。");
        question.put("knowledgePoints", List.of("传输层"));

        Map<String, Object> detail = service.importPersonalSet("user-1", Map.of(
                "courseName", "计算机网络",
                "title", "传输层巩固",
                "questions", List.of(question)
        ));

        assertEquals("parsed", detail.get("parseStatus"));

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate, atLeastOnce()).update(sqlCaptor.capture(), argsCaptor.capture());
        assertTrue(sqlCaptor.getAllValues().stream().noneMatch(sql -> sql.toLowerCase().contains("insert into question_bank")));
        String setInsertSql = null;
        Object[] questionInsertArgs = null;
        for (int index = 0; index < sqlCaptor.getAllValues().size(); index++) {
            String sql = sqlCaptor.getAllValues().get(index).replaceAll("\\s+", " ").trim().toLowerCase();
            if (sql.startsWith("insert into question_set")) {
                setInsertSql = sql;
            }
            if (sql.startsWith("insert into question_item")) {
                questionInsertArgs = argsCaptor.getAllValues().get(index);
            }
        }
        assertNotNull(setInsertSql);
        assertTrue(setInsertSql.contains("parse_status, parse_message, parse_completed_time"));
        assertTrue(setInsertSql.contains("'parsed'"));
        assertTrue(setInsertSql.contains("current_timestamp"));
        assertNotNull(questionInsertArgs);
        assertEquals("multiple", questionInsertArgs[10]);

        List<Map<String, Object>> mineSets = service.listQuestionSets(null, "mine", "all", null, "user-1");
        assertEquals(1, mineSets.size());
        assertEquals("parsed", mineSets.get(0).get("parseStatus"));
    }

    @Test
    void multipleChoiceComparisonIgnoresLabelOrderButNotDifferentSelections() throws Exception {
        Map<String, Object> question = Map.of(
                "questionType", "multiple",
                "answer", "C、A",
                "analysis", "标准答案为 A、C。",
                "options", List.of("A. TCP", "B. IP", "C. UDP")
        );

        Map<String, Object> reordered = judge(question, "A,C");
        Map<String, Object> different = judge(question, "A,B");

        assertEquals(100, reordered.get("score"));
        assertEquals(true, reordered.get("isCorrect"));
        assertEquals(0, different.get("score"));
        assertEquals(false, different.get("isCorrect"));
    }

    @Test
    void judgeQuestionNormalizesCommonEquivalentValues() throws Exception {
        Map<String, Object> correctQuestion = Map.of(
                "questionType", "judge",
                "answer", "正确",
                "analysis", "",
                "options", List.of("A. 正确", "B. 错误")
        );
        Map<String, Object> wrongQuestion = Map.of(
                "questionType", "judge",
                "answer", "false",
                "analysis", "",
                "options", List.of("A. 正确", "B. 错误")
        );

        assertEquals(100, judge(correctQuestion, "A").get("score"));
        assertEquals(100, judge(correctQuestion, "√").get("score"));
        assertEquals(100, judge(correctQuestion, "对").get("score"));
        assertEquals(100, judge(wrongQuestion, "B").get("score"));
        assertEquals(100, judge(wrongQuestion, "×").get("score"));
        assertEquals(100, judge(wrongQuestion, "错").get("score"));
    }

    @Test
    void blankSubjectiveAnswerShortCircuitsToZeroWithoutCallingModel() throws Exception {
        Map<String, Object> result = judge(Map.of(
                "questionType", "subjective",
                "stem", "简述 TCP 三次握手。",
                "answer", "客户端和服务端交换 SYN 与 ACK。",
                "analysis", "用于确认双方收发能力。"
        ), "   ");

        assertEquals(0, result.get("score"));
        assertFalse(Boolean.TRUE.equals(result.get("isCorrect")));
        assertTrue(String.valueOf(result.get("comment")).contains("未作答"));
        verifyNoInteractions(modelRouterService);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> judge(Map<String, Object> question, String userAnswer) throws Exception {
        Method method = QuestionPlatformServiceImpl.class.getDeclaredMethod("judgeQuestion", Map.class, String.class);
        method.setAccessible(true);
        return (Map<String, Object>) method.invoke(service, question, userAnswer);
    }

    private Map<String, Object> importedSetRow() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("setId", "SET-imported");
        row.put("userId", "user-1");
        row.put("courseName", "计算机网络");
        row.put("title", "传输层巩固");
        row.put("setType", "generated");
        row.put("scope", "mine");
        row.put("difficulty", "个性化");
        row.put("questionCount", 1);
        row.put("knowledgePoints", "[\"传输层\"]");
        row.put("summary", "根据近期学习记录生成。");
        row.put("exportFormats", "pdf,docx");
        row.put("sourceName", "DeepSeek-R1");
        row.put("parseStatus", "parsed");
        row.put("parseMessage", "个性化题集已审核通过并导入");
        row.put("parseCompletedTime", LocalDateTime.now());
        return row;
    }
}
