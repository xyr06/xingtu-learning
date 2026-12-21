package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.service.ModelRouterService;
import com.a3.multi_agent_backend.service.OssStorageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuestionPlatformServiceImplReparseTest {

    @TempDir
    Path uploadDir;

    @Test
    void removesQuestionRelationsBeforeRemovingQuestions() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);

        QuestionPlatformServiceImpl service = new QuestionPlatformServiceImpl(
                jdbcTemplate,
                new ObjectMapper(),
                mock(ModelRouterService.class),
                mock(OssStorageService.class),
                Runnable::run,
                uploadDir.toString()
        );

        Method method = QuestionPlatformServiceImpl.class.getDeclaredMethod("deleteQuestionsForReparse", String.class);
        method.setAccessible(true);
        method.invoke(service, "SET-1");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, times(6)).update(sql.capture(), any(Object[].class));
        List<String> statements = sql.getAllValues().stream()
                .map(value -> value.replaceAll("\\s+", " ").trim().toLowerCase())
                .toList();

        assertTrue(statements.stream().anyMatch(value -> value.startsWith("delete from question_knowledge_mapping")));
        assertTrue(statements.stream().anyMatch(value -> value.startsWith("delete from practice_answer")));
        assertTrue(statements.stream().anyMatch(value -> value.startsWith("delete from user_question_library")));
        assertEquals("delete from question_item where set_id = ?", statements.get(statements.size() - 1));
    }
}
