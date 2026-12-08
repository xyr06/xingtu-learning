package com.a3.multi_agent_backend.utils;

/**
 * ThreadLocal 工具类
 */
@SuppressWarnings("all")
public class ThreadLocalUtil {

    // 提供全局唯一的 ThreadLocal 对象（给每个服务员发隐形口袋）
    private static final ThreadLocal THREAD_LOCAL = new ThreadLocal();

    // 从隐形口袋里掏东西（根据键获取值）
    public static <T> T get(){
        return (T) THREAD_LOCAL.get();
    }

    // 往隐形口袋里塞东西（存储键值对）
    public static void set(Object value){
        THREAD_LOCAL.set(value);
    }

    // 极其重要：下班前清空口袋，防止内存泄漏和串号惨案！
    public static void remove(){
        THREAD_LOCAL.remove();
    }
}