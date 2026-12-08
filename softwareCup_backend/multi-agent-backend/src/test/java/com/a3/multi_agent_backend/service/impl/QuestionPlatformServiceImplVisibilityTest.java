package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.service.ModelRouterService;
import com.a3.multi_agent_backend.service.OssStorageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuestionPlatformServiceImplVisibilityTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Mock
    private ModelRouterService modelRouterService;

    @Mock
    private OssStorageService ossStorageService;

    private final Path uploadDir = Path.of("target", "visibility-test-uploads");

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
    void adminUploadProgressExcludesEveryUserOwnedOrGeneratedSet() {
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        when(jdbcTemplate.queryForList(sqlCaptor.capture(), any(Object[].class))).thenReturn(List.of());

        service.listUploadProgress(null, null);

        String sql = normalized(sqlCaptor.getValue());
        assertTrue(sql.contains("scope = 'public'"));
        assertTrue(sql.contains("user_id is null"));
        assertTrue(sql.contains("set_type <> 'generated'"));
    }

    @Test
    void adminAllSetsExcludesEveryUserOwnedOrGeneratedSet() {
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        when(jdbcTemplate.queryForObject(anyString(), any(Class.class))).thenReturn(1);
        when(jdbcTemplate.queryForList(sqlCaptor.capture(), any(Object[].class))).thenReturn(List.of());

        service.listQuestionSets(null, "all", "all", null, null);

        String sql = normalized(sqlCaptor.getValue());
        assertTrue(sql.contains("user_id is null"));
        assertTrue(sql.contains("set_type <> 'generated'"));
    }

    @Test
    void personalSetDetailIsVisibleOnlyToItsOwnerAndNeverToAdmin() {
        Map<String, Object> personalSet = new LinkedHashMap<>();
        personalSet.put("setId", "SET-personal");
        personalSet.put("userId", "user-1");
        personalSet.put("setType", "generated");
        personalSet.put("scope", "mine");
        personalSet.put("title", "Personal set");
        when(jdbcTemplate.queryForMap(anyString(), any(Object[].class))).thenReturn(personalSet);

        BusinessException otherUserError = assertThrows(
                BusinessException.class,
                () -> service.getQuestionSetDetail("SET-personal", "user-2")
        );
        BusinessException adminError = assertThrows(
                BusinessException.class,
                () -> service.getAdminQuestionSetDetail("SET-personal")
        );

        assertEquals(403, otherUserError.getCode());
        assertEquals(403, adminError.getCode());
    }

    private String normalized(String sql) {
        return sql.replaceAll("\\s+", " ").trim().toLowerCase();
    }
}
