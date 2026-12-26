# 后端第一轮整改交接 · 2026-12-20

统筹复验入口为 feature/agent-rebuild。独立工作树原 cd2340b，无独有提交，保留 uploads-integration/，快进 7 提交到 main a5af98c。主目录前端改动未动，19280/19292 既有服务未替换。没有合并、推送、发布或关单。交接时 main 前进至 1c3c912，仅修改七个前端文件，与本分支修改文件无交集。

|提交|问题与文件|复验重点|
|---|---|---|
|c55f44b|docs/v2-review-contract.md|先冻结旧字段、请求、空值和新增字段|
|8053fc9|X01 EvidenceIndex、X02 ProjectRecords|断链标记，按节点和实例关联提交记录及有效复习调整|
|85abd58|X02 ProjectRecords、X03/X05 PracticeSession、X04 CurriculumDesigner、X06 UnitAuthor/ProjectController、X07 ConversationStep|申诉不套原分数，逐空盲解、同卷审校、失败阶段、时间权重、核对折叠与提示回读、求建议只读。新增或扩展 QuestionAuditTest、UnitVariantTest、ControlAuthorizationTest|

## 真实模型与数据库

在三个新建、仅回环可见的临时 MySQL 8 库运行独立 jar，显式引用主目录私有配置，覆盖测试数据源与端口。每次新注册，未把真实用户材料发给模型。A 为中途版本，B 追加紧凑 JSON 指令、fill 盲解对分及只读建议校验。B 后仅将授权失败重判限制到无待审稿的画像采集且只接受 answer、补多行空数校验和测试，这两点由隔离回归覆盖。C 用最终后端再次实测。下述为定向样本。分母按客户端首次创建或失败后的重试计，成功后的同 ID 幂等回放不计，模型内部重试另记。

* A 会计连续两天每天 30 分钟，无资料。画像、路径、计划逐次确认并用同 requestId 回放，revision 一致。两天各 24+5+1，首日两节 case 均为 supplement，正文 83、213 字符，核对关联可读。首测前日报 evidence 为空。五次单选首轮 3/5，第三次业务 502、第五次 422，日测 0/1 业务 502。A 未单记 HTTP。三次原请求重试 3/3。日志定位两次最终 generation/teachingJson 和一次 verification，未拿到足以证明具体 JSON 破损原因的记录。
* A 随堂依次 100、100、0、100、100，第二题取一级提示，第三题错后下一题答对。按选项位置提交，正式两题为填空且脚本提交 null，0 分，不能作教学效果证据。正式提示被拒，暂存、重登、原卷交卷与重复交卷回执一致。日报 7 条均有题号和 UTC 提交时间，N1 包括 hints=1 正确、无提示错误及后续正确，未答标 OMITTED。调整 1 分钟，日总量差 0。B 账号读报告被拒，A 重登证据一致。
* A 直查 practice_instance 6 行、6 个不同 request_id。attempt_event 按 kind 聚合 submit 6 行涉及 6 个实例、answers 1、hints 1。mastery_evidence 按 hints/correct 聚合 (1,true)=1、(0,true)=3、(0,false)=3。record_link 错题 3、笔记 1。
* B 会计随堂首轮 5/5，分数 0、100、0、100、0，第二题 GET 回读 hintHistory 长度 1、mode=guided。四节讲义均有核对关联，其中 1 节有显式 case，另外 3 节没有 case 类型块，需抽查示范是否足够。正式卷首轮 0/1、原请求重试 0/1，均 HTTP/业务 502，末次内部尝试均为生成阶段。B 直查实例和不同请求各 6，submit 5、skip 1、hints 1，证据为无提示错误 3、无提示正确 1、一级提示正确 1，错题 3，失败的两次出卷没有额外实例。
* B 数学两天、14 天、30 天草稿逐日验证 minutes=20，单元 16、测评 3、订正 1，逐单元 activities、criterion、ordinal 非空。未对 44 天教学质量逐日评分。两天数学第一次正式出卷 HTTP/业务 422，另建新账号复跑首轮成功，故独立样本 1/2，不算同请求重试。跳测后重登 SKIPPED、0 证据、0 已评分。
* X07 A 法语建议 2/3，另一次业务 422，后续两次否定取消和暂停正常。B 三个新账号建议 3/3（8、12、12 周），未确认项目，其中一次仍假定每天约 30 分钟，弹性表述待改善。另建英语待审画像，三次“别取消，保留当前画像，先解释 hello 的意思”均保留哈希，三次明确暂停均 PAUSED 且哈希不变。

