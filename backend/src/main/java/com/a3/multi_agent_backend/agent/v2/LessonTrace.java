package com.a3.multi_agent_backend.agent.v2;

import com.fasterxml.jackson.databind.node.ArrayNode;
import java.util.function.BiConsumer;

/** Internal outbox diagnostics. Never persist model text, questions or reviewer excerpts. */
final class LessonTrace implements BiConsumer<Integer,String> {
    private final ArrayNode rows;
    private final int attempt;
    private long start;
    private int draft;
    private String stage;
    LessonTrace(ArrayNode rows,int attempt) { this.rows=rows;this.attempt=attempt; }
    void begin(int round,String next) {
        end("OK");
        draft=round;
        stage=next;
        start=System.nanoTime();
    }
    void end(String code) {
        if(stage==null) return;
        if(rows.size()>=400) rows.remove(0);
        rows.addObject().put("attempt",attempt).put("draft",draft).put("stage",stage)
                .put("code",code).put("ms",(System.nanoTime()-start)/1_000_000);
        stage=null;
    }
    public void accept(Integer round,String issue) {
        String s=issue.substring(Math.max(0,issue.lastIndexOf("校验失败。")));
        end(s.contains("预测方向矛盾")?"DIRECTION":s.contains("单独支撑")||s.contains("未获该页")?"SOURCE_SUPPORT":
            s.contains("复用了")?"SOURCE_REUSE":s.contains("origin")||s.contains("evidenceId")?"ATTRIBUTION":
            s.contains("type=practice")?"PRACTICE_STRUCTURE":s.contains("甲组、乙组")?"GROUPS":
            s.contains("三种答案")?"DIRECTION_OPTIONS":s.contains("量级不符合")?"SCENARIO_RANGE":s.contains("盲解第")?s.contains("方向")?"BLIND_SIGN":s.contains("逐项")?"BLIND_SQUARES":"BLIND_SUM":
            s.contains("盲解")?"BLIND_MISMATCH":s.contains("迁移数据")?"TRANSFER_DATA":
            s.contains("零残差")||s.contains("非负")?"ZERO_BOUNDARY":
            s.contains("数量")||s.contains("算式")?"ARITHMETIC":
            s.contains("泄")?"LEAK":s.contains("重复")?"REPETITION":
            s.contains("时长")?"TIME":s.contains("标准")?"CRITERION":
            s.contains("核对")?"FEEDBACK":"REJECTED");
    }
}
