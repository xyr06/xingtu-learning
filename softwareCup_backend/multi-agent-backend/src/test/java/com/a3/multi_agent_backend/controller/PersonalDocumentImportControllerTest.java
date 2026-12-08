package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.service.ModelRouterService;
import com.a3.multi_agent_backend.service.PersonalDocumentParser;
import com.a3.multi_agent_backend.utils.JwtUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real upload, extraction, async persistence, ownership and confirmation; provider calls are mocked. */
@SpringBootTest(properties={"app.env-imports=optional:file:./.env.demo[.properties]", "model.qwen-long.api-key=local-test-no-network", "model.qwen-vl.api-key="})
@AutoConfigureMockMvc
class PersonalDocumentImportControllerTest {
    private static final String ROOT = "/question-platform/personal-sets/document-imports";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JwtUtil jwt;
    @Autowired PersonalDocumentParser parser;
    @Autowired PublicCourseCatalog publicCourses;
    @Autowired Bm25CourseRetrieval retrieval;
    @MockitoBean ModelRouterService models;
    private String owner;
    private String other;

    @BeforeEach void prepare() {
        owner = jwt.genToken(Map.of("id", "DOC-TEST-" + UUID.randomUUID().toString().substring(0, 16)));
        other = jwt.genToken(Map.of("id", "OTHER-" + UUID.randomUUID().toString().substring(0, 16)));
        when(models.parseMaterial(anyString(), anyString(), anyString(), anyString(), anyList())).thenReturn(result());
        when(models.parseMaterialImages(anyString(), anyString(), anyList(), anyString(), anyList())).thenReturn(result());
    }

    @Test void docxUploadPreviewConfirmIsPrivateAndIdempotent() throws Exception {
        String privateTerm = "private" + UUID.randomUUID().toString().replace("-", "");
        when(models.parseMaterial(anyString(), anyString(), contains(privateTerm), anyString(), anyList()))
                .thenReturn(result(privateTerm));
        String id = upload("original.docx", docx("1. Which protocol is reliable? " + privateTerm + " A. TCP B. UDP Answer: A"));
        JsonNode ready = waitFor(id);
        assertEquals("ready", ready.path("status").asText());
        assertEquals("single", ready.path("preview").path("questions").get(0).path("type").asText());
        assertTrue(ready.path("preview").toString().contains(privateTerm));
        assertFalse(ready.toString().contains("fileExt"));
        assertFalse(ready.toString().contains("private-documents"));
        verify(models).parseMaterial(anyString(), anyString(), contains("Which protocol"), anyString(), anyList());
        mvc.perform(get(ROOT + "/" + id + "/file")).andExpect(status().isUnauthorized());
        mvc.perform(get(ROOT).header("Token", other)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get(ROOT + "/" + id).header("Token", other)).andExpect(jsonPath("$.code").value(403));
        mvc.perform(get(ROOT + "/" + id + "/file").header("Token", other)).andExpect(jsonPath("$.code").value(403));
        mvc.perform(get(ROOT + "/" + id + "/file").header("Token", owner)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"));
        mvc.perform(post(ROOT + "/" + id + "/retry").header("Token", other)).andExpect(jsonPath("$.code").value(403));
        mvc.perform(delete(ROOT + "/" + id).header("Token", other)).andExpect(jsonPath("$.code").value(403));
        mvc.perform(post(ROOT + "/" + id + "/confirm").header("Token", other).contentType(MediaType.APPLICATION_JSON)
                .content(ready.get("preview").toString())).andExpect(jsonPath("$.code").value(403));
        JsonNode first = confirm(id, ready.get("preview"));
        JsonNode second = confirm(id, ready.get("preview"));
        assertEquals(first.path("setId").asText(), second.path("setId").asText());
        assertEquals("mine", first.path("scope").asText());
        String setId = first.path("setId").asText();
        mvc.perform(get("/question-platform/sets/" + setId).header("Token", owner))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(privateTerm)));
        mvc.perform(get("/question-platform/sets/" + setId).header("Token", other))
                .andExpect(jsonPath("$.code").value(403));
        var courses = publicCourses.list();
        assertFalse(courses.isEmpty(), "The public index fixture must be populated");
        for (var course : courses) {
            assertTrue(retrieval.search(course, privateTerm).isEmpty(), course.courseName());
        }
        mvc.perform(delete(ROOT + "/" + id).header("Token", owner)).andExpect(jsonPath("$.code").value(200));
        mvc.perform(get(ROOT + "/" + id).header("Token", owner)).andExpect(jsonPath("$.code").value(403));
        mvc.perform(get(ROOT + "/" + id + "/file").header("Token", owner)).andExpect(jsonPath("$.code").value(403));
        mvc.perform(delete("/question-platform/personal-sets/" + setId).header("Token", owner))
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test void pdfWithTextUsesTextModelAndNoPublicPageAssets() throws Exception {
        String id = upload("original.pdf", pdf(true, 1));
        assertEquals("ready", waitFor(id).path("status").asText());
        verify(models).parseMaterial(anyString(), anyString(), contains("reliable"), anyString(), anyList());
        verify(models, never()).parseMaterialImages(anyString(), anyString(), anyList(), anyString(), anyList());
    }

