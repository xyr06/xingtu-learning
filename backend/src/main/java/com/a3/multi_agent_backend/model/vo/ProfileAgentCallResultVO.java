package com.a3.multi_agent_backend.model.vo;

import lombok.Data;

@Data
public class ProfileAgentCallResultVO {

    //是否已经生成完整画像
    private boolean finished;


     //是否需要用户继续回答
    private boolean needReply;

    /**
     * 星辰中断事件 ID，resume 时要用
     */
    private String eventId;

    /**
     * 智能体追问的问题
     */
    private String question;

    /**
     * 如果 finished = true，这里才有画像结果
     */
    private ProfileAgentResultVO profile;
}
