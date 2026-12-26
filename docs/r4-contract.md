# R4 跨端契约（75b69c2 增量）
- GET /v2/practices/{id} 和 POST submit 的 state=IN_PROGRESS 且 gradingStatus=REVIEW_PENDING 表示整卷未计分。禁止显示作废、分数或报告。保留 answers、attachmentIds、attachmentHash 和提示历史。仅 canRetry=true 时用新 requestId 和最新 practiceRevision 重交，不附答案、附件。首次失败后最多两次重评，新增 reviewAttempts 为累计未可靠判定次数。第三次仍失败返回 canRetry=false，提示保留答卷、暂停自动重试。相同请求重放不占次数。过期 409，改答、随堂提示或超限 422，正式测验提示 403。GET 与 POST 均沿用原字段。
- GET /chat/sessions (X-Xingtu-Version: 2) 增加 timezone，未绑定项目可空。updated 保留，新增 updatedAt 为 UTC ISO 8601。项目列表、详情按 timezone 渲染 updateTime，日期字段原样。当 Asia/Shanghai 的时间为 2026-12-21T16:00:00Z 应显示 12 月 22 日零点。
- GET /v2/days/{id} 的 minutesDone 仍为整分钟，新增 secondsDone 为去重后整秒；GET /v2/today 同步增加项目级 todaySecondsDone 与汇总 totalSecondsDone，GET /v2/projects/{id}/report 同步增加 secondsDone（原分钟字段均保留）。各学习日分别累计，重叠区间取并集再向下取整。补录指定 dayId，开始早于结束，结束不晚于服务器时间，跨度不超过24小时。跨午夜按指定学习日归属。
- 单元 body.text 的正文换行为实际 LF，JSON 只转义一次。代码和公式保留原始字符。展示使用保留换行样式，无需客户端全局替换。
