package com.a3.multi_agent_backend.agent.v2;

import java.util.*;
import java.util.regex.*;
import java.text.Normalizer;

final class LessonChecks {
    private LessonChecks() {}
    private static final Pattern COUNT=Pattern.compile("(?<![0-9])([1-9][0-9]?)(?:根|个|颗|只|枚)?[：:]\\h*([|｜●○〇⚫⚪•◆■](?:\\h*[|｜●○〇⚫⚪•◆■])*)");

    private static final Pattern MOVE=Pattern.compile("从(\\d{1,2})(?:根|个)?(?:中|里)?(?:取|拿|移)(?:走|出)?(\\d{1,2})[^。\\n]{0,25}?剩(?:下|余|了)?(\\d{1,2})");
    private static final Pattern GROUP=Pattern.compile("(\\d{1,2})(?:组|排|行)[,，]?每(?:组|排|行)(\\d{1,2})(?:根|个|颗)?[,，]?(?:共|合计|一共)(\\d{1,3})");
    private static final Pattern CHAIN=Pattern.compile("(?<![0-9.+=-])\\d{1,2}(?:[+-]\\d{1,2})+(?:=\\d{1,2}(?:[+-]\\d{1,2})*)+(?![0-9.+-])");
    private static final Pattern PLUS=Pattern.compile("(?<![0-9])([1-9])(?:\\+|加上?|根[，,](?:第[二2](?:堆|行|排)|右边)(?:有|摆)?)([1-9])(?![0-9])");
    static Set<String> examples(String text) {
        var pairs=new LinkedHashSet<String>();
        var m=PLUS.matcher(compact(text));
        while(m.find()) {
            int a=num(m,1),b=num(m,2);
            if(a+b>10) pairs.add(Math.min(a,b)+"+"+Math.max(a,b));
        }
        // Two labelled rows can describe the same task without an explicit plus sign.
        var rows=COUNT.matcher(text);
        int previous=0,end=0;
        while(rows.find()) {
            int value=num(rows,1);
            if(previous>0&&previous<10&&value<10&&previous+value>10&&rows.start()-end<45)
                pairs.add(Math.min(previous,value)+"+"+Math.max(previous,value));
            previous=value;
            end=rows.end();
        }
        var narrative=Pattern.compile("(?<![0-9])([1-9])(?:离10|距10|到10|差|根)[^0-9。]{0,9}(?:[0-9]{1,2}[^0-9。]{0,9}){0,2}(?:从|右边摆|第二堆有|另一个加数)([1-9])(?![0-9])").matcher(compact(text));
        while(narrative.find()) {
            int a=num(narrative,1),b=num(narrative,2);
            if(a+b>10) pairs.add(Math.min(a,b)+"+"+Math.max(a,b));
        }
        var labelledAddends=Pattern.compile("(?<![0-9])大数([1-9])[^0-9。]{0,24}另一个加数([1-9])(?![0-9])").matcher(compact(text));
        while(labelledAddends.find()) {
            int a=num(labelledAddends,1),b=num(labelledAddends,2);
            if(a+b>10) pairs.add(Math.min(a,b)+"+"+Math.max(a,b));
        }
        // Counted objects also occur in story problems, without a written equation.
        var objects=Pattern.compile("(?<![0-9])([1-9])(根|个|只|枚|颗|支|朵|张|本|条|块|件|人)(?!十)").matcher(compact(text));
        String unit="";
        previous=0;
        end=0;
        while(objects.find()) {
            int value=num(objects,1);
            if(objects.group(2).equals(unit)&&objects.start()-end<=24&&previous+value>10)
                pairs.add(Math.min(previous,value)+"+"+Math.max(previous,value));
            previous=value;
            unit=objects.group(2);
            end=objects.end();
        }
        return pairs;
    }
    static String compact(String text) {
        return Normalizer.normalize(text,Normalizer.Form.NFKC).replace("−","-").replaceAll("\\s+","");
    }
    private static int num(Matcher m,int i) {return Integer.parseInt(m.group(i));}

    private static final Pattern REDISTRIBUTION=Pattern.compile(
            "(?<![.\\d-])([1-9])\\+([1-9])(?:=|.{0,32}?(?:变成|得到|写成|成了|得出|变为|得到的是|拆成|得到的|变成了))([1-9])\\+([1-9])(?!\\d)");

