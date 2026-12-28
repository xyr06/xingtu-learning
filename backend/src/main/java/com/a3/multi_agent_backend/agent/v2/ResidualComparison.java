package com.a3.multi_agent_backend.agent.v2;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.regex.Pattern;

/** Recompute paired observations in the two-row comparison exercise. */
final class ResidualComparison {
    private static final Pattern GROUP=Pattern.compile("([甲乙丙]组)\\s*[(（](\\d{1,8})[,，]\\s*(\\d{1,8})[)）]\\s*[(（](\\d{1,8})[,，]\\s*(\\d{1,8})[)）](?!\\s*[(（])");
    private static final Pattern SUFFICIENT=Pattern.compile(
            "(?:若|如果|只要|当)?(?:两(?:个|项)|所有|全部)?残差(?:全为|全都|均为|都|为)?同号(?:且(?:均|都)?非零)?(?:或(?:只剩|至多|仅有)一个非零残差)?,?(?:时|则|就|那么)*"
            +"(?:两值|两种算法的?结果|两者|二者|平方和与和的平方)?(?:就|会|可以|可能|一定|必然|也|才)*(?:相同|相等|一样|一致)");
    private static final Pattern ABSOLUTE=Pattern.compile(
            "(?:先平方再相加|逐项平方|分别平方|平方和)(?:逐项)?(?:保留|等于|是)(?:正负抵消前的|各项的?|原来?的?)?绝对偏差");
    private static boolean affirmed(String text,java.util.regex.Matcher match) {
        String before=text.substring(0,match.start());
        String after=text.substring(match.end());
        if(before.matches("(?s).*(?:仅|并非|不能说|误以为|错误地认为|不是|并不是|错误说法[:：]|不能认为)[“「\"]?$")) return false;
        return !after.matches("(?s)^[”」\"]?(?:这个说法|的说法|这一说法)?(?:是|显然)?(?:错|不成立|不对|不正确|有误).*");
    }
    static void clarify(String prompt,ObjectNode scale) {
        if(!prompt.contains("残差")||!prompt.contains("先加")||!prompt.contains("平方和")||!GROUP.matcher(prompt).find()) return;
        for(var item:scale.path("items")) {
            String criterion=item.path("criterion").asText();
            if(!criterion.matches("(?s).*(?:抵消|相抵|相消).*")||
                    !criterion.matches("(?s).*(?:原因|为何|解释|说明|理由).*")) continue;
            String rule=" 比较理由中的数学断言也须成立。把各项平方当绝对偏差，或声称两项非零同号也可能相等，都不满足本项满分条件。未提出这些断言则无需另证。";
            if(item.path("max").asInt()>1) rule+=" 若核心相抵解释完整但有一个额外数学错误，本项扣1分，其余分保留。";
            if(criterion.length()+rule.length()<=2000) ((ObjectNode)item).put("criterion",criterion+rule);
            return;
        }
    }
    static boolean verify(ObjectNode input,String prompt,String submission) {
        if(!prompt.contains("残差")||!prompt.contains("先加")||!prompt.contains("平方和")) return false;
        var groups=GROUP.matcher(prompt);
        while(groups.find()) {
            long x=Long.parseLong(groups.group(2))-Long.parseLong(groups.group(3));
            long y=Long.parseLong(groups.group(4))-Long.parseLong(groups.group(5));
            input.withArray("verifiedPairs").addObject().put("group",groups.group(1)).put("u",x).put("v",y)
                    .put("squares",x*x+y*y).put("sumSquared",(x+y)*(x+y)).put("difference",-2*x*y);
        }
        if(!input.has("verifiedPairs")) return false;
        input.put("comparisonRule","两项相等当且仅当至少一个为零。同号且都非零时差=-2uv<0。一般多项相等当且仅当所有两两乘积之和为零，如2,2,-1。区分仅当（必要条件）和若…则（充分条件），按题目限定范围判断。若误称同号非零也可能相等，只扣算法比较理由项并指出反例，不连带扣计算及全零条件。");
        String s=submission.replaceAll("\\s","").replace('，',',');
        // An equality of magnitudes is a separate assertion from avoiding cancellation.
        var magnitude=ABSOLUTE.matcher(s);
        while(magnitude.find()) {
            if(!affirmed(s,magnitude)) continue;
            for(var pair:input.path("verifiedPairs")) {
                long x=pair.path("u").asLong(),y=pair.path("v").asLong();
                long l1=Math.abs(x)+Math.abs(y),l2=pair.path("squares").asLong();
                if(l1!=l2) {
                    input.put("contradiction","比较理由将逐项平方说成保留绝对偏差。该组绝对值之和为"+l1+"，实际平方和为"+l2+"。");
                    return true;
                }
            }
        }
        var claim=SUFFICIENT.matcher(s);
        while(claim.find()) {
            if(!affirmed(s,claim)) continue;
            input.put("contradiction",claim.group()+"。反例：1和2分别平方相加得5，先加再平方得9。");
            return true;
        }
        return false;
    }
}
