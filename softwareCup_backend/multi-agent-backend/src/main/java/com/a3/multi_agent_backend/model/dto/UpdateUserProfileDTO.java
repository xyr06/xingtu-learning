package com.a3.multi_agent_backend.model.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/**
 * 更新当前登录用户个人资料请求体。
 */
@Data
public class UpdateUserProfileDTO {

    private String nickname;

    private String avatar;

    /** 出生日期，前端用它动态计算年龄。 */
    private LocalDate birthDate;

    /** 男 / 女 / 暂时保密。 */
    private String gender;

    private String province;

    private String city;

    /** 小学 / 初中 / 高中 / 本科 / 硕士。 */
    private String schoolStage;

    private String schoolName;

    private String grade;

    /** 本科及以上填写。 */
    private String major;

    private Integer availableStudyHours;

    private Integer availableStudyMinutes;

    private String availableStudyTime;

    private List<String> learningPreference;
}
