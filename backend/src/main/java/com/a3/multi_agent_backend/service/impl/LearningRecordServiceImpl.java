package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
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
import com.a3.multi_agent_backend.service.LearningRecordService;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class LearningRecordServiceImpl implements LearningRecordService {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final StudyNoteMapper studyNoteMapper;
    private final MistakeRecordMapper mistakeRecordMapper;
    private final DailyPlanMapper dailyPlanMapper;
    private final LearningPathMapper learningPathMapper;
    private final ObjectMapper objectMapper;

    public LearningRecordServiceImpl(
            StudyNoteMapper studyNoteMapper,
            MistakeRecordMapper mistakeRecordMapper,
            DailyPlanMapper dailyPlanMapper,
            LearningPathMapper learningPathMapper,
            ObjectMapper objectMapper
    ) {
        this.studyNoteMapper = studyNoteMapper;
        this.mistakeRecordMapper = mistakeRecordMapper;
        this.dailyPlanMapper = dailyPlanMapper;
        this.learningPathMapper = learningPathMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<Map<String, Object>> listStudyNotes(LocalDate date) {
        String userId = getCurrentUserId();
        LambdaQueryWrapper<StudyNote> wrapper = new LambdaQueryWrapper<StudyNote>()
                .eq(StudyNote::getUserId, userId)
                .orderByDesc(StudyNote::getRecordDate)
                .orderByDesc(StudyNote::getCreateTime);
        if (date != null) {
            wrapper.eq(StudyNote::getRecordDate, date);
        }
        return studyNoteMapper.selectList(wrapper).stream().map(this::toStudyNoteMap).toList();
    }

    @Override
    @Transactional
    public Map<String, Object> createStudyNote(StudyNoteSaveDTO dto) {
        String userId = getCurrentUserId();
        validateDailyPlan(dto.getDailyPlanId(), dto.getRecordDate(), userId);
        LocalDateTime now = LocalDateTime.now();

        StudyNote note = new StudyNote();
        note.setNoteId(generateId("NOTE"));
        note.setUserId(userId);
        note.setDailyPlanId(blankToNull(dto.getDailyPlanId()));
        note.setRecordDate(dto.getRecordDate());
        note.setTitle(dto.getTitle().trim());
        note.setContent(dto.getContent().trim());
        note.setImages(toJson(dto.getImages()));
        note.setCreateTime(now);
        note.setUpdateTime(now);
        studyNoteMapper.insert(note);
        return toStudyNoteMap(note);
    }

    @Override
    @Transactional
    public void deleteStudyNote(String noteId) {
        StudyNote note = studyNoteMapper.selectById(noteId);
        assertOwner(note == null ? null : note.getUserId(), "笔记不存在");
        studyNoteMapper.deleteById(noteId);
    }

    @Override
    public List<Map<String, Object>> listMistakeRecords(LocalDate date) {
        return listMistakeRecords(date,null);
    }

    @Override
    public List<Map<String, Object>> listMistakeRecords(LocalDate date, List<String> ids) {
        String userId = getCurrentUserId();
        LambdaQueryWrapper<MistakeRecord> wrapper = new LambdaQueryWrapper<MistakeRecord>()
                .eq(MistakeRecord::getUserId, userId)
                .orderByDesc(MistakeRecord::getRecordDate)
                .orderByDesc(MistakeRecord::getCreateTime);
        if (date != null) {
            wrapper.eq(MistakeRecord::getRecordDate, date);
        }
        if (ids != null) {
            if (ids.isEmpty()) return List.of();
            wrapper.in(MistakeRecord::getMistakeId,ids);
        }
        return mistakeRecordMapper.selectList(wrapper).stream().map(this::toMistakeMap).toList();
    }

    @Override
    @Transactional
    public Map<String, Object> createMistakeRecord(MistakeRecordSaveDTO dto) {
        String userId = getCurrentUserId();
        validateDailyPlan(dto.getDailyPlanId(), dto.getRecordDate(), userId);
        LocalDateTime now = LocalDateTime.now();

        MistakeRecord record = new MistakeRecord();
        record.setMistakeId(generateId("MIST"));
        record.setUserId(userId);
        record.setDailyPlanId(blankToNull(dto.getDailyPlanId()));
        record.setRecordDate(dto.getRecordDate());
        record.setKnowledgePoint(dto.getKnowledgePoint().trim());
        record.setErrorPoint(dto.getErrorPoint().trim());
        record.setQuestion(dto.getQuestion().trim());
        record.setAnswer(blankToNull(dto.getAnswer()));
        record.setAnalysis(dto.getAnalysis().trim());
        record.setImages(toJson(dto.getImages()));
        record.setReviewCount(0);
        record.setCreateTime(now);
        record.setUpdateTime(now);
        mistakeRecordMapper.insert(record);
        return toMistakeMap(record);
    }

    @Override
    @Transactional
    public Map<String, Object> reviewMistakeRecord(String mistakeId) {
        MistakeRecord record = mistakeRecordMapper.selectById(mistakeId);
        assertOwner(record == null ? null : record.getUserId(), "错题记录不存在");
        mistakeRecordMapper.update(null, new LambdaUpdateWrapper<MistakeRecord>()
                .eq(MistakeRecord::getMistakeId, mistakeId)
                .eq(MistakeRecord::getUserId, getCurrentUserId())
                .setSql("review_count = COALESCE(review_count, 0) + 1"));
        return toMistakeMap(mistakeRecordMapper.selectById(mistakeId));
    }

    @Override
    @Transactional
    public void deleteMistakeRecord(String mistakeId) {
        MistakeRecord record = mistakeRecordMapper.selectById(mistakeId);
        assertOwner(record == null ? null : record.getUserId(), "错题记录不存在");
        mistakeRecordMapper.deleteById(mistakeId);
    }

    private void validateDailyPlan(String dailyPlanId, LocalDate recordDate, String userId) {
        if (!StringUtils.hasText(dailyPlanId)) {
            return;
        }
        DailyPlan plan = dailyPlanMapper.selectById(dailyPlanId);
        if (plan == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "每日计划不存在");
        }
        LearningPath path = learningPathMapper.selectById(plan.getPathId());
        if (path == null || !userId.equals(path.getUserId())) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR.getCode(), "无权记录该每日计划");
        }
        if (plan.getPlanDate() != null && !plan.getPlanDate().equals(recordDate)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "记录日期与每日计划日期不一致");
        }
    }

    private void assertOwner(String ownerId, String notFoundMessage) {
        if (ownerId == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), notFoundMessage);
        }
        if (!getCurrentUserId().equals(ownerId)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR.getCode(), "无权操作该记录");
        }
    }

    private Map<String, Object> toStudyNoteMap(StudyNote note) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", note.getNoteId());
        data.put("dailyPlanId", note.getDailyPlanId());
        data.put("date", note.getRecordDate() == null ? "" : note.getRecordDate().toString());
        data.put("title", trimToEmpty(note.getTitle()));
        data.put("content", trimToEmpty(note.getContent()));
        data.put("images", parseImages(note.getImages()));
        data.put("time", formatTime(note.getCreateTime()));
        data.put("createTime", note.getCreateTime());
        data.put("updateTime", note.getUpdateTime());
        return data;
    }

    private Map<String, Object> toMistakeMap(MistakeRecord record) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", record.getMistakeId());
        data.put("dailyPlanId", record.getDailyPlanId());
        data.put("date", record.getRecordDate() == null ? "" : record.getRecordDate().toString());
        data.put("knowledgePoint", record.getKnowledgePoint());
        data.put("errorPoint", record.getErrorPoint());
        data.put("question", record.getQuestion());
        data.put("answer", record.getAnswer());
        data.put("analysis", record.getAnalysis());
        data.put("images", parseImages(record.getImages()));
		data.put("reviewCount", record.getReviewCount() == null ? 0 : record.getReviewCount());
        data.put("time", formatTime(record.getCreateTime()));
        data.put("createTime", record.getCreateTime());
        data.put("updateTime", record.getUpdateTime());
        return data;
    }

    private List<String> parseImages(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (JsonProcessingException e) {
            return new ArrayList<>();
        }
    }

    private String toJson(List<String> images) {
        try {
            return objectMapper.writeValueAsString(images == null ? List.of() : images);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "图片数据保存失败");
        }
    }

    private String formatTime(LocalDateTime dateTime) {
        return dateTime == null ? "" : dateTime.format(TIME_FORMAT);
    }

    private String blankToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private String generateId(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "")
                .substring(0, 16).toUpperCase();
    }

    private String getCurrentUserId() {
        Map<String, Object> userMap = ThreadLocalUtil.get();
        if (userMap == null || userMap.get("id") == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
        }
        return userMap.get("id").toString();
    }
}
