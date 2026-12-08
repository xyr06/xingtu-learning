package com.a3.multi_agent_backend.utils;

import org.mindrot.jbcrypt.BCrypt;

/**
 * BCrypt 密码加密/校验工具类
 */
public class BCryptUtil {

    /**
     * 对明文密码进行 BCrypt 哈希加密 (注册时使用)
     *
     * @param plainPassword 前端传来的明文密码
     * @return 带有盐值的 60 位长哈希字符串
     */
    public static String encrypt(String plainPassword) {
        // BCrypt.gensalt() 默认工作因子是 10，对于一般项目足够安全且性能适中
        return BCrypt.hashpw(plainPassword, BCrypt.gensalt());
    }

    /**
     * 校验明文密码与数据库中的哈希密文是否匹配 (登录时使用)
     *
     * @param plainPassword 前端传来的明文密码 (如：用户正在输入的密码)
     * @param hashedPassword 数据库中存储的 BCrypt 哈希值
     * @return true 如果密码正确，false 如果密码错误
     */
    public static boolean match(String plainPassword, String hashedPassword) {
        if (plainPassword == null || hashedPassword == null) {
            return false;
        }
        try {
            return BCrypt.checkpw(plainPassword, hashedPassword);
        } catch (IllegalArgumentException e) {
            // 如果数据库里的密码不是标准的 BCrypt 格式（比如遗留的 MD5 脏数据），捕获异常并返回 false
            return false;
        }
    }
}