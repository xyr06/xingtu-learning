package com.a3.multi_agent_backend.service;

import java.util.List;
import java.util.Map;

public interface ModelRouterService {

    Map<String, Object> answerLearningQuestion(
            String question,
            List<Map<String, Object>> evidence
    );

    Map<String, Object> parseMaterial(
            String courseName,
            String title,
            String text,
            String promptContext,
            List<Map<String, Object>> knowledgeCatalog
    );

    Map<String, Object> parseMaterialImages(
            String courseName,
            String title,
            List<String> imageDataUrls,
            String promptContext,
            List<Map<String, Object>> knowledgeCatalog
    );

    Map<String, Object> answerPhotoQuestion(String imageDataUrl, String prompt);

    List<Map<String, Object>> generatePersonalQuestions(
            String courseName,
            String userNeed,
            List<Map<String, Object>> notes,
            List<Map<String, Object>> mistakes
    );

    /**
     * 是否配置了可用于组卷的生成模型。
     * 未配置时调用方应只复用题库，避免把本地模板题当作“模型生成的新题”。
     */
    boolean personalQuestionModelConfigured();

    Map<String, Object> validateKnowledgePoint(String courseName, String knowledgePoint);

    Map<String, Double> allocatePracticeScores(
            String courseName,
            String title,
            List<Map<String, Object>> questions
    );

    Map<String, Object> judgeSubjectiveQuestion(String stem, String standardAnswer, String userAnswer, String analysis);
}
