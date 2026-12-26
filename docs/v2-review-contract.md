# 后端联调契约 · a5af98c 增量

沿用 /api、Token、X-Xingtu-Version=2 和 data 包装。保留全部旧字段。以下是统筹验收/会计.jsonl 第 2、6、10、15 行的真实字段节选（缩短文本、移除标识）。

```json
{"kind":"stated","label":"当前基础","typedValue":"零基础，不懂资产与负债"}
{"assessment":{"scope":"phase","status":"PENDING","minutes":5},"reviewMinutes":1}
{"type":"case","origin":"supplement","body":{"text":"三个小店事例，逐个圈、逐个说。"},"evidenceIds":[]}
{"level":1,"totalLevels":4,"answerViewed":false,"practiceRevision":2}
```

* X01/06 GET /v2/units/{id} blocks 结构化题干为空显示 body.text。supplement 星图补充。original 原文、explained 解释须有 evidenceIds 和可用页，sourceUnavailable 优先隐藏出处。external 仅经核验才可标外部，本版不生成。未知不推断。核对段 body.checkFor 指向本讲义 practice 块 id，body.collapsed 默认 true。旧版可折叠自测后核对段。
* X02 GET /v2/projects/{id}/report?scope=day&dayId=… 的 mastery 仍是项目级。evidence[] 按 nodeId 分组，instance 回查 GET /v2/practices/{instance}，新增 dayId、questionId、submittedAt（UTC 提交事件时间）、score、errorType、feedback、nextStep，保留 correct/hints/transfer。adjustments[] 为来源日在范围内的现行 shortReview，new.minutes 已含在目标日订正预算，budgetDeltaMinutes 为日总预算变化。撤销后移除。空数组、缺值或 null 显示暂无，跳测看 days[].assessment.status=SKIPPED，不补目标或日期。
* X03/05/06 POST /v2/practices 传 projectId/dayId/scope/requestId，随堂加 unitId。questions[].mode 为 independent 或 guided，fill 用 slotCount 个输入，answers 对应项为数组。随堂 POST /v2/practices/{id}/hints 传新 requestId，恢复读 hints 和 hintHistory。正式禁提示，用 /answers 暂存，/submit 交卷。相同操作重试保持原请求体和 requestId，换题用新 ID。分别记录 HTTP 与业务 code，失败不清旧实例。
* X04 GET /v2/projects/{id}/drafts/{draftId} 画像 facts.kind 为 stated 陈述、assumed 假设、suggested 建议、inferred 推断，sourceRef 回指消息。phases[].weightPercent 为时间占比，reason/strategy 和 nodes[].requires 为依据、方法与先修。days[].units[] 用 ordinal、activities、criterion、minutes、materialIds，日预算等于单元合计加 assessment.minutes 加 reviewMinutes（20 分为 16+3+1）。旧版缺字段不猜。
* X07 POST /chat/send 传 content/requestId，求建议可只返回 message，不视为确认。

## 整改后真实响应节选

以下为独立库回读的字段子集，去掉实例、题号和绝对时间。正式 multiple 提交项必须是选项键数组，不能传单个字符串。未作答用 null。随堂出题时 mode=independent，使用提示后重新 GET 则为 guided，旧卷缺字段时参考 hints。

```json
{
  "evidence": [
    {"nodeId":"N1","hints":1,"score":100,"errorType":"NONE","nextStep":"不看提示再做一道同类题"},
    {"nodeId":"N1","hints":0,"score":0,"errorType":"CHECK_REQUIRED","nextStep":"回看错因并重做"},
    {"nodeId":"N1","hints":0,"score":100,"errorType":"NONE","nextStep":"尝试独立迁移"}
  ],
  "adjustments":[{"new":{"minutes":1},"budgetDeltaMinutes":0}]
}
```