    private static final Pattern MOVE_STEP=Pattern.compile(
            "从([1-9])(?:里|中)?取(?:出|走)?([1-9])[^。;]{0,16}?([1-9])\\+([1-9])=([1-9])[,，]([1-9])\\+([1-9])=(1[0-8])");

    private static boolean accidental(String s,int from) {
        String conclusion=s.substring(from,Math.min(s.length(),from+42))
                .split("[。!?;]")[0].replaceAll("(?:不是|并非|没有|没|不算|不能说|不能算|并未)(?:碰巧|偶然|凑巧|算错)","");
        return conclusion.matches(".*(?:碰巧|偶然|凑巧|结果算错|得数错|总数变了|和变了).*");
    }

    static String concept(String text) {
        String s=compact(text);
        String conservation="两加数一增一减同样多，总和保持不变。分别核对得数和是否按题意凑到十。";
        var moved=REDISTRIBUTION.matcher(s);
        while(moved.find()) {
            if(num(moved,1)+num(moved,2)!=num(moved,3)+num(moved,4)) continue;
            if(accidental(s,moved.end())) return conservation;
        }
        var step=MOVE_STEP.matcher(s);
        while(step.find()) {
            int taken=num(step,2),left=num(step,1)-taken,raised=num(step,3)+taken;
            if(taken==num(step,4)&&raised==num(step,5)&&raised==num(step,6)&&left==num(step,7)
                    &&raised+left==num(step,8)&&accidental(s,step.end())) return conservation;
        }
        var over=Pattern.compile("(?<![0-9])([1-9])\\+([1-9])=(1[1-8])[,，]?(?:还|仍|却)?(?:没|没有|未)(?:凑)?满(?:10|十)").matcher(s);
        while(over.find()) if(num(over,1)+num(over,2)==num(over,3))
            return "超过十表示拿多了，不可称为没满十。凑十这一步应恰好等于十。";
        var bundle=Pattern.compile("(\\d{1,2})捆(?:和|又|加|另有|零|,)?(\\d)根(?:小棒)?(?:,)?(?:共|一共|合计|表示|却?写成?|是|=)(\\d{1,3})").matcher(s);
        while(bundle.find()) if(num(bundle,1)*10+num(bundle,2)!=num(bundle,3)) return "每捆十根，重算整捆与散根的总数。";
        var row=COUNT.matcher(text);
        while(row.find()) if(row.group(2).replaceAll("\\h","").length()!=num(row,1)) return "逐行核对小棒字符数量与标注。";
        for(String clause:s.split("[。;!?\\n]")) {
            if(clause.matches(".*(?:不能|无法|不可|不应|不可以)(?:用|靠|拿)?(?:零|0)残差(?:来)?(?:验证|检验|说明)非负.*"))
                return "零是非负数。用19−19＝0验证边界，说明它反驳平方必为正。单一示例不能证明一般定理。";
            String issue=SquareClaims.check(clause);
            if(issue!=null) return issue;
        }
        return null;
    }

    static String direction(String text) {
        String s=compact(text);
        if(s.matches(".*(?:破十|拆出十|十减减数|10减减数).*") &&
                s.matches(".*(?:先|首先|第一步)(?:从|将|把)?(?:十几|被减数|原数)?(?:中|里)?(?:直接)?(?:减掉|减去|扣除|扣掉|减)(?:一个)?(?:十|10)(?![几一二三四五六七八九0-9]).*"))
            return "破十法须拆出十，用十减减数，再加剩余的几，不能从被减数先扣十。";
        if(s.contains("残差")&&s.matches(".*预测值?(?:(?:减去?|-)实际值?|[与和]实际值?之差).*"))
            return "明确有符号残差方向为实际值减预测值，避免反向或含混的差。";
        return null;
    }

    private static final Pattern QUANTITY=Pattern.compile("(?<![0-9一二三四五六七八九十])([0-9]{1,2}|[一二三四五六七八九十]{1,3}|两)(笔|道题|道|步)");

