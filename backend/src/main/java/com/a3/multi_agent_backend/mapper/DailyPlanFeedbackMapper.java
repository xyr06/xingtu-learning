package com.a3.multi_agent_backend.mapper;

import com.a3.multi_agent_backend.model.entity.DailyPlanFeedback;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Map;

@Mapper
public interface DailyPlanFeedbackMapper extends BaseMapper<DailyPlanFeedback> {

    @Select("""
            SELECT COUNT(1)
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
                AND TABLE_NAME = 'daily_plan_feedback'
                AND COLUMN_NAME = 'completed_task_indexes'
            """)
    Integer countCompletedTaskIndexesColumn();

    @Update("""
            ALTER TABLE daily_plan_feedback
            ADD COLUMN completed_task_indexes text
            COMMENT '已完成任务下标JSON数组'
            AFTER completion_rate
            """)
    void addCompletedTaskIndexesColumn();

    @Select("""
            SELECT
                COALESCE(SUM(latest_feedback.actual_minutes), 0) AS totalActualMinutes,
                COUNT(DISTINCT latest_feedback.plan_date) AS recordedDays,
                CASE
                    WHEN COUNT(DISTINCT latest_feedback.plan_date) = 0 THEN 0
                    ELSE ROUND(SUM(latest_feedback.actual_minutes)
                        / COUNT(DISTINCT latest_feedback.plan_date))
                END AS averageActualMinutes
            FROM (
                SELECT dp.plan_date, feedback.actual_minutes
                FROM daily_plan_feedback feedback
                INNER JOIN daily_plan dp ON dp.daily_plan_id = feedback.daily_plan_id
                INNER JOIN learning_path lp ON lp.path_id = dp.path_id
                INNER JOIN (
                    SELECT daily_plan_id, MAX(update_time) AS latest_update_time
                    FROM daily_plan_feedback
                    WHERE user_id = #{userId}
                    GROUP BY daily_plan_id
                ) latest
                    ON latest.daily_plan_id = feedback.daily_plan_id
                    AND latest.latest_update_time = feedback.update_time
                WHERE feedback.user_id = #{userId}
                    AND lp.user_id = #{userId}
                    AND feedback.actual_minutes > 0
            ) latest_feedback
            """)
    Map<String, Object> selectUserStudyStats(@Param("userId") String userId);

    @Select("""
            SELECT COUNT(*)
            FROM (
                SELECT dp.plan_date AS learning_date
                FROM daily_plan_feedback feedback
                INNER JOIN daily_plan dp ON dp.daily_plan_id = feedback.daily_plan_id
                INNER JOIN learning_path lp ON lp.path_id = dp.path_id
                WHERE feedback.user_id = #{userId}
                    AND lp.user_id = #{userId}
                UNION
                SELECT note.record_date AS learning_date
                FROM study_note note
                WHERE note.user_id = #{userId}
                    AND note.record_date IS NOT NULL
                UNION
                SELECT mistake.record_date AS learning_date
                FROM mistake_record mistake
                WHERE mistake.user_id = #{userId}
                    AND mistake.record_date IS NOT NULL
            ) learning_dates
            """)
    Integer selectUserLearningDays(@Param("userId") String userId);

    @Select("""
            SELECT
                COALESCE(SUM(latest_feedback.actual_minutes), 0) AS totalActualMinutes,
                COUNT(DISTINCT latest_feedback.plan_date) AS recordedDays,
                CASE
                    WHEN COUNT(DISTINCT latest_feedback.plan_date) = 0 THEN 0
                    ELSE ROUND(SUM(latest_feedback.actual_minutes)
                        / COUNT(DISTINCT latest_feedback.plan_date))
                END AS averageActualMinutes
            FROM (
                SELECT dp.plan_date, feedback.actual_minutes
                FROM daily_plan_feedback feedback
                INNER JOIN daily_plan dp ON dp.daily_plan_id = feedback.daily_plan_id
                INNER JOIN learning_path lp ON lp.path_id = dp.path_id
                INNER JOIN (
                    SELECT daily_plan_id, MAX(update_time) AS latest_update_time
                    FROM daily_plan_feedback
                    WHERE user_id = #{userId}
                    GROUP BY daily_plan_id
                ) latest
                    ON latest.daily_plan_id = feedback.daily_plan_id
                    AND latest.latest_update_time = feedback.update_time
                WHERE feedback.user_id = #{userId}
                    AND lp.user_id = #{userId}
                    AND lp.path_id = #{pathId}
                    AND feedback.actual_minutes > 0
            ) latest_feedback
            """)
    Map<String, Object> selectPathStudyStats(@Param("userId") String userId,
                                             @Param("pathId") String pathId);
}
