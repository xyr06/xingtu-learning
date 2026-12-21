package com.a3.multi_agent_backend.model.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class UserProfileVO {

        private String id;
        private String mobile;
        private String nickname;
        private String avatar;
        private LocalDate birthDate;
        private String gender;
        private String province;
        private String city;
        private String schoolStage;
        private String schoolName;
        private String grade;
        private String major;
        private Integer availableStudyHours;
        private Integer availableStudyMinutes;
        private String availableStudyTime;
        private List<String> learningPreference;
        private LocalDateTime createTime;
        // 注意：这里绝对没有 password 字段！

}
