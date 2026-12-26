package com.a3.multi_agent_backend.service;

import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

public interface QuestionPlatformService {

    Map<String, Object> uploadMaterial(MultipartFile file, Map<String, String> form);

    Map<String, Object> uploadQuestionSet(MultipartFile[] files, Map<String, String> form);

    Map<String, Object> parseQuestionSet(String setId);

    Map<String, Object> startParseQuestionSet(String setId);

    List<Map<String, Object>> listUploadProgress(String courseName, String keyword);

    Map<String, Object> getAdminQuestionSetDetail(String setId);

    List<Map<String, Object>> listMaterials(String courseName, String keyword);

    void deleteMaterial(String materialId);

    Map<String, Object> parseMaterial(String materialId);

    List<Map<String, Object>> listQuestionSets(String courseName, String scope, String setType, String keyword, String userId);

    Map<String, Object> getQuestionSetDetail(String setId, String userId);

    Map<String, Object> saveQuestionSet(Map<String, Object> payload);

    void deleteQuestionSet(String setId);

    List<Map<String, Object>> listQuestions(String setId, String materialId, String keyword);

    Map<String, Object> saveQuestion(Map<String, Object> payload);

    /**
     * 内置演示题库初始化专用：把题目写入指定公开题集，题集内按内容哈希去重，
     * 因此重复执行不会重复插入，也不会覆盖题集里已有的题目或用户数据。
     *
     * @return 本次实际新增的题目数量
     */
    int seedDemoQuestions(String setId, String courseName, List<Map<String, Object>> questions);

    void deleteQuestion(String questionItemId);

    Map<String, Object> collectSet(String setId, String userId, String relationType);

    Map<String, Object> previewPersonalSet(String userId, Map<String, Object> payload);

    Map<String, Object> getAutoGenerationContext(String userId, int days);

    Map<String, Object> previewAutoPersonalSet(String userId, Map<String, Object> payload);

    Map<String, Object> importPersonalSet(String userId, Map<String, Object> payload);

    /**
     * 定向个性化组卷（D4 契约 v1）。按课程与可验证薄弱知识点，复用题库可见题目或生成新题，
     * 返回本人可见、可直接作答的私有题集。相同幂等键 + 相同请求指纹返回同一题集（reused=true）。
     */
    Map<String, Object> generateTargetedPersonalSet(String userId, Map<String, Object> payload);

    Map<String, Object> generateStudyDaySet(String userId, String profileId, String dailyPlanId, int days, boolean shortPractice);

    Map<String, Object> generatePersonalSet(String userId, Map<String, Object> payload);

    void deletePersonalSet(String userId, String setId);

    List<Map<String, Object>> listPracticeSessions(String userId);

    Map<String, Object> createPractice(String userId, Map<String, Object> payload);

    Map<String, Object> getPractice(String userId, String sessionId);

    /**
     * 提交练习。首次成功提交后结果固定：相同/不同答案的再次提交都返回既有成绩（resultReused=true）。
     * 主观题判分失败时不保存任何成绩，抛出业务异常供用户重试。
     */
    Map<String, Object> submitPractice(String userId, String sessionId, Map<String, Object> payload);

    void deletePractice(String userId, String sessionId);

    /**
     * 把练习中的一条答题记录导入错题本。同一用户同一条答题记录只会产生一条错题，
     * 重复调用返回同一条 mistakeId 并置 alreadyImported=true。
     */
    Map<String, Object> importPracticeAnswerToMistake(String userId, String answerId);
}
