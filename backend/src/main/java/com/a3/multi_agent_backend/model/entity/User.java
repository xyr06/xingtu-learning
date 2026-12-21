package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("user") // 指定对应的数据库表名
public class User {

    @TableId(type = IdType.ASSIGN_ID) // 指定主键，ASSIGN_ID 会自动生成雪花算法ID
    private String id;

    private String mobile;

    @JsonIgnore // 极其重要：转 JSON 时忽略此字段，防止密码泄露给前端
    private String password;


    // 用户昵称（默认可以是“手机号用户”）
    private String nickname;

    // 用户头像（可以存一个默认的黑白极简头像 URL）
    private String avatar;

    // 出生日期，用于前端动态计算年龄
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

    // JSON 数组字符串，如 ["图解资料","案例驱动"]
    private String learningPreference;

    @TableField(fill = FieldFill.INSERT) // 插入时自动填充
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE) // 插入和修改时自动填充
    private LocalDateTime updateTime;
}
