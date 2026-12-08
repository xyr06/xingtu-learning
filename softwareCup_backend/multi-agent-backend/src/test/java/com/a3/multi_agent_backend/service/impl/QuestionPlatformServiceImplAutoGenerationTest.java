package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.service.ModelRouterService;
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

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuestionPlatformServiceImplAutoGenerationTest {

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
    void returnsFiveDayContextWithCountsAndKnowledgeClues() {
        stubSources(sampleNotes(), sampleMistakes());

        Map<String, Object> context = service.getAutoGenerationContext("user-1", 5);

        assertEquals(5, context.get("days"));
        assertEquals(1, context.get("noteCount"));
        assertEquals(1, context.get("mistakeCount"));
        assertEquals(2, context.get("sourceCount"));
        assertEquals(true, context.get("canGenerate"));
        assertEquals("", context.get("unavailableReason"));
        LocalDate start = LocalDate.parse(String.valueOf(context.get("startDate")));
        LocalDate end = LocalDate.parse(String.valueOf(context.get("endDate")));
        assertEquals(4, ChronoUnit.DAYS.between(start, end));
        List<?> clues = assertInstanceOf(List.class, context.get("knowledgeClues"));
        assertTrue(clues.contains("TCP 拥塞控制"));
        assertTrue(clues.contains("三次握手与四次挥手"));
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void autoPreviewPassesRawSourcesToModelAndReturnsImportReadyMetadata() {
        List<Map<String, Object>> notes = sampleNotes();
        List<Map<String, Object>> mistakes = sampleMistakes();
        stubSources(notes, mistakes);
        when(modelRouterService.generatePersonalQuestions(anyString(), anyString(), anyList(), anyList()))
                .thenReturn(sampleMixedQuestions());

        Map<String, Object> preview = service.previewAutoPersonalSet("user-1", Map.of(
                "days", 5,
                "courseName", "计算机网络",
                "title", "五日巩固测验",
                "need", "重点强化传输层",
                "revision", "增加一道对比慢启动与拥塞避免的题",
                "previousQuestions", List.of(Map.of("type", "single", "stem", "上一版题目"))
        ));

        ArgumentCaptor<String> needCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<List> notesCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<List> mistakesCaptor = ArgumentCaptor.forClass(List.class);
        verify(modelRouterService).generatePersonalQuestions(
                eq("计算机网络"),
                needCaptor.capture(),
                notesCaptor.capture(),
                mistakesCaptor.capture()
        );
        assertTrue(needCaptor.getValue().contains("自动组卷模式"));
        assertTrue(needCaptor.getValue().contains("上一版题目 JSON"));
        assertTrue(needCaptor.getValue().contains("增加一道对比慢启动与拥塞避免的题"));
        assertEquals(notes, notesCaptor.getValue());
        assertEquals(mistakes, mistakesCaptor.getValue());

        assertEquals("五日巩固测验", preview.get("title"));
        assertEquals("计算机网络", preview.get("courseName"));
        assertEquals("generated", preview.get("setType"));
        assertEquals("mixed", preview.get("questionType"));
        assertEquals(5, preview.get("count"));
        assertInstanceOf(List.class, preview.get("questions"));
        assertInstanceOf(String.class, preview.get("sourceSummary"));
        assertInstanceOf(List.class, preview.get("knowledgePoints"));

        Map<String, Integer> distribution = (Map<String, Integer>) preview.get("typeDistribution");
        assertEquals(1, distribution.get("single"));
        assertEquals(1, distribution.get("multiple"));
        assertEquals(1, distribution.get("judge"));
        assertEquals(1, distribution.get("fill"));
        assertEquals(1, distribution.get("subjective"));
    }

    @Test
    void rejectsAutoPreviewWhenRecentRecordsAreEmpty() {
        stubSources(List.of(), List.of());

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.previewAutoPersonalSet("user-1", Map.of("days", 5))
        );

        assertEquals(ErrorCode.AUTO_GENERATION_MATERIAL_MISSING.getCode(), exception.getCode());
        assertTrue(exception.getMessage().contains("近5天"));
        verifyNoInteractions(modelRouterService);
    }

    @Test
    void emptyContextExplainsWhyGenerationIsUnavailable() {
        stubSources(List.of(), List.of());

        Map<String, Object> context = service.getAutoGenerationContext("user-1", 5);

        assertEquals(false, context.get("canGenerate"));
        assertFalse(String.valueOf(context.get("unavailableReason")).isBlank());
    }

    @Test
    void modelRouterFallbackKeepsAutoMixAndManualCountCompatible() {
        ModelRouterServiceImpl router = new ModelRouterServiceImpl(new ObjectMapper().findAndRegisterModules());

        List<Map<String, Object>> autoQuestions = router.generatePersonalQuestions(
                "计算机网络",
                "自动组卷",
                sampleNotes(),
                sampleMistakes()
        );
        List<String> autoTypes = autoQuestions.stream()
                .map(question -> String.valueOf(question.get("type")))
                .distinct()
                .toList();
        assertTrue(autoQuestions.size() >= 5 && autoQuestions.size() <= 20);
        assertTrue(autoTypes.containsAll(List.of("single", "multiple", "judge", "fill", "subjective")));

        List<Map<String, Object>> manualQuestions = router.generatePersonalQuestions(
                "计算机网络",
                "知识点：TCP；题数：2；题目类型：single",
                List.of(),
                List.of()
        );
        assertEquals(2, manualQuestions.size());
    }

    private void stubSources(List<Map<String, Object>> notes, List<Map<String, Object>> mistakes) {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class);
            return sql.contains("FROM study_note") ? notes : mistakes;
        });
    }

    private List<Map<String, Object>> sampleNotes() {
        return List.of(new LinkedHashMap<>(Map.of(
                "noteId", "NOTE-1",
                "recordDate", LocalDate.now(),
                "title", "三次握手与四次挥手",
                "content", "握手建立双方收发能力，挥手分别关闭两个方向。",
                "images", "[]"
        )));
    }

    private List<Map<String, Object>> sampleMistakes() {
        return List.of(new LinkedHashMap<>(Map.of(
                "mistakeId", "MIST-1",
                "recordDate", LocalDate.now(),
                "knowledgePoint", "TCP 拥塞控制",
                "errorPoint", "混淆拥塞窗口与接收窗口",
                "question", "拥塞窗口由哪一端维护？",
                "answer", "发送端",
                "analysis", "拥塞窗口反映发送端对网络拥塞程度的估计。",
                "images", "[]"
        )));
    }

    private List<Map<String, Object>> sampleMixedQuestions() {
        List<Map<String, Object>> questions = new ArrayList<>();
        for (String type : List.of("single", "multiple", "judge", "fill", "subjective")) {
            Map<String, Object> question = new LinkedHashMap<>();
            question.put("type", type);
            question.put("stem", type + " 题干");
            question.put("options", List.of());
            question.put("answer", "标准答案");
            question.put("analysis", "题目解析");
            question.put("knowledgePoints", List.of("TCP 拥塞控制"));
            questions.add(question);
        }
        return questions;
    }
}
