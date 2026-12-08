package com.a3.multi_agent_backend.agent.verification;

import com.a3.multi_agent_backend.agent.material.AgentMaterialCitationAccess;
import com.a3.multi_agent_backend.agent.retrieval.CourseCitationAccess;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class QaCitationSourceTest {
    private final ObjectMapper json = new ObjectMapper();
    @Test
    void resolverUsesAuthenticatedOwnerAndKeepsVersionAndSegmentMetadata() {
        var materials = mock(AgentMaterialCitationAccess.class);
        var courses = mock(CourseCitationAccess.class);
        var access = new QaCitationAccess(materials, courses, json);
        var citation = json.valueToTree(Map.of("sourceType", "material_segment", "version", 3, "segmentId", 900,
                "materialId", "MAT01234567890123456789", "contentHash", "a".repeat(64), "userId", "attacker"));
        when(materials.source("owner-from-token", citation)).thenReturn(Map.of("status", "VERSION_SUPERSEDED"));
        assertThat(access.source("owner-from-token", citation)).containsEntry("status", "VERSION_SUPERSEDED");
        verify(materials).source("owner-from-token", citation);
        verifyNoInteractions(courses);
    }

    @Test
    void legacyLocatorIsRejectedAndPublicCourseUsesCurrentCorpus() {
        var materials = mock(AgentMaterialCitationAccess.class);
        var courses = mock(CourseCitationAccess.class);
        var access = new QaCitationAccess(materials, courses, json);
        assertThat(access.source("owner", json.createObjectNode().put("title", "old")))
                .containsEntry("status", "INVALID_REQUEST");
        verifyNoInteractions(materials, courses);
        var citation = json.createObjectNode().put("sourceType", "course_knowledge_point");
        when(courses.source(citation)).thenReturn(Map.of("status", "EVIDENCE_CHANGED"));
        assertThat(access.source("owner", citation)).containsEntry("status", "EVIDENCE_CHANGED");
    }
}
