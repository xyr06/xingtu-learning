package com.a3.multi_agent_backend.agent.v2;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.regex.Pattern;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.obj;

/** Only infer a method when the original operands and the learner's move are unambiguous. */
record AdditionMove(int from,int to,int amount,int result) {
    private static final Pattern MOVE=Pattern.compile(
            "从([1-9])(?:里|中)?(?:取|拿|移)(?:出|走)?([1-9])(?:根|个)?(?:给|加到|补给)([1-9])[,，]?(?:得到|变成)?(\\d{1,2})\\+(\\d{1,2})=(\\d{1,2})(?![\\d.+-])");
    static boolean leaksSum(String prompt,String hint) {
        String question=LessonChecks.compact(prompt);
        if(!question.contains("凑十")) return false;
        var pair=Pattern.compile("(?<![0-9])([1-9])\\+([1-9])(?![0-9])").matcher(question);
        String compact=LessonChecks.compact(hint);
        while(pair.find()) {
            int sum=Integer.parseInt(pair.group(1))+Integer.parseInt(pair.group(2));
            if(sum>10&&(compact.matches(".*(?<![0-9])"+sum+"(?![0-9]).*")
                    ||compact.contains("十"+"零一二三四五六七八九".charAt(sum-10)))) return true;
        }
        return false;
    }

    static AdditionMove parse(String prompt,String answer) {
        String question=LessonChecks.compact(prompt);
        if(!question.contains("凑十")) return null;
        var m=MOVE.matcher(LessonChecks.compact(answer));
        if(!m.find()) return null;
        int a=Integer.parseInt(m.group(1)),b=Integer.parseInt(m.group(3)),n=Integer.parseInt(m.group(2));
        if(n>a||a+b<=10||!question.matches(".*(?<![0-9])(?:"+a+"\\+"+b+"|"+b+"\\+"+a+")(?![0-9]).*")) return null;
        int x=Integer.parseInt(m.group(4)),y=Integer.parseInt(m.group(5));
        if(!(x==a-n&&y==b+n||y==a-n&&x==b+n)) return null;
        var move=new AdditionMove(a,b,n,Integer.parseInt(m.group(6)));
        return m.find()?null:move;
    }
    ObjectNode facts() {
        return obj().put("resultCorrect",result==from+to).put("methodCorrect",to+amount==10)
                .put("sumPreserved",true).put("sum",from+to).put("needed",10-to)
                .put("raised",to+amount).put("remaining",from-amount)
                .put("correctSteps",to+"+"+(10-to)+"=10, "+from+"-"+(10-to)+"="+(from+to-10)+", 10+"+(from+to-10)+"="+(from+to));
    }
    boolean agrees(ObjectNode reply) {
        var verified=facts();
        return verified.get("resultCorrect").equals(reply.get("resultCorrect"))
                &&verified.get("methodCorrect").equals(reply.get("methodCorrect"))
                &&!LessonChecks.compact(reply.path("answer").asText()).matches(
                        ".*(?:给的量|移走的量|移入的量|取出的量)(?:和|与)剩(?:下|余)的量(?:相等|相同|一样).*")
                &&LessonChecks.error(reply.path("answer").asText())==null;
    }
}
