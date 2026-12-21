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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuestionPlatformServiceImplPdfParseTest {

    @TempDir
    Path uploadDir;

    @Test
    void rendersActualQuestionAndAnswerPdfsAndMergesByQuestionNo() throws Exception {
        Path questionPdf = Path.of("..", "..", ".codex_tmp", "pdf-fixtures", "exam-question.pdf").normalize();
        Path answerPdf = Path.of("..", "..", ".codex_tmp", "pdf-fixtures", "exam-answer.pdf").normalize();
        assumeTrue(Files.isRegularFile(questionPdf), "missing local fixture: " + questionPdf);
        assumeTrue(Files.isRegularFile(answerPdf), "missing local fixture: " + answerPdf);

        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);

        ModelRouterService modelRouterService = mock(ModelRouterService.class);
        List<List<String>> imageBatches = new ArrayList<>();
        when(modelRouterService.parseMaterialImages(anyString(), anyString(), anyList(), anyString(), anyList()))
                .thenAnswer(invocation -> {
                    String batchTitle = invocation.getArgument(1);
                    List<String> images = invocation.getArgument(2);
                    imageBatches.add(images);
                    if (batchTitle.contains("exam-answer")) {
                        return parsedResult(List.of(Map.of(
                                "questionNo", "1",
                                "type", "single",
                                "stem", "",
                                "options", List.of(),
                                "answer", "C",
                                "analysis", "答案文件给出的解析",
                                "knowledgePoints", List.of("网络层")
                        )));
                    }
                    return parsedResult(List.of(Map.of(
                            "questionNo", "1",
                            "type", "single",
                            "stem", "下列关于网络层数据平面的说法，正确的是哪一项？",
                            "options", List.of("A 错误项", "B 错误项", "C 正确项", "D 错误项"),
                            "answer", "",
                            "analysis", "",
                            "knowledgePoints", List.of("网络层"),
                            "imageRegions", List.of(Map.of(
                                    "sourcePage", 1,
                                    "x", 0.15,
                                    "y", 0.20,
                                    "width", 0.45,
                                    "height", 0.35,
                                    "caption", "测试题图"
                            ))
                    )));
                });

        OssStorageService ossStorageService = mock(OssStorageService.class);
        QuestionPlatformServiceImpl service = new QuestionPlatformServiceImpl(
                jdbcTemplate,
                new ObjectMapper(),
                modelRouterService,
                ossStorageService,
                Runnable::run,
                uploadDir.toString()
        );

        Method method = QuestionPlatformServiceImpl.class.getDeclaredMethod(
                "parsePdfMaterialsWithVision",
                String.class,
                String.class,
                String.class,
                List.class,
                String.class,
                List.class
        );
        method.setAccessible(true);

        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>) method.invoke(
                service,
                "SET_TEST",
                "计算机网络",
                "2024年春期末考试",
                List.of(
                        material("MAT_Q", "exam-question.pdf", "question", questionPdf, 1),
                        material("MAT_A", "exam-answer.pdf", "answer", answerPdf, 2)
                ),
                "题目文件与答案解析文件属于同一套题集，按题号合并。",
                List.of()
        );

        assertFalse(imageBatches.isEmpty());
        assertTrue(imageBatches.stream().allMatch(batch ->
                !batch.isEmpty() && batch.stream().allMatch(image -> image.startsWith("data:image/jpeg;base64,"))));

        List<Map<String, Object>> questions = castQuestions(result.get("questions"));
        assertEquals(1, questions.size());
        assertEquals("1", questions.get(0).get("questionNo"));
        assertEquals("下列关于网络层数据平面的说法，正确的是哪一项？", questions.get(0).get("stem"));
        assertEquals("C", questions.get(0).get("answer"));
        assertEquals("答案文件给出的解析", questions.get(0).get("analysis"));
        @SuppressWarnings("unchecked")
        List<String> imageUrls = (List<String>) questions.get(0).get("imageUrls");
        assertEquals(1, imageUrls.size());
        assertTrue(imageUrls.get(0).startsWith("/question-platform/question-images/IMG"));
        String imageId = imageUrls.get(0).substring(imageUrls.get(0).lastIndexOf('/') + 1);
        assertTrue(Files.isRegularFile(uploadDir.resolve("materials/question-images").resolve(imageId + ".png")));
    }

    @Test
    void keepsRepeatedQuestionNumbersFromDifferentSections() throws Exception {
        QuestionPlatformServiceImpl service = new QuestionPlatformServiceImpl(
                mock(JdbcTemplate.class),
                new ObjectMapper(),
                mock(ModelRouterService.class),
                mock(OssStorageService.class),
                Runnable::run,
                uploadDir.toString()
        );
        Method method = QuestionPlatformServiceImpl.class.getDeclaredMethod(
                "mergeParsedResults", String.class, String.class, List.class
        );
        method.setAccessible(true);

        Map<String, Object> choice = new LinkedHashMap<>(Map.of(
                "questionNo", "1", "sectionTitle", "一、选择题", "sourcePage", 1,
                "type", "single", "stem", "选择题第一题", "options", List.of("A", "B")
        ));
        Map<String, Object> subjective = new LinkedHashMap<>(Map.of(
                "questionNo", "1", "sectionTitle", "三、简答题", "sourcePage", 2,
                "type", "subjective", "stem", "简答题第一题", "options", List.of()
        ));

        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>) method.invoke(
                service,
                "期末考试",
                "test",
                List.of(parsedResult(List.of(choice)), parsedResult(List.of(subjective)))
        );

        List<Map<String, Object>> questions = castQuestions(result.get("questions"));
        assertEquals(2, questions.size());
        assertEquals("选择题第一题", questions.get(0).get("stem"));
        assertEquals("简答题第一题", questions.get(1).get("stem"));
    }

    private static Map<String, Object> parsedResult(List<Map<String, Object>> questions) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("setTitle", "2024年春期末考试");
        result.put("setType", "paper");
        result.put("difficulty", "综合");
        result.put("summary", "fixture parse result");
        result.put("knowledgePoints", List.of("网络层"));
        result.put("questions", questions);
        return result;
    }

    private static Map<String, Object> material(String id, String fileName, String role, Path filePath, int order) {
        Map<String, Object> material = new LinkedHashMap<>();
        material.put("materialId", id);
        material.put("fileName", fileName);
        material.put("fileRole", role);
        material.put("filePath", filePath.toAbsolutePath().toString());
        material.put("displayOrder", order);
        return material;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castQuestions(Object value) {
        return (List<Map<String, Object>>) value;
    }
}