    private static int quantity(String s) {
        if(s.matches("[0-9]+")) return Integer.parseInt(s);
        if(s.equals("两")) return 2;
        String digits="零一二三四五六七八九";
        int ten=s.indexOf('十');
        if(ten<0) return s.length()==1?digits.indexOf(s.charAt(0)):-1;
        int tens=ten==0?1:digits.indexOf(s.charAt(0));
        int ones=ten==s.length()-1?0:digits.indexOf(s.charAt(s.length()-1));
        return tens<0||ones<0?-1:tens*10+ones;
    }

    /** A day heading that promises N transactions or steps must not be followed by a body that only counts a different number of them. */
    static String headingCount(String heading,String body) {
        var titles=QUANTITY.matcher(compact(heading));
        while(titles.find()) {
            int promised=quantity(titles.group(1));
            String unit=titles.group(2);
            if(promised<2) continue;
            boolean matches=false;
            Integer other=null;
            var found=QUANTITY.matcher(compact(body));
            while(found.find()) {
                if(!found.group(2).equals(unit)) continue;
                int n=quantity(found.group(1));
                if(n==promised) matches=true;
                else if(n>=2) other=n;
            }
            if(!matches&&other!=null)
                return "日标题写明"+promised+unit+"，正文却按"+other+unit+"安排。请让标题、目标与每单元数量一致，只改相关内容。";
        }
        return null;
    }

    // Only render explicitly labelled, uniform counters. A table pipe is not a counter.
    record Row(int count,String glyph,String gap) {
        String render() {return String.join(gap,Collections.nCopies(count,glyph));}
    }
    static String display(String text) {
        if(text.contains("~~~")||text.contains("```")||text.contains("\\begin{")) return text;
        if(text.contains("`")||text.contains("$")) return text;
        String prose=text.replaceAll("(?<!\\\\)\\\\n(?![a-zA-Z])","\n");
        var m=COUNT.matcher(prose);
        return m.replaceAll(hit->{
            String group=hit.group(2),glyph=group.substring(0,1);
            String rest=group.replace(glyph,"").strip();
            if(group.replace(" ","").length()==Integer.parseInt(hit.group(1))||!rest.isEmpty()||group.strip().length()==1||group.length()<2||Integer.parseInt(hit.group(1))>30) return Matcher.quoteReplacement(hit.group());
            var row=new Row(Integer.parseInt(hit.group(1)),glyph,group.contains(" ")?" ":"");
            return Matcher.quoteReplacement(hit.group().substring(0,hit.start(2)-hit.start())+row.render());
        });
    }

    static String error(String text) {
        if(text.matches("(?s).*(错例|错样本|错误样本|反例|错误示范).*")) {
            // The incorrect claim is intentional. Require an independently checkable correction.
            var m=PLUS.matcher(compact(text));
            if(m.find() && num(m,1)+num(m,2)>10 && text.matches("(?s).*(差|补十|取几).*")) {
                int a=Math.max(num(m,1),num(m,2)),b=Math.min(num(m,1),num(m,2));
                int gap=10-a,rest=b-gap;
                String fix=a+"+"+gap+"=10;"+b+"-"+gap+"="+rest+";10+"+rest+"="+(10+rest);
                String s=compact(text);
                if(!s.contains(fix)||Pattern.compile("差(?!"+gap+"是)[0-9]+是对的").matcher(s).find())
                    return "保留错例，删去错误的纠正理由。更正必须逐字附上这三式并解释取数："+fix;
            }
            return null;
        }
        String s=compact(text);
        var a=CHAIN.matcher(s);
        while(a.find()) {
            int expected=Integer.MIN_VALUE;
            for(String side:a.group().split("=")) {
                int value=0;
                for(String term:side.split("(?=[+-])")) value+=Integer.parseInt(term);
                if(expected!=Integer.MIN_VALUE&&value!=expected) return "等式不成立："+a.group();
                expected=value;
            }
        }
        var groups=GROUP.matcher(s);
        while(groups.find()) if(num(groups,1)*num(groups,2)!=num(groups,3)) return "分组数量与合计不符";
        var m=MOVE.matcher(s);
        while(m.find()) if(num(m,1)-num(m,2)!=num(m,3)) return "移走前数量不等于移走量加剩余量";
        var gap=Pattern.compile("(\\d{1,2})差(\\d{1,2})(?:到|凑成)10").matcher(s);
        while(gap.find()) if(num(gap,1)+num(gap,2)!=10) return "缺口与原数不能合成十";
        return null;
    }
}
