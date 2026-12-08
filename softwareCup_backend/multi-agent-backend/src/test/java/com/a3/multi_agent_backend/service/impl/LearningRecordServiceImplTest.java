package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.mapper.DailyPlanMapper;
import com.a3.multi_agent_backend.mapper.LearningPathMapper;
import com.a3.multi_agent_backend.mapper.MistakeRecordMapper;
import com.a3.multi_agent_backend.mapper.StudyNoteMapper;
import com.a3.multi_agent_backend.model.dto.MistakeRecordSaveDTO;
import com.a3.multi_agent_backend.model.dto.StudyNoteSaveDTO;
import com.a3.multi_agent_backend.model.entity.DailyPlan;
import com.a3.multi_agent_backend.model.entity.LearningPath;
import com.a3.multi_agent_backend.model.entity.MistakeRecord;
import com.a3.multi_agent_backend.model.entity.StudyNote;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LearningRecordServiceImplTest {

    @Mock
    private StudyNoteMapper studyNoteMapper;

    @Mock
    private MistakeRecordMapper mistakeRecordMapper;

    @Mock
    private DailyPlanMapper dailyPlanMapper;

    @Mock
    private LearningPathMapper learningPathMapper;

    private LearningRecordServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new LearningRecordServiceImpl(
                studyNoteMapper,
                mistakeRecordMapper,
                dailyPlanMapper,
                learningPathMapper,
                new ObjectMapper().findAndRegisterModules()
        );
        ThreadLocalUtil.set(Map.of("id", "user-1"));
    }

    @AfterEach
    void tearDown() {
        ThreadLocalUtil.remove();
    }

    @Test
    void createsStudyNoteForOwnedDailyPlan() {
        LocalDate date = LocalDate.of(2026, 6, 15);
        stubOwnedPlan(date);
        StudyNoteSaveDTO dto = new StudyNoteSaveDTO();
        dto.setDailyPlanId("day-1");
        dto.setRecordDate(date);
        dto.setTitle("递归");
        dto.setContent("先写出口，再缩小问题规模");
        dto.setImages(List.of("http://localhost/public/images/a.png"));

        Map<String, Object> result = service.createStudyNote(dto);

        ArgumentCaptor<StudyNote> captor = ArgumentCaptor.forClass(StudyNote.class);
        verify(studyNoteMapper).insert(captor.capture());
        assertEquals("user-1", captor.getValue().getUserId());
        assertEquals("day-1", captor.getValue().getDailyPlanId());
        assertEquals(date, captor.getValue().getRecordDate());
        assertEquals("递归", result.get("title"));
        assertEquals(dto.getImages(), result.get("images"));
    }

    @Test
    void trimsWhitespaceFromHistoricalStudyNotes() {
        StudyNote note = new StudyNote();
        note.setNoteId("note-1");
        note.setUserId("user-1");
        note.setRecordDate(LocalDate.of(2026, 6, 29));
        note.setTitle("  TCP 拥塞控制机制  ");
        note.setContent("正文内容\n\n\n");
        note.setImages("[]");
        when(studyNoteMapper.selectList(any())).thenReturn(List.of(note));

        List<Map<String, Object>> result = service.listStudyNotes(null);

        assertEquals("TCP 拥塞控制机制", result.get(0).get("title"));
        assertEquals("正文内容", result.get(0).get("content"));
    }

    @Test
    void createsMistakeRecordForOwnedDailyPlan() {
        LocalDate date = LocalDate.of(2026, 6, 15);
        stubOwnedPlan(date);
        MistakeRecordSaveDTO dto = new MistakeRecordSaveDTO();
        dto.setDailyPlanId("day-1");
        dto.setRecordDate(date);
        dto.setKnowledgePoint("二叉树遍历");
        dto.setErrorPoint("忘记空节点判断");
        dto.setQuestion("实现前序遍历");
        dto.setAnswer("先访问根节点，再遍历左右子树");
        dto.setAnalysis("递归前先判断节点是否为空");
        dto.setImages(List.of());

        Map<String, Object> result = service.createMistakeRecord(dto);

        ArgumentCaptor<MistakeRecord> captor = ArgumentCaptor.forClass(MistakeRecord.class);
        verify(mistakeRecordMapper).insert(captor.capture());
        assertEquals("user-1", captor.getValue().getUserId());
        assertEquals(date, captor.getValue().getRecordDate());
        assertEquals("二叉树遍历", result.get("knowledgePoint"));
        assertEquals("先访问根节点，再遍历左右子树", result.get("answer"));
    }

    private void stubOwnedPlan(LocalDate date) {
        DailyPlan plan = new DailyPlan();
        plan.setDailyPlanId("day-1");
        plan.setPathId("path-1");
        plan.setPlanDate(date);
        when(dailyPlanMapper.selectById("day-1")).thenReturn(plan);

        LearningPath path = new LearningPath();
        path.setPathId("path-1");
        path.setUserId("user-1");
        when(learningPathMapper.selectById("path-1")).thenReturn(path);
    }
}
