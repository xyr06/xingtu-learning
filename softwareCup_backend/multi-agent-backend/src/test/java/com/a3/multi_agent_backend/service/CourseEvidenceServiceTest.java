package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.mapper.CourseKnowledgePointMapper;
import com.a3.multi_agent_backend.model.entity.CourseKnowledgePoint;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CourseEvidenceServiceTest {

    @Test
    void retrievesTraceableKnowledgePointEvidenceOrderedByQuestionRelevance() {
        CourseKnowledgePointMapper mapper = mock(CourseKnowledgePointMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of(
                point("ip-1", "IP 地址", "IP 地址用于网络层寻址", 4),
                point("tcp-1", "TCP 三次握手", "TCP 建立连接时通过三次握手同步状态", 5)
        ));
        CourseEvidenceService service = new CourseEvidenceService(mapper);

        List<Map<String, Object>> evidence = service.retrieve(
                "计算机网络", "default", "TCP 为什么需要三次握手？"
        );

        assertEquals("knowledge-point:tcp-1", evidence.get(0).get("sourceId"));
        assertEquals("TCP 三次握手", evidence.get(0).get("title"));
        assertTrue(evidence.stream().allMatch(item -> item.containsKey("content")));
    }

    private CourseKnowledgePoint point(String id, String name, String summary, int chapterNo) {
        CourseKnowledgePoint point = new CourseKnowledgePoint();
        point.setKnowledgePointId(id);
        point.setCourseName("计算机网络");
        point.setCourseVersion("default");
        point.setChapterNo(chapterNo);
        point.setChapterTitle(chapterNo == 5 ? "运输层" : "网络层");
        point.setName(name);
        point.setSummary(summary);
        return point;
    }
}
