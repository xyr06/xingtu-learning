package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.model.dto.MistakeRecordSaveDTO;
import com.a3.multi_agent_backend.model.dto.StudyNoteSaveDTO;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public interface LearningRecordService {

    List<Map<String, Object>> listStudyNotes(LocalDate date);

    Map<String, Object> createStudyNote(StudyNoteSaveDTO dto);

    void deleteStudyNote(String noteId);

    List<Map<String, Object>> listMistakeRecords(LocalDate date);

    List<Map<String, Object>> listMistakeRecords(LocalDate date, List<String> ids);

    Map<String, Object> createMistakeRecord(MistakeRecordSaveDTO dto);

    Map<String, Object> reviewMistakeRecord(String mistakeId);

    void deleteMistakeRecord(String mistakeId);
}