    @Test void pdfWithoutTextUsesVisionAndRequiresNoAdministrator() throws Exception {
        String id = upload("scan.pdf", pdf(false, 1));
        assertEquals("ready", waitFor(id).path("status").asText());
        verify(models).parseMaterialImages(anyString(), anyString(), argThat(images -> images.size() == 1 && images.get(0).startsWith("data:image/png;base64,")), anyString(), anyList());
    }

    @Test void malformedDocumentFailsThenCanRetry() throws Exception {
        String id = upload("broken.docx", new byte[]{1,2,3});
        assertEquals("failed", waitFor(id).path("status").asText());
        mvc.perform(post(ROOT + "/" + id + "/retry").header("Token", owner)).andExpect(jsonPath("$.code").value(200));
        assertEquals("failed", waitFor(id).path("status").asText());
        verifyNoInteractions(models);
    }

    @Test void longPdfIsRejectedWithoutSilentlyDiscardingPages() throws Exception {
        String id = upload("too-long.pdf", pdf(false, 21));
        JsonNode job = waitFor(id);
        assertEquals("failed", job.path("status").asText());
        assertTrue(job.path("message").asText().contains("20"));
        verifyNoInteractions(models);
    }

    @Test void missingConfigurationAndInvalidUploadsAreRejected() throws Exception {
        mvc.perform(multipart(ROOT).file(new MockMultipartFile("file", "bad.exe", "application/octet-stream", new byte[]{1}))
                .header("Token", owner)).andExpect(jsonPath("$.code").value(400));
        mvc.perform(multipart(ROOT).file(new MockMultipartFile("file", "large.pdf", "application/pdf", new byte[10*1024*1024+1]))
                .header("Token", owner)).andExpect(jsonPath("$.code").value(400));
        mvc.perform(get(ROOT)).andExpect(status().isUnauthorized());
        var unconfigured = new PersonalDocumentParser(models, "", "");
        assertThrows(com.a3.multi_agent_backend.common.BusinessException.class, () -> unconfigured.requireConfigured("pdf"));
        assertThrows(com.a3.multi_agent_backend.common.BusinessException.class, () -> unconfigured.requireConfigured("docx"));
        verifyNoInteractions(models);
    }

    @Test void providerFailureCanBeRetriedAndDoesNotExposeProviderResponse() throws Exception {
        when(models.parseMaterial(anyString(), anyString(), anyString(), anyString(), anyList()))
                .thenThrow(new IllegalStateException("private-provider-response"));
        String id = upload("retry.docx", docx("Question and answer"));
        JsonNode failed = waitFor(id);
        assertEquals("failed", failed.path("status").asText());
        assertFalse(failed.toString().contains("private-provider-response"));
        doReturn(result()).when(models).parseMaterial(anyString(), anyString(), anyString(), anyString(), anyList());
        mvc.perform(post(ROOT + "/" + id + "/retry").header("Token", owner)).andExpect(jsonPath("$.code").value(200));
        assertEquals("ready", waitFor(id).path("status").asText());
    }

