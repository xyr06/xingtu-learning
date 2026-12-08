package com.a3.multi_agent_backend.agent.retrieval;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.mapper.CourseKnowledgeGraphMapper;
import com.a3.multi_agent_backend.model.entity.CourseKnowledgeGraph;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** The course graph has no per-user ACL. Only explicitly public source types enter this catalog. */
@Service
public class PublicCourseCatalog {
    private final CourseKnowledgeGraphMapper graphs;
    private final List<String> publicSourceTypes;

    public PublicCourseCatalog(CourseKnowledgeGraphMapper graphs,
            @Value("${agent.native.qa.public-source-types:original_demo}") String publicSourceTypes) {
        this.graphs = graphs;
        this.publicSourceTypes = Arrays.stream(publicSourceTypes.split(",")).map(String::strip)
                .filter(value -> !value.isEmpty()).distinct().toList();
    }

    public List<Course> list() {
        if (publicSourceTypes.isEmpty()) {
            return List.of();
        }
        return graphs.selectList(available().orderByAsc(CourseKnowledgeGraph::getCourseName,
                CourseKnowledgeGraph::getCourseVersion)).stream().map(PublicCourseCatalog::toCourse).toList();
    }

    public Course require(Long id) {
        if (id == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请先选择课程资料");
        }
        Course course = find(id);
        if (course == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "课程资料不存在或已下架");
        }
        return course;
    }

    public boolean stillAvailable(Course course) {
        return Objects.equals(find(course.id()), course);
    }

    public Course findCurrent(String name, String version) {
        if (publicSourceTypes.isEmpty()) {
            return null;
        }
        var graph = graphs.selectOne(available().eq(CourseKnowledgeGraph::getCourseName, name)
                .eq(CourseKnowledgeGraph::getCourseVersion, version));
        return graph == null ? null : toCourse(graph);
    }

    private Course find(long id) {
        if (publicSourceTypes.isEmpty()) {
            return null;
        }
        var graph = graphs.selectOne(available().eq(CourseKnowledgeGraph::getId, id));
        return graph == null ? null : toCourse(graph);
    }

    private LambdaQueryWrapper<CourseKnowledgeGraph> available() {
        return new LambdaQueryWrapper<CourseKnowledgeGraph>()
                .select(CourseKnowledgeGraph::getId, CourseKnowledgeGraph::getCourseName,
                        CourseKnowledgeGraph::getCourseVersion)
                .eq(CourseKnowledgeGraph::getIsCurrent, 1)
                .in(CourseKnowledgeGraph::getSourceType, publicSourceTypes);
    }

    private static Course toCourse(CourseKnowledgeGraph graph) {
        return new Course(graph.getId(), graph.getCourseName(), graph.getCourseVersion());
    }

    public record Course(long id, String courseName, String courseVersion) {
    }
}
