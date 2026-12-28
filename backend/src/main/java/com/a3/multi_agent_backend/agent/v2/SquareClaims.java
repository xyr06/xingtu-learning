package com.a3.multi_agent_backend.agent.v2;

import java.util.regex.Pattern;

/** Bind a positive-square assertion to its own operand, never to an entire sentence. */
final class SquareClaims {
    private SquareClaims() {}
    private static final Pattern POSITIVE=Pattern.compile(
            "平方(?:使每个(?:差值|残差|数)|后|以后|之后|得到的结果|的结果|值)?(?:就|都|必然?|一定|总|恒|均|仍|也|才|会|变成|是|为|得到|等于|严格)*+(?:正数|正(?!确|负|好|常)|大于[0零]|>0)");
    private static final Pattern SIGNED=Pattern.compile(
            "(?:非[零0]|不为[零0]|不等于[零0]|≠0|异号|正负|有正有负|一正一负|正|负)(?:的)?(?:两项|两个|各项)?(?:残差项?|数值|实数|整数|小数|数|差值|值|项|元素|分量)?(?:和|与|或|、)?(?:正|负)?(?:残差|数|差值)?$");
    private static final Pattern CHINESE_VALUES=Pattern.compile(
            "(?:[正负]?[一二两三四五六七八九十百千万零〇]+(?:点[零一二三四五六七八九]+)?)(?:[和与及、或][正负]?[一二两三四五六七八九十百千万零〇]+(?:点[零一二三四五六七八九]+)?)*");
    private static final Pattern VALUES=Pattern.compile("[-+]?\\d+(?:\\.\\d+)?");
    // A pronoun can only borrow the immediately preceding operand, never a prior sentence.
    private static final Pattern REFERENCE=Pattern.compile(
            "(?:所以|因此|则|那么|此时|于是)?(?:它们?|其|(?:这|该|此|那)(?:一|个|些|两)?(?:行|项|条|数|值|点|残差|差值)(?:的?残差)?)?的?(?:分别|各自)?");
    // Without quotation marks a misconception verb scopes only its direct complement.
    // A later proposition must be checked independently, even within the same sentence.
    private static final Pattern MISCONCEPTION=Pattern.compile(
            "(?<!不是)(?<!并非)(?<!没有)(?:误以为|误认为|错误地?认为|错把|误写成|错写成|误写为|误判为|误解为|错以为|错误地?声称)"
            +"(?:任何|所有|每个|每一个|一切|任意|全部|这个|该|每行)?(?:的)?(?:[零0]|[零0]?残差|数|值|差值|正负残差)?(?:的)?$");
    private static final String ONE="(?<!所)(?:含有?|有|出现|存在|仅有?|只含|单个|单项|单行|(?=一[个项行条]))(?:至少)?(?:一(?:个|项|行|条))?(?:[零0]残差|残差(?:等于|是|为|=)[零0](?![.0-9])|预测准确)";
    private static final String TOTAL="(?:全组|整组|残差)?平方和(?:可以|就|必然|也|一定|便|必)*(?:为|等于|是|=)[零0](?![.0-9])";
    private static final Pattern BAD_SUM=Pattern.compile(
            "(?:只要|若|如果)?"+ONE+"(?:时|了)?,?(?:[零0]的平方仍?为[零0],?)?(?:那么|说明|表明|因此|所以|则|就能推出|就有|就意味着|就能说明|就|便|即可推出)?"+TOTAL
            +"|"+TOTAL+",?(?:只需|只要|因为|只须|只需要)"+ONE);
    // For an intervening explanation keep the original explicit implication check.
    private static final Pattern EXPLAINED_SUM=Pattern.compile(ONE+"[^。;]{0,18}?(?:说明|表明|因此|所以|则|就能推出|就有|就意味着|就能说明)"+TOTAL);
    private static final Pattern NAMED=Pattern.compile("([甲乙丙丁AB](?:项|行|组)?|第[一二三四1234](?:行|项))");
    private static boolean sameTarget(String previous,String subject) {
        var reference=NAMED.matcher(subject);
        if(!reference.find()) return REFERENCE.matcher(subject).matches();
        var labels=NAMED.matcher(previous);
        String last="";
        while(labels.find()) last=labels.group();
        return reference.group().equals(last)&&REFERENCE.matcher(reference.replaceFirst("该项")).matches();
    }
    private static final Pattern BIND=Pattern.compile(
            "(?<=[零0-9正负]|残差|数值|差值|非零值|非零数|非零项)(?:时|的情况下)?(?=(?:则|那么|此时)?(?:它们?|其|[该这此那](?:一|个|些|两)?(?:行|项|数|值|残差|差值)|[甲乙丙丁AB](?:项|行|组))的?平方)");
    private static final Pattern REVERSED=Pattern.compile(
            "((?:其|它的|该项的|残差的)?平方(?:一定|必)?(?:为正|是正数)),?(?:只要|当且仅当|前提是|如果|只需)((?:该项|该行|这个)?残差(?:不为|非|不等于|为|等于)[零0])(?![0-9.])");
    static String comparison(String text) {
        String s=text.replaceAll("\\s","");
        if(s.contains("交叉项")||s.contains("交叉乘积"))
            return "本课只用四则运算。先算两种结果再相减，不使用未学的代数术语。";
        if(s.matches(".*(?:逐项|分别)?平方(?:后|会|仍|可以|能|将)*保留(?:了|原有的?|残差的?)?(?:正负|符号|方向).*"))
            return "平方不能还原方向，正负相反的两个数乘自己会得到相同结果。";
        if(s.matches(".*(?:残差和的平方(?:绝不|一定不|总不|永远不|不可能)会?大于残差平方和|(?:全|都)?同号(?:非零)?(?:则|时|，|,)*(?:差额|两者之差)(?:为|是|等于)[零0]).*"))
            return "两项同号非零时先加后平方更大。用1、2复算，逐项平方和5，先加后平方9，差为负4。";
        if(s.matches(".*(?:平方和减去?(?:残差)?和的平方|逐项平方和减去?先加后平方)[^。；;]{0,40}(?:差额|差)(?:应|就)?(?:等于|是|为)(?:两|二|2)倍[^。；;]{0,18}乘积.*"))
            return "差额方向反了。两项残差先相乘，再乘2，最后用0减去这个结果。";
        return null;
    }
    static String check(String sentence) {
        // A quoted misconception must be explicitly refuted, not simply surrounded by quotes.
        sentence=sentence.replaceAll("“[^”]*?平方[^”]*?”(?:这个说法|这一说法|的说法)?(?:是)?(?:错误的?|不成立|不正确|不对|有误)","已反驳的说法");
        sentence=sentence.replaceAll("(?<!不是)(?<!并非)(?<!没有)(?:误写成|误写为|错写成|误认为|错误地认为|误以为|错误说法[:是]|不可写成|不能写成|不能认为|不要写成)[“「\"]([^”」\"]*平方[^”」\"]*)[”」\"]","已标明的误区");
        for(var rule:java.util.List.of(BAD_SUM,EXPLAINED_SUM)) {
            var sums=rule.matcher(sentence);
            while(sums.find()) {
                if(rule==EXPLAINED_SUM&&sums.group().matches(".*(?:不能|无法|不代表|不足以|并非|不可以|并不|不可|未必|全为零|全都为零|所有残差|每个残差).*")) continue;
                if(sentence.substring(0,sums.start()).matches(".*(?:所有|仅当|只有|不含|没有|并没有|不能认为|误以为|误认为|并非|不能说|不是|不代表)$")) continue;
                if(sentence.substring(sums.end()).matches("^(?:的说法|这一说法)?是?(?:错|不成立|不正确|不对).*")) continue;
                return "请核对「"+sums.group()+"」。一行准确不够，例如残差0和2的平方和为4，必须每行都是零。";
            }
        }
        sentence=BIND.matcher(REVERSED.matcher(sentence).replaceAll("$2,$1")).replaceAll(",");
        String previous="";
        for(String part:sentence.split("(?<![0-9]),|,(?![-+0-9])|但是?|然而|而且|同时")) {
            var hits=POSITIVE.matcher(part);
            int start=0;
            while(hits.find()) {
                String subject=part.substring(start,hits.start());
                start=hits.end();
                if(MISCONCEPTION.matcher(subject).find()) continue;
                if(subject.matches(".*(?:并非|不能说|并不是|不是|未必|不一定|不能认为|不可说)(?!误以为|误认为|误写|错写|误判|错误地?认为)[^“”]{0,12}$")) continue;
                if(subject.matches(".*[“「\"]([^”」\"]*)$")&&part.substring(start).matches("^[”」\"](?:的说法|这一说法)?(?:是)?(?:错|不对|不成立|不正确|有误).*")) continue;
                if(subject.matches(".*(?:反例|错误说法|误区)[:“]*[^”]{0,12}$")&&part.substring(start).matches("^[”]*[:]?[^。]*(?:零的平方仍?为零|0²=0|错误|不成立).*")) continue;
                boolean refers=!previous.isEmpty()&&sameTarget(previous,subject);
                String fragment=refers?previous+"，"+subject:subject;
                if(refers) subject=previous;
                // A prior conclusion such as 平方非负、仅非零值... cannot qualify a new assertion.
                // A completed equation before a list separator is a conclusion, not a second operand.
                subject=subject.replaceFirst("^.*(?:平方(?:后|仍|也)*(?:是|为|等于|=)|[零0](?:[×*][零0]|(?:\\^)?2)=)[零0]、","");
                String local=subject.replaceFirst("^.*(?:、仅|、只有|、且|、但|:|则仅)","");
                String operand=local.replaceAll("(?:各自|分别|逐个|的|后|时|取|进行|都|再|经|经过|[)）])++$","");
                if(operand.matches("(?:除[零0](?:以)?外|除了[零0]|排除[零0])(?:的)?(?:一切|所有|任何)?(?:数|残差|差值)?")) continue;
                var signed=SIGNED.matcher(operand);
                if(signed.find()) {
                    String prefix=operand.substring(0,signed.start());
                    // “非负数” and “零和正数” still include zero. “非零和非零” does not.
                    boolean mixed=prefix.matches(".*(?:非|含[零0]的?|(?<![非0-9])[零0](?:残差项?|值|数|项)?[和与、或,])$");
                    if(!mixed&&!operand.contains("不全为零")) continue;
                }
                String written=operand.replaceFirst("^(?:甲组|乙组|丙组)?(?:残差|差值|数值)(?:为|是|等于)","");
                if(CHINESE_VALUES.matcher(written).matches()&&
                        java.util.Arrays.stream(written.split("[和与及、或]")).allMatch(n->n.matches(".*[一二两三四五六七八九十百千万].*"))) continue;
                var values=VALUES.matcher(operand);
                boolean any=false,zero=false;
                while(values.find()) {
                    any=true;
                    zero|=new java.math.BigDecimal(values.group()).signum()==0;
                }
                if(any&&!zero&&operand.matches(".*\\d$")&&!operand.matches(".*(?:零|\\d[-+]\\d).*")) continue;

                return "请核对「"+(refers?fragment:local)+hits.group()+"」。零的平方仍为零。平方非负，仅非零值平方为正。";
            }
            previous=part;
        }
        return null;
    }
}
