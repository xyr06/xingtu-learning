package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.obj;

class LessonChecksTest {
    @Test void comparisonAtArithmeticLevel() {
        for(String claim:new String[]{"逐项平方会保留正负号的信息","残差和的平方绝不会大于残差平方和","全同号则差额为0",
                "用交叉项核验","用残差平方和减去残差和的平方，这个差额应等于两倍的所有两两残差乘积之和"})
            assertNotNull(SquareClaims.comparison(claim),claim);
        assertNull(SquareClaims.comparison("平方不保留符号。用残差平方和减去残差和的平方，两项时差额等于负二倍乘积。"));
    }
    @Test void localConditions() {
        assertNull(LessonChecks.concept("仅当所有残差为零时平方和为零"));
        assertNull(LessonChecks.concept("只有非零数值平方后才为正"));
        for(String noun:new String[]{"项","实数","分量","元素","残差项"}) {
            assertNull(LessonChecks.concept("其余非零"+noun+"平方后仍是正数"));
            assertNotNull(LessonChecks.concept("零项与非零"+noun+"平方后都是正数"));
        }
        assertNull(LessonChecks.concept("零的平方为零、非零残差平方为正"));
        assertNull(LessonChecks.concept("平方项非负如0²＝0、非零项平方为正"));
        assertNotNull(LessonChecks.concept("甲组残差＝0、非零项平方为正，零项平方也为正"));
        assertNotNull(LessonChecks.concept("零的平方为零、零和非零残差平方都为正"));
        assertNull(LessonChecks.concept("乙项残差非零，则乙项平方为正"));
        assertNotNull(LessonChecks.concept("甲项残差非零，则乙项平方为正"));
        assertNull(LessonChecks.concept("若残差非零时其平方为正"));
        assertNotNull(LessonChecks.concept("一个零残差对应一行准确，因此平方和为零"));
        assertNull(LessonChecks.concept("所有残差为零，平方和为零"));
        assertNotNull(LessonChecks.concept("单个残差为零，平方和为零"));
        for(String sep:new String[]{"","，",","}) {
            for(String ref:new String[]{"其","它的","则该项的"}) {
                assertNull(LessonChecks.concept("只要有一个非零残差"+sep+ref+"平方为正、平方和必大于零"));
                assertNotNull(LessonChecks.concept("只要有一个零残差"+sep+ref+"平方为正"));
                assertNotNull(LessonChecks.concept("零和非零残差"+sep+ref+"平方都为正"));
            }
            for(String prefix:new String[]{"只要有一个残差","当该行残差"}) {
                assertNull(LessonChecks.concept(prefix+"不为零"+sep+"其平方为正"));
                assertNotNull(LessonChecks.concept(prefix+"为零"+sep+"其平方为正"));
            }
            assertNotNull(LessonChecks.concept("只要有一个残差为零"+sep+"平方和就为零"));
            assertNull(LessonChecks.concept("只要有一个残差为零"+sep+"不能说明平方和为零"));
            assertNull(LessonChecks.concept("平方为正"+sep+"前提是残差非零"));
            assertNotNull(LessonChecks.concept("平方为正"+sep+"前提是残差为零"));
            assertNotNull(LessonChecks.concept("平方和为零"+sep+"只要有一个残差为零"));
        }
        assertNull(LessonChecks.concept("“只要有一个残差为零，平方和就为零”是错误的，反例是0和2"));
        assertNotNull(LessonChecks.concept("若残差非零其平方为正，但该行残差为零其平方为正"));
    }
    @Test void rejectAmbiguousScalesAndDoNotInferMistakesFromTitles() {
        assertFalse(TransferTask.credibleScale("整栋住宅楼日用水量","升"));
        assertFalse(TransferTask.credibleScale("仓库出库单量","单"));
        assertFalse(TransferTask.credibleScale("每批抽检零件尺寸核对值","毫米"));
        assertTrue(TransferTask.credibleScale("车间每小时零件产量","件"));
        assertEquals(ResidualFocus.ZERO,ResidualFocus.from("残差和的平方与预测方向 未达标：全零条件"));
        assertEquals(ResidualFocus.GENERAL,ResidualFocus.from("预测方向 未达标：判别一手史料"));
    }
    @Test void verifyEveryBlindColumn() {
        var expected=obj().arrayNode();
        expected.addArray().add(7).add(-10).add(149).add(9);
        var blind=obj().put("realistic",true).put("basis","每小时数十件");
        var group=blind.putArray("groups").addObject().put("u",7).put("v",-10).put("signedSum",-3).put("sumSquared",9).put("squares",149);
        assertNull(TransferTask.verifyBlind(expected,blind));
        for(String key:java.util.List.of("u","v","signedSum","sumSquared","squares")) {
            int value=group.path(key).asInt();
            group.put(key,value+1);
            assertNotNull(TransferTask.verifyBlind(expected,blind));
            group.put(key,String.valueOf(value));
            assertNotNull(TransferTask.verifyBlind(expected,blind));
            group.put(key,value);
        }
        assertNotNull(TransferTask.verifyBlind(expected,blind.put("realistic",false)));
    }
    @Test void cancellationGapUsesInternalUnit() {
        var gaps=new java.util.HashSet<Integer>();
        for(int i=0;i<10;i++) {
            gaps.add(TransferTask.gap("unit"+i,ResidualFocus.GENERAL));
            assertEquals(1,TransferTask.gap("unit"+i,ResidualFocus.ORDER));
        }
        assertEquals(java.util.Set.of(1,2,3,4,5),gaps);
        assertThrows(IllegalArgumentException.class,()->TransferTask.gap("",ResidualFocus.ZERO));
    }
    @Test void unquotedCorrectionHasOneComplement() {
        for(String statement:new String[]{"自查时重点看是否用实际减预测、是否把零残差判成准确、是否误以为零平方为正",
                "核对时自查是否用了实际减预测、是否把零残差判成准确、是否误以为零平方为正",
                "并自查是否用了实际减预测、是否把零残差判为准确、是否误以为零平方为正",
                "是否误以为零的平方为正","不要误认为所有残差平方后都为正"}) {
            assertNull(LessonChecks.concept(statement),statement);
            assertNotNull(LessonChecks.concept(statement+"，任何残差平方必为正"));
        }
        assertNotNull(LessonChecks.concept("我认为零的平方为正"));
        assertNotNull(LessonChecks.concept("不是误以为零的平方为正"));
        assertNotNull(LessonChecks.concept("误以为方向错了却坚持零平方为正"));
    }
    @Test void correctionQuotesAreLocal() {
        for(String ref:new String[]{"该行","这一项的","此行残差的","该行的","那么它的","其"}) {
            assertNull(LessonChecks.concept("如果残差非零，"+ref+"平方就为正。"));
            assertNotNull(LessonChecks.concept("该行残差为零，"+ref+"平方就为正。"));
            assertNotNull(LessonChecks.concept("如果残差非零。"+ref+"平方就为正。"));
        }
        assertNull(LessonChecks.concept("如果残差非零，其平方为正。"));
        assertNotNull(LessonChecks.concept("若残差为零，其平方为正。"));
        assertNull(LessonChecks.concept("⑤“平方非负”是否被误写成“平方一定为正”？"));
        assertNull(LessonChecks.concept("是否把“平方非负”误写成“平方一定为正”？"));
        assertNull(LessonChecks.concept("不要写成「任何残差平方后都为正」，零是反例。"));
        assertNotNull(LessonChecks.concept("“平方一定为正”是正确的。"));
        assertNotNull(LessonChecks.concept("误写成“平方一定为正”，且每个数平方都为正。"));
        assertNotNull(LessonChecks.concept("是否误写成“平方非负”？零的平方为正。"));
    }
    @Test void writtenNumbers() {
        for(String text:new String[]{"负八的平方是正","正七和负八的平方都为正","残差为负八，其平方为正","负零点五平方为正"})
            assertNull(LessonChecks.concept(text),text);
        for(String text:new String[]{"零的平方为正","负零平方为正","负八和零平方都为正","零点零的平方为正","正七和负八平方为正，所有残差平方都为正"})
            assertNotNull(LessonChecks.concept(text),text);
    }
    @Test void scopeAndSigns() {
        for(String valid:new String[]{"甲组正负残差平方后都为正，不能相互抵消。","正残差和负残差的平方都为正。",
                "两个异号残差分别平方后都为正","非零残差的平方为正","零的平方为零，平方非负。",
                "残差不为零时，平方为正","残差为+6和−7，平方后都为正","并非任何残差平方后都为正",
                "“任何残差平方后都为正”是错误的，反例为零。","不一定每个残差平方都为正","每个残差平方非负","含零残差不能说明平方和为零","除零以外的所有数平方后都为正",
                "由此得出平方非负、仅非零值平方为正","如果一个残差不为零，它的平方就为正。",
                "该项为非零残差，那么它的平方必然为正。",
                "残差为0.5，平方为正","“任何残差平方后都为正”这一说法不成立，零是反例"})
            assertNull(LessonChecks.concept(valid),valid);
        for(String invalid:new String[]{"任何残差平方后都为正，但非零残差才需要考虑。","非零残差平方为正而且零残差平方为正",
                "所有残差平方必为正","零和正负残差的平方都为正","全零残差平方后均为正","0平方为正",
                "残差为+6、0和−7，平方后都为正","残差为0，平方为正","非负数平方后都为正","若残差为零，它的平方就为正","平方非负、任何残差平方都为正","残差是2,0,-3，平方后都为正","只要有一个零残差就能说明平方和为零",
                "“任何残差平方后都为正”是正确的","非零值平方为正；任何残差平方都为正"})
            assertNotNull(LessonChecks.concept(invalid),invalid);
        assertTrue(LessonChecks.concept("任何残差平方后都为正，但非零残差才需要考虑。").contains("任何残差平方后都为正"));
    }

