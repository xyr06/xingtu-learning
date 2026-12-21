package com.a3.multi_agent_backend.agent.retrieval;

import com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval.Evidence;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog.Course;
import com.a3.multi_agent_backend.mapper.CourseKnowledgePointMapper;
import com.a3.multi_agent_backend.model.entity.CourseKnowledgePoint;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class Bm25CourseRetrievalTest {
    private final Course course = new Course(7, "计算机网络", "demo-2");
    private final CourseKnowledgePointMapper points = mock(CourseKnowledgePointMapper.class);

    @BeforeAll
    static void mapKnowledgePoints() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"),
                CourseKnowledgePoint.class);
    }

    @Test
    void ranksChineseAndLatinTermsAndKeepsSourceMetadata() {
        when(points.selectList(any())).thenReturn(List.of(
                point(1, "UDP", "简单的数据报服务。"),
                point(2, "TCP 超时重传", "TCP 超时重传未确认的数据。"),
                point(3, "TCP 连接", "TCP 使用三次握手。")));

        var hits = new Bm25CourseRetrieval(points, 2).search(course, "ＴＣＰ 怎么重传");

        assertThat(hits).extracting(Evidence::rowId).containsExactly(2L, 3L);
        assertThat(hits.get(0).courseVersion()).isEqualTo("demo-2");
        assertThat(hits.get(0).contentHash()).isEqualTo(Bm25CourseRetrieval.sha256("TCP 超时重传未确认的数据。"));
    }

    @Test
    void refusesChangedOrRemovedSnapshot() {
        CourseKnowledgePoint old = point(1, "TCP", "TCP 超时重传。");
        when(points.selectList(any())).thenReturn(List.of(old), List.of(old),
                List.of(point(1, "TCP", "TCP 会在未确认时重传。")), List.of());
        var service = new Bm25CourseRetrieval(points, 2);

        var evidence = service.search(course, "TCP");

        assertThat(service.stillCurrent(course, evidence)).isTrue();
        assertThat(service.stillCurrent(course, evidence)).isFalse();
        assertThat(service.stillCurrent(course, evidence)).isFalse();
    }

    private static CourseKnowledgePoint point(long id, String title, String summary) {
        var point = new CourseKnowledgePoint();
        point.setId(id);
        point.setKnowledgePointId("sample-" + id);
        point.setName(title);
        point.setSummary(summary);
        return point;
    }
}
