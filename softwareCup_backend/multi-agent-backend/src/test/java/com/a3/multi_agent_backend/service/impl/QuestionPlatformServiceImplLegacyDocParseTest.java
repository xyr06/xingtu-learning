package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.service.ModelRouterService;
import com.a3.multi_agent_backend.service.OssStorageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;

class QuestionPlatformServiceImplLegacyDocParseTest {

    @TempDir
    Path uploadDir;

    @Test
    void extractsTextFromConfiguredLegacyDocFixture() throws Exception {
        String fixture = System.getProperty("legacy.doc.fixture", "");
        assumeTrue(!fixture.isBlank(), "set -Dlegacy.doc.fixture to an actual .doc file");
        Path docPath = Path.of(fixture);
        assumeTrue(Files.isRegularFile(docPath), "missing local fixture: " + docPath);

        QuestionPlatformServiceImpl service = new QuestionPlatformServiceImpl(
                mock(JdbcTemplate.class),
                new ObjectMapper(),
                mock(ModelRouterService.class),
                mock(OssStorageService.class),
                Runnable::run,
                uploadDir.toString()
        );

        Method method = QuestionPlatformServiceImpl.class.getDeclaredMethod("extractLegacyDocText", Path.class);
        method.setAccessible(true);
        String text = (String) method.invoke(service, docPath);

        assertTrue(text.length() > 100, "expected substantial text from the legacy DOC fixture");
        assertFalse(text.startsWith("DOC 文本抽取失败"));
        assertFalse(text.startsWith("DOC 未抽取到文本"));
    }
}
