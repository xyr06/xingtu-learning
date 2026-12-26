# 第二轮联调 · b9bf437 增量

后端相对地址，H5 加 /api，Token 和 X-Xingtu-Version=2。沿用 data 包装。实测样本见同目录。R2/入口浏览器记录.json 已证实旧 /tasks?purpose=path_build 返回空时 GET /v2/projects 仍有 PROFILE_REVIEW 或 MATERIALS。

- GET /v2/projects 按更新时间及 ID 倒序，每页 30，存在 cursor 时原样编码传下页，按 projectId 去重，重进重新拉第一页。counts、total 包括 LEGACY。旧任务单独加载，LEGACY 只读镜像按 legacyProfileId 对应旧 profileId，勿当新项目。旧读接口若 readOnly 且 pathId 等于 V2 projectId 是兼容投影，按项目与日去重。禁止按标题合并。
- 选中后 GET /v2/projects/{projectId}。绑定 projectId、sessionId，跨账号清空。缺失会话时仅传项目，由后端校验。新增 profileDraftId、pathDraftId、planDraftId 指向已确认快照，GET /v2/projects/{id}/drafts/{draftId} 回读。materials 为已选资料。更新按钮按状态分流。

|状态|行为|
|---|---|
|PROFILING|/chat/send 带原项目继续|
|PROFILE_REVIEW / PATH_REVIEW / PLAN_REVIEW|先核对 pending，PATCH 草稿按 kind 传 factId、pathNodeId 或 dayId+unitId，patch、requestId、expectedVersion=pending.version。确认 POST /agent/runs/{draftId}/confirm 传 projectId、draftId、kind、contentHash、expectedVersion=pending.version、requestId|
|MATERIALS|PUT /v2/projects/{id}/materials 传 materials 数组、designPath=true、expectedVersion=项目 version、requestId。无资料传 []|
|DESIGNING / PLANNING|GET /v2/jobs/{planningJob}，可重试才 POST /retry。确认路径自动生成逐日草稿|
|ACTIVE|GET /path、/calendar（项目下），调整通过 POST /v2/projects/{id}/adjustments 提案并单独确认。正式快照不可直接 PATCH，不向旧任务发送新 ID|
|PAUSED / ARCHIVED / COMPLETED|保留原状态，恢复需用户明确操作|

- GET /v2/today 仅当日 ACTIVE，卡外 totalMinutesPlanned / totalMinutesDone，projects[] 以 projectId、dayId 绑定。todayMinutesPlanned 为实际安排，todayMinutesDone 为已记录时间，todayTotalUnits、todayCompletedUnits、todaySkippedUnits 分开。GET /v2/days/{dayId} 有 units、assessment、reviewMinutes、minutesPlanned、minutesDone、shortReview，未开始的缺省计数为 0。新增 dayStatus、projectStatus 区分状态，保留 status 兼容。切卡不写学习事件。
- GET /v2/projects/{id}/report?scope=day&dayId=… 按 evidence[].instance + questionId 定位 GET /v2/practices/{instance} 的 questions[i]、answers[i]、result.results[i]，保留 submittedAt、score、parts、errorType、feedback、nextStep。hintHistory[] 读取服务端提示，slotCount 决定 fill 数组长度，body.checkFor 指向讲义块 id，collapsed 默认折叠。正式卷不提供提示。
- adjustments[] 只列当前生效，reviewHistory[] 标记 APPLIED、UNDONE、NOT_APPLIED，空数组无调整。adjustment 单数是待确认变更。POST /v2/adjustments/{adjustmentId}/undo 传 projectId、requestId、expectedVersion=最新项目 version（不是调整创建版本）。409 重读，成功后刷新日报、次日和首页。重放同一请求原样使用相同 requestId，换题另取新 ID。

## 回读细节

- 列表与项目详情 updateTime 为 UTC ISO 时间，显示时转本地。GET /v2/units/{unitId} 的 practiceHistory 按创建版本倒序，含 practiceId、state、practiceRevision、hints。恢复用原 ID，切勿自动新建。GET /v2/practices/{practiceId} 可回读 answers 与 hintHistory，已提交取 result.results。成绩、解释等只在允许返回后展示，未答为 null。填空逐空 parts 是布尔数组，全对才计分。
- POST /v2/practices 生成失败可恢复时，错误 data 含 correlationId、questionIndex、stage、canRetry。日志按 ref 匹配，索引从 0 开始。原请求重试须保持整个请求体一致，包括 requestId，换题用新 ID。历史题不应因生成失败被清空。自动重试最多六个候选，每个仍要经过校验、盲解、复核。遇 409 刷新项目，正式卷已开始时恢复原卷。
- 已应用时用 canUndo 判断按钮，expectedVersion 用调整上的 expectedVersion 或最新项目版本。version 是生成此调整时的版本，用户继续学习后可能过期。撤销后 reviewHistory 保留 UNDONE。无可用订正时段返回 NOT_APPLIED 和原因，无调整空数组。nextStep 供展示，score 等字段在历史证据不完整或已裁定时可能缺省。
- 实测索引在同目录 后端证据/R2 下。双项目.mjs.jsonl 的 projects/detail/today/day 对应列表、详情、首页、日详情。增量会计.mjs.jsonl 的 profile/materials/path/plan/created/grade/undo 依次记录请求和回读，empty、report、next、undo 对应无调整、已应用、次日、撤销回读。末日.mjs.jsonl 的 last 是未应用。replay6/accounting.jsonl 的 blocks 含真实 checkFor 关联。文件内 ref 编号只在本文件有效。


## 交付会计的实测节选

下面为 data 局部字段。完整数组见联调样本.json。所有 ID 都在本轮文件内做了稳定映射，不能用来直接调用。

```json
{
  "evidence": {
    "instance": "ref60", "questionId": "ref62", "questionIndex": 1,
    "unitId": "ref19", "dayId": "ref17", "score": 0, "errorType": "OMITTED",
    "submittedAt": "2026-12-21T07:26:38.901746Z", "nextStep": "回看错因并重做"
  },
  "undoRequest": {"projectId":"ref1","requestId":"ref78","expectedVersion":32},
  "reviewHistoryAfter": [
    {"adjustmentId":"ref66","sourceDayId":"ref17","dayId":"ref21","state":"UNDONE",
     "applied":false,"version":32,"undoneVersion":33,"budgetDeltaMinutes":0}
  ]
}
```

该卷的第二题漏答。撤销地址是 POST /v2/adjustments/ref66/undo，撤销前占用次日原订正时间 1 分钟，撤销后 30 分钟总预算不变，次日 shortReview 已移除。另一个样本中，小学数学两门的项目 ref1、ref2 各有 3 个单元，计划分别 120、180 分钟。

## H5 复验发现

output/playwright-mixed 的旧任务由浏览器拦截模拟，真实 V2 数据保留。加入一条对应的 LEGACY 镜像后页面显示两行旧课。前端应使用 legacyProfileId 与旧 profileId 对应并保留一行。不要按课程名去重。output/playwright-r7 的列表日期为 UTC 值，请按用户时区转换。
