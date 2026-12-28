package com.a3.multi_agent_backend.agent.v2;

/** Use an observed missed step, not the learner's level or a randomly selected label. */
enum ResidualFocus {
    DIRECTION("先比较实测和预测，再核对符号与高低估；把甲组第一行两数互换，重新判断方向和平方。","将上次第一行的实测与预测互换，写出新符号和方向，检查平方是否改变。"),
    ORDER("将甲组逐项平方后的和减去先加再平方的值，把两项残差相乘，再乘2，最后用0减去这个数，核对差额并解释符号。","先试2和−1：分别平方相加得4+1=5，先加再平方得1，差为4。核对：2乘−1得−2，再乘2得−4，0减−4得4。自拟另两项异号残差照做。"),
    ZERO("对比乙、丙两组，指出要让丙组平方和为零还须修正哪一行。","写一组仅一行准确和一组全部准确的记录，比较平方和，解释零的条件。"),
    GENERAL("","");
    final String task,review;
    ResidualFocus(String task,String review) {this.task=task;this.review=review;}
    static ResidualFocus latest(com.fasterxml.jackson.databind.JsonNode errors) {
        for(var error:errors) {
            var focus=from(error.asText());
            if(focus!=GENERAL) return focus;
        }
        return GENERAL;
    }
    static ResidualFocus from(String evidence) {
        if(!evidence.contains("残差")) return GENERAL;
        int missed=evidence.indexOf("未达标：");
        if(missed>=0) evidence=evidence.substring(missed+4);
        if(evidence.matches("(?s).*(?:先加|先求和|先相加|先合计|和的平方|运算顺序|先把残差相加).*")) return ORDER;
        if(evidence.matches("(?s).*(?:全零|含零|单个零|零边界|零残差|一个零|全部为零|一项为零).*")) return ZERO;
        if(evidence.matches("(?s).*(?:方向|减反|反向|正负号|高估|低估|符号).*")) return DIRECTION;
        return GENERAL;
    }
}