    @Test void missingAnswersMustBeCompletedByOwnerBeforeImport() throws Exception {
        Map<String, Object> q = new LinkedHashMap<>(((List<Map<String, Object>>) result().get("questions")).get(0));
        q.put("answer", "");
        when(models.parseMaterial(anyString(), anyString(), anyString(), anyString(), anyList()))
                .thenReturn(Map.of("questions", List.of(q)));
        String id = upload("no-answer.docx", docx("Question without an answer"));
        JsonNode ready = waitFor(id);
        mvc.perform(post(ROOT + "/" + id + "/confirm").header("Token", owner).contentType(MediaType.APPLICATION_JSON)
                .content(ready.get("preview").toString())).andExpect(jsonPath("$.code").value(400));
        assertEquals("ready", waitFor(id).path("status").asText());
        ((com.fasterxml.jackson.databind.node.ObjectNode) ready.path("preview").path("questions").get(0)).put("answer", "A");
        assertEquals("mine", confirm(id, ready.get("preview")).path("scope").asText());
    }

    @Test void legacyWordFixtureUsesRealExtractionWithoutExternalModelCalls() throws Exception {
        String fixture = System.getProperty("legacy.doc.fixture", "");
        Assumptions.assumeTrue(!fixture.isBlank() && java.nio.file.Files.isRegularFile(java.nio.file.Path.of(fixture)));
        String id = upload("legacy.doc", java.nio.file.Files.readAllBytes(java.nio.file.Path.of(fixture)));
        assertEquals("ready", waitFor(id).path("status").asText());
        verify(models).parseMaterial(anyString(), anyString(), argThat(text -> text.length() > 100), anyString(), anyList());
    }

    private String upload(String name, byte[] bytes) throws Exception {
        var response = mvc.perform(multipart(ROOT).file(new MockMultipartFile("file", name, "application/octet-stream", bytes))
                .param("courseName", "计算机网络").header("Token", owner)).andExpect(jsonPath("$.code").value(200)).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).path("data").path("jobId").asText();
    }
    private JsonNode waitFor(String id) throws Exception {
        for (int i=0; i<100; i++) {
            var response = mvc.perform(get(ROOT + "/" + id).header("Token", owner)).andExpect(jsonPath("$.code").value(200)).andReturn();
            JsonNode data = json.readTree(response.getResponse().getContentAsString()).get("data");
            if (!Set.of("queued", "parsing").contains(data.path("status").asText())) return data;
            Thread.sleep(50);
        }
        fail("Parsing did not complete"); return null;
    }
    private JsonNode confirm(String id, JsonNode preview) throws Exception {
        var response = mvc.perform(post(ROOT + "/" + id + "/confirm").header("Token", owner).contentType(MediaType.APPLICATION_JSON)
                .content(preview.toString())).andExpect(jsonPath("$.code").value(200)).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).get("data");
    }
    private Map<String, Object> result() {
        return result("Which protocol is reliable?");
    }
    private Map<String, Object> result(String stem) {
        return Map.of("questions", List.of(Map.of("type", "single", "stem", stem,
                "options", List.of("A. TCP", "B. UDP"), "answer", "A", "analysis", "TCP provides reliable transport.", "knowledgePoints", List.of("传输层"))));
    }
    private byte[] docx(String text) throws Exception {
        try (var bytes = new ByteArrayOutputStream(); var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body><w:p><w:r><w:t>" + text + "</w:t></w:r></w:p></w:body></w:document>").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry(); zip.finish(); return bytes.toByteArray();
        }
    }
    private byte[] pdf(boolean withText, int pages) throws Exception {
        try (PDDocument pdf = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            for (int i=0; i<pages; i++) {
                PDPage page = new PDPage(); pdf.addPage(page);
                if (withText) try (var content = new PDPageContentStream(pdf, page)) {
                    content.beginText(); content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    content.newLineAtOffset(30, 700); content.showText("1. Which protocol is reliable? A. TCP B. UDP Answer: A"); content.endText();
                }
            }
            pdf.save(bytes); return bytes.toByteArray();
        }
    }
}