    @Test void verifyMoveBeforeExplaining() {
        String q="用凑十法算7＋8";
        var move=AdditionMove.parse(q,"从8里取出2给7，9+6=15");
        assertTrue(move.facts().get("resultCorrect").asBoolean());
        assertFalse(move.facts().get("methodCorrect").asBoolean());
        assertFalse(move.agrees(move.facts().put("answer","7＋2＝10")));
        assertFalse(move.agrees(move.facts().put("answer","给的量和剩下的量相等，总和就不变。")));
        assertTrue(AdditionMove.parse(q,"从7取2给8，10+5=15").facts().get("methodCorrect").asBoolean());
        assertNull(AdditionMove.parse("算7+8","从8取2给7，9+6=15"));
    }

    @Test void methodAndResultAreIndependent() {
        assertNotNull(LessonChecks.concept("8+3=11 还没有凑满十"));
        assertNull(LessonChecks.concept("8+3=11，超过了十，拿多了。"));
        assertNotNull(LessonChecks.concept("乙组含零残差，零的平方仍为零，说明平方和可以为零。"));
        assertNull(LessonChecks.concept("只有全组都为零时平方和才为零。"));
        assertNull(LessonChecks.concept("两行残差平方均为正确结果。"));
        assertNotNull(LessonChecks.concept("每个残差平方后均为正。"));
        assertNull(LessonChecks.concept("正残差和负残差各自平方后都为正，零残差平方后仍为零。"));
        assertNotNull(LessonChecks.concept("正残差和负残差各自平方后都为正，零残差平方后都为正。"));
        assertNotNull(LessonChecks.concept("若从8里取2，会算成7+2=9，9+6=15虽然碰巧得数对，但拆数理由不对；"));
        assertNotNull(LessonChecks.concept("7+8从8取2得到9+6=15，碰巧得数对。"));
        assertNotNull(LessonChecks.concept("6＋7＝8＋5＝13，凑巧对了。"));
        assertNull(LessonChecks.concept("7+8=9+6=15，不是碰巧，和不变但还没凑成十。"));
        assertNull(LessonChecks.concept("7+8=10+5=15，先从8中取3。"));
    }
    @Test void originalDiagram() {
        String original="""
            本例自拟：8+7。
            补十量：8差2到10。
            从7中取出2根给8，8凑成一捆10根。
            取走量：2根。
            剩余量：7中剩下5根。
            最后：10+5=15。
            文字小棒图：
            8：||||||||
            7：|||||||||  → 取2根给8
            8+2=10；7剩下5
            10+5=15""";
        assertEquals(original.replace("7：|||||||||","7：|||||||"),LessonChecks.display(original));
    }
    @Test void countAndConservation() throws Exception {
        assertEquals("4个：○○○○",LessonChecks.display("4个：○○○"));
        assertEquals("3：● ● ●",LessonChecks.display("3：● ● ● ●"));
        assertEquals("3根：|||  2根：||",LessonChecks.display("3根：||||  2根：||"));
        for(String s:java.util.List.of("| 2 | 5 |","a || b","$|x|$","x: |1|","代码 `print('\\\\n')`"))
            assertEquals(s,LessonChecks.display(s));
        assertNotNull(LessonChecks.error("从7中取走2根，还剩6根"));
        assertNotNull(LessonChecks.error("8＋7＝16"));
        assertNull(LessonChecks.error("8＋7＝15"));
        assertNotNull(LessonChecks.error("3排，每排4个，一共11个"));
        assertNull(LessonChecks.error("3组，每组4根，共12根"));
        assertNotNull(LessonChecks.error("8+7=8+2+6=15"));
        assertNull(LessonChecks.error("8+7=8+2+5=15"));
        assertNotNull(LessonChecks.direction("残差是预测值与实际值之差"));
        assertNull(LessonChecks.direction("残差是实际值减预测值"));
        assertEquals(LessonChecks.examples("8+7"),LessonChecks.examples("7根，第二堆有8根"));
        assertEquals(LessonChecks.examples("5+8"),LessonChecks.examples("8根：||||||||\n2格空：□□\n5根：|||||"));
        assertEquals(LessonChecks.examples("9+4"),LessonChecks.examples("左边摆9根，右边摆4根"));
        assertEquals(LessonChecks.examples("9+5"),LessonChecks.examples("第一行9根，第二行5根"));
        assertNotNull(LessonChecks.error("错样本：8+7，差3是对的，8+3=11，11+4=15"));
        assertNull(LessonChecks.error("错样本：8+7，误说差3。更正：8+2=10；7-2=5；10+5=15"));
        assertEquals(LessonChecks.examples("4+9"),LessonChecks.examples("小明做了9个纸鹤，又做了4个纸鹤。"));
        assertEquals(LessonChecks.examples("6+9"),LessonChecks.examples("第一筐有6个，第二筐有9个。"));
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        var body=obj().put("text",LessonChecks.display("已有8。\\n请补齐。"));
        assertEquals("已有8。\n请补齐。",mapper.readTree(mapper.writeValueAsBytes(body)).path("text").asText());
        assertTrue(LessonChecks.examples("大数9用▮▮▮▮▮▮▮▮▮表示，另一个加数4用◇◇◇◇表示。").contains("4+9"));
        assertTrue(LessonChecks.examples("大数8用小棒▮▮▮▮▮▮▮▮表示，另一个加数7用◇◇◇◇◇◇◇表示。").contains("7+8"));
    }
    @Test void headingCountMustMatchBody() {
        assertNotNull(LessonChecks.headingCount("八笔小店业务分录","先做六笔业务，逐笔写出借贷方向"));
        assertNotNull(LessonChecks.headingCount("六道题巩固","本节完成四道题并自查"));
        assertNull(LessonChecks.headingCount("六笔小店业务分录","先做六笔业务，逐笔写出借贷方向"));
        assertNull(LessonChecks.headingCount("十二步破十法","共12步，逐步核对"));
        assertNull(LessonChecks.headingCount("小店业务分录","先做六笔业务"));
        assertNull(LessonChecks.headingCount("八笔小店业务","示范两笔，自己再做六笔，共八笔"));
        assertNull(LessonChecks.headingCount("破十法一步","第1步拆十"));
    }
    @Test void dayAuditRejectsHeadingCountMismatch() {
        var client=mock(AgentModelClients.class);
        var pass=obj();
        pass.putArray("issues");
        pass.putArray("checks").addObject().put("proof","独立核对").put("feasible",true);
        when(client.json(any(),anyString(),anyString(),anyList())).thenReturn(pass);
        var day=obj().put("title","八笔小店业务回顾").put("objective","独立完成分录");
        day.putArray("units").addObject().put("title","先做六笔业务");
        assertNotNull(SelfStudy.auditDay(client,obj(),day));
        verifyNoInteractions(client);
        day.put("title","六笔小店业务回顾");
        assertNull(SelfStudy.auditDay(client,obj(),day));
    }
    @Test void dayCannotOverrideArithmetic() {
        var client=mock(AgentModelClients.class);
        var pass=obj();
        pass.putArray("issues");
        pass.putArray("checks").addObject().put("proof","独立核对").put("feasible",true);
        when(client.json(any(),anyString(),anyString(),anyList())).thenReturn(pass);
        var day=obj().put("objective","十几拆成十和几，先算十减减数，再与剩余的几合并");
        day.putArray("units").addObject().put("title","破十法");
        for(var title:java.util.List.of("破十法：从十几里先减十再合并剩余","先从被减数中减去10，然后合并个位"))
            assertNotNull(SelfStudy.auditDay(client,obj(),day.put("title",title)));
        assertNull(SelfStudy.auditDay(client,obj(),day.put("title","拆出十，先算十减减数，再合并个位")));
    }
    @org.junit.jupiter.api.Test void explicitPacing() {
        assertEquals(2,ProjectWorkflow.explicitUnitCount("已有两份资料，分两个单元依次教学。"));
        assertEquals(1,ProjectWorkflow.explicitUnitCount("请分为一个学习单元"));
        assertEquals(0,ProjectWorkflow.explicitUnitCount("不要分两个单元"));
        assertEquals(0,ProjectWorkflow.explicitUnitCount("分两个单元吗？"));
    }
    @org.junit.jupiter.api.Test void hintBoundaries() {
        assertTrue(AdditionMove.leaksSum("用凑十法算7＋8","检查是否还是１５。"));
        assertTrue(AdditionMove.leaksSum("用凑十法算9+8","检查是否还是十七。"));
        assertFalse(AdditionMove.leaksSum("用凑十法算7+8","先凑到10。"));
    }
    @org.junit.jupiter.api.Test void consistency() {
        for(String wrong:new String[]{"零平方仍是零，只有非零值平方才为正，所以不能用零残差验证非负","平方使每个差值都变成正数","每个差值平方后都是正数","1捆6根写15","7根：||||||"})
            org.junit.jupiter.api.Assertions.assertNotNull(LessonChecks.concept(wrong));
        org.junit.jupiter.api.Assertions.assertNull(LessonChecks.concept("残差的平方不一定是正数。每个残差平方并非都是正数。"));
        org.junit.jupiter.api.Assertions.assertNull(LessonChecks.concept("平方一定非负，但不一定为正数。平方后可能是零，也可能是正数。"));
        org.junit.jupiter.api.Assertions.assertNull(LessonChecks.concept("19−19＝0，平方非负。只有非零值平方为正。1捆6根是16根。7根：|||||||"));
        org.junit.jupiter.api.Assertions.assertNotNull(LessonChecks.direction("破十法先减十再相加"));
    }
}
