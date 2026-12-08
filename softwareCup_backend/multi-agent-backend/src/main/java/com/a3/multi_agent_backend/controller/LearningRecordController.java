package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.model.dto.MistakeRecordSaveDTO;
import com.a3.multi_agent_backend.model.dto.StudyNoteSaveDTO;
import com.a3.multi_agent_backend.service.LearningRecordService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/learning-records")
public class LearningRecordController {

    private final LearningRecordService learningRecordService;

    public LearningRecordController(LearningRecordService learningRecordService) {
        this.learningRecordService = learningRecordService;
    }

    @GetMapping("/notes")
    public BaseResponse<List<Map<String, Object>>> listNotes(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        return ResultUtils.success(learningRecordService.listStudyNotes(date), "查询成功");
    }

    @PostMapping("/notes")
    public BaseResponse<Map<String, Object>> createNote(@Valid @RequestBody StudyNoteSaveDTO dto) {
        return ResultUtils.success(learningRecordService.createStudyNote(dto), "笔记保存成功");
    }

    @DeleteMapping("/notes/{noteId}")
    public BaseResponse<Void> deleteNote(@PathVariable String noteId) {
        learningRecordService.deleteStudyNote(noteId);
        return ResultUtils.success(null, "笔记删除成功");
    }

    @GetMapping("/mistakes")
    public BaseResponse<List<Map<String, Object>>> listMistakes(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        return ResultUtils.success(learningRecordService.listMistakeRecords(date), "查询成功");
    }

    @PostMapping("/mistakes")
    public BaseResponse<Map<String, Object>> createMistake(@Valid @RequestBody MistakeRecordSaveDTO dto) {
        return ResultUtils.success(learningRecordService.createMistakeRecord(dto), "错题保存成功");
    }

    @PostMapping("/mistakes/{mistakeId}/review")
    public BaseResponse<Map<String, Object>> reviewMistake(@PathVariable String mistakeId) {
        return ResultUtils.success(learningRecordService.reviewMistakeRecord(mistakeId), "复盘次数已更新");
    }

    @DeleteMapping("/mistakes/{mistakeId}")
    public BaseResponse<Void> deleteMistake(@PathVariable String mistakeId) {
        learningRecordService.deleteMistakeRecord(mistakeId);
        return ResultUtils.success(null, "错题删除成功");
    }
}