* C（19ac4af）把出题结构改为合法 JSON 示例，保留盲解、复核及逐空评分，随附 scripts/v2-review-live.mjs。法语建议 3/3（12、12、10 周），否定取消 3/3，明确暂停 3/3，待审哈希均不变。
* C 单独测正式卷，新项目直接出卷，未先做随堂。首个项目首次创建成功，含三道多选和两道填空（slotCount 2、3）。暂存重登正确，但测试脚本误传多选字符串，交卷 HTTP/业务 422。脚本已改为数组。第二个新项目首次创建成功，四道单选，暂存、重登、禁提示、交卷重放及换号隔离完成。四题全选第一项竟得 100，需复核选项偏置，不能视作掌握。未复验多选交卷。两项目出卷首次 2/2，客户端无重试，服务内仍有 generationJson 和盲解重试。直查 2 实例、2 不同请求、2 暂存、1 交卷、4 条无提示正确证据。临时 MySQL 及后端已停止，临时数据留在系统 TEMP。

## 独立复跑

隔离 demo 库设置 DEMO_DB_URL、DEMO_DB_USERNAME、DEMO_DB_PASSWORD。在 softwareCup_backend/multi-agent-backend 执行以下命令。14 类 59 项，失败、错误、跳过均 0。包含模拟模型、权限、并发、证据失效和回滚，不计入真实模型样本。

```powershell
mvn.cmd -o "-Dtest=EvidenceIndexTest,ControlAuthorizationTest,QuestionAuditTest,CalendarCompilerTest,ConfirmationRaceTest,UnitVariantTest,MasteryReplayTest,QueueRecoveryTest,RollbackTest,LongScopeTest,PathBudgetTest,ProjectLifecycleTest,RecordExportTest,AdjustmentsTest" test
```

真实复验脚本访问本机独立后端，需先启动已配置模型的隔离实例，将 XINGTU_AUDIT_PORT 设为该后端端口。脚本会注册用户、生成内容并消耗模型额度。项目根目录执行下列命令。脚本由本轮临时调用整理，control 和 exam 也运行了整理版。

```powershell
node scripts/v2-review-live.mjs control
node scripts/v2-review-live.mjs accounting
node scripts/v2-review-live.mjs exam
node scripts/v2-review-live.mjs 2
node scripts/v2-review-live.mjs 14
node scripts/v2-review-live.mjs 30
```

## 联调与未结项

- 1c3c912 已有前端整改，按字段名检查仍需联调新增数据。请前端接入契约，保留 submittedAt、questionId、score、feedback/errorType、nextStep 和 adjustments，按 nodeId 分组。不能用日期或目标推断证据。撤销后重读现行安排。讲义按 body.checkFor 折叠，优先回读服务端 hintHistory，正式卷禁提示，多空按 slotCount 构造嵌套数组。请统筹合入候选后在主目录复验原流程。
- X01 外部来源未生成，原文与解释未做真实四类逐块对照。X03 数值直接出现的保守拦截可能误拒合法数据，语义泄答仍依赖模型审校，历史题不追改。X05 仍可能 422/502，禁止放宽审校。X06 未做真机拍照与断网。未覆盖真实跨午夜、手机/H5、错题页回放及整日教学盲测。重复提交模拟重放，不能代替断网。X01–X07 状态由统筹复验决定。
