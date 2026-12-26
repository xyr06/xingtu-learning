# R3 评分及时间契约 · 83c9f81 增量

POST /v2/practices 创建时将主观题私有量表冻结在答案键，pointsV1 包含 total 和 items，每项 id、criterion、max，max 兼作权重。仅服务器持有。旧卷若只有文字量表，按原题和原键重建且不看用户答案，冻结后才可用。没有可信依据时不猜分。

POST /v2/practices/{id}/submit 沿用 answers 和 requestId。GET /v2/practices/{id} 读 state、answers、practiceRevision、result。新增 gradingStatus=REVIEW_PENDING 时 state 仍为 IN_PROGRESS，整卷不计分，无 result，保留答案和附件，禁止改答及看提示。原请求重放幂等。重评用新 requestId 与最新 practiceRevision POST submit，不传答案。客户端先判断待复核，再显示成绩。示意回读：

```json
{"state":"IN_PROGRESS","gradingStatus":"REVIEW_PENDING","practiceRevision":3,"answers":["6+4=10"],"canRetry":true}
```

判定可靠才返回 GRADED。原 score 为百分制整数，正确性以 correct 为准。新增 rawScore、maxScore、criteria。模型逐项给 earned、max、id、met、basis，声明 uncertain。逐项校验原始分母与得分，不接受模型决定总分。各题按原始分乘100除以原满分向下取整，满分仅全部达标。整卷按未作废题的整数标准分等权均值向下取整，全部作废为 null。缺答计零。GET 旧成绩保持原貌，不能根据低分或评语自动改判。

POST /v2/practices/{id}/appeal 传 questionId、practiceRevision、reason、requestId，不能补交。原判与纠正事件保留，按最新有效证据读日报和掌握。纠正后刷新练习、报告、错题和后续日。已学内容和锁定日不改写。

项目列表和详情 updateTime 为 UTC ISO 8601，Z 为零时区。按项目 timezone 转换显示，例如 2026-12-21T07:58:00Z 在 Asia/Shanghai 为 15:58，15:59:59Z 和 16:00:00Z 分别是 21 日 23:59:59 和 22 日 00:00:00。日期字段 date 是项目本地自然日，不能再按 UTC 转换。

## R3 复验与纠正流程

只在已授权的只读会话按用户和练习定位。下例的两个问号依次绑定 owner_id、practiceId。旧数据缺分母仅表示需要复核，不能据此识别错判。原始答案和附件留在受控环境。

```sql
SELECT i.id, t.qid, t.score, t.full_mark, t.earned, t.ok, t.decision,
       i.state_json->>'$.revision' AS practiceRevision
FROM practice_instance i
JOIN JSON_TABLE(i.state_json,'$.result.results[*]' COLUMNS(
    qid VARCHAR(64) PATH '$.questionId', score INT PATH '$.score',
    full_mark INT PATH '$.maxScore', earned INT PATH '$.rawScore',
    ok INT PATH '$.correct', decision VARCHAR(20) PATH '$.disposition'
)) t ON TRUE
JOIN JSON_TABLE(i.paper,'$.questions[*]' COLUMNS(
    qid VARCHAR(64) PATH '$.questionId', kind VARCHAR(20) PATH '$.questionType'
)) q ON q.qid=t.qid
WHERE i.owner_id=? AND i.id=? AND i.state_json->>'$.state'='GRADED'
  AND q.kind IN ('short','case','proof','open','code')
  AND COALESCE(t.decision,'') <> 'VOID'
  AND (t.full_mark IS NULL OR t.full_mark<=0 OR t.earned IS NULL
       OR t.earned NOT BETWEEN 0 AND t.full_mark OR t.score IS NULL
       OR t.score<>FLOOR(100*t.earned/NULLIF(t.full_mark,0))
       OR t.ok IS NULL OR t.ok<>(t.earned=t.full_mark));
```

1. 比对 GET 练习、原 submit 事件、题面和私有原键。确认实例、题号和版本。不能把 OCR 转录疑点当成可靠证据。拍照作答按用户确认的文本评分，附件哈希在写入前复验。
2. 只经本人账号发起单题申诉。例如 POST /v2/practices/{id}/appeal 请求体 `{"requestId":"ref1","practiceRevision":2,"questionId":"ref2","reason":"逐项满分却按五分计入百分制，请复核。"}`。两次复核结论及归因须一致，主观题另按冻结量表复判。失败时保留旧记录。成功返回新 practiceRevision、disposition、feedback、result。KEEP 保留，ACCEPT 恢复满分，PARTIAL 上调但仍未满分，VOID 排除无效题。已复核题不可重复纠正。重放同一请求返回原结果，版本冲突重新读取。
3. 只取最新有效证据，保留原交卷事件和旧证据。误判错题归档并从有效列表排除。检查日报告 evidence、records、mastery、adjustments、reviewHistory 与次日 shortReview。已锁定日和历史学习小结保留原快照，纠正以实时报告为准。
4. 待复核的 POST 响应含 state、practiceRevision、gradingStatus、canRetry、questionIndex（从 0 开始），完整答案从 GET 恢复。重评示例 `{"requestId":"ref3","practiceRevision":3}`。切勿用空数组覆盖原答。新生成任务 GET /v2/jobs/{id} 用 attempts 看累计执行次数，manualRetries 看用户重试次数，canRetry 判断是否可以手动重试。内部一次 422 不代表任务终态失败。
