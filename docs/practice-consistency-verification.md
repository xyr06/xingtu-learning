# 练习提交 / 错题导入 一致性：复现与回归记录

日期：2026-12-04　｜　范围：题库-练习-评分-错题后端（`QuestionPlatformServiceImpl`、`QuestionPlatformController`、`DatabaseSchemaInitializer`、`init.sql`）
未触碰：原生 Agent 编排、规划与持久运行内核；未操作生产数据库；未上传代码；未生成发布候选包。

## 1. 测试环境（隔离，不连生产）

| 项 | 值 |
|---|---|
| 数据库 | 本机 MySQL 9.4，`127.0.0.1:3308`，独立 schema `software_cup_isolated` |
| 生产库 | 未连接。`.env` 中的 RDS 地址全程未被任何测试或命令使用（本次未加载 Spring Boot 配置） |
| 建表 | 由被测代码自己的 `DatabaseSchemaInitializer` 在该隔离库上建表（与线上启动路径一致） |
| 模型判分 | 动态代理替身，只统计调用次数与模拟失败，**零付费调用** |
| 事务 | 真实 `@Transactional` 代理 + `DataSourceTransactionManager`，非 mock |

命令：

```bash
cd softwareCup_backend/multi-agent-backend
mvn -B test -Dtest=QuestionPlatformPracticeConsistencyIntegrationTest
```

数据库不可达时整类自动跳过（`assumeTrue`），不影响其他单元测试。
可用 `-Dpractice.test.db.url/-Dpractice.test.db.user/-Dpractice.test.db.password` 指向别的隔离库。

## 2. 复现结果（改造前实测，问题 1 与 2 均真实存在）

| # | 现象 | 实测证据 |
|---|---|---|
| 1 | 重复导入生成重复错题 | `mistake_record` 完全没有来源字段（`source_answer_id` 查询直接 `BadSqlGrammar`），无法去重；在隔离库按旧 SQL 原样回放两次导入：**同一答题记录产生 2 条错题**，`imported_to_mistake` 仍为 1 |
| 2 | 先插入错题再置标记 | 代码顺序为 `INSERT mistake_record` → `UPDATE practice_answer SET imported_to_mistake=1`，两条语句不在同一事务语义下受控，插入后失败会留下「已导入但无错题」 |
| 3 | 查询不判断导入标记 | 导入流程从不读取 `imported_to_mistake`，重复请求无条件走插入 |
| 4 | 重复提交重复判分 | `repeatedSubmitReturnsFrozenResultWithoutScoringAgain` 改造前失败：`重复提交不能重复调用模型判分 expected: <1> but was: <2>` |
| 5 | 重交可改写既有成绩 | `resubmittingAfterSuccessCannotRewriteTheFrozenScore` 改造前失败：`已提交测验不能因重交而改写成绩 expected: <0> but was: <1>`（100 分被改成 0 分） |
| 6 | 并发提交死锁/互相覆盖 | `concurrentSubmitKeepsSingleConsistentResult` 改造前失败：`CannotAcquireLockException ... INSERT INTO practice_answer`（两个 `ON DUPLICATE KEY UPDATE` 并发写同一行） |
| 7 | 模型失败被当作正常得分 | `subjectiveModelFailureIsNotSavedAsAScore` 改造前：异常直接冒泡（`IllegalStateException`）而非可重试的业务错误；`heuristicFallbackOfAFailedModelCallIsNotTreatedAsANormalScore` 改造前：**不抛异常**，模型降级分被当正常成绩保存 |
| 8 | 非法题目 ID 被静默忽略 | `submitRejectsUnknownQuestionsAndReportsMissingSession` 改造前：`Expected BusinessException to be thrown, but nothing was thrown` |
| 9 | 越权/不存在无明确错误 | `anotherAccountCannotImportSomeoneElsesAnswer` 改造前：`expected BusinessException but was EmptyResultDataAccessException`（打印内部异常，5xx「系统错误」） |

现有产品行为核实（未改变既定行为）：前端 `practice.vue` 在 `status === 'submitted'` 时直接跳转结果页，
`practice-list.vue` 也把已提交测验路由到结果页，**产品里没有「同一测验重答」入口**；
重做一套题是 `POST /practice` 新建测验。因此「首提交固定结果」与现有产品口径一致，不是行为变更。

## 3. 修复内容

### 3.1 错题导入幂等（任务一）

- 结构（仅增量）：`mistake_record` 新增 `source_type`、`source_answer_id`，唯一键
  `uk_mistake_user_source_answer (user_id, source_answer_id)`；`practice_answer` 新增 `judge_source`。
  历史错题 `source_answer_id` 保持 `NULL`（唯一键允许多个 NULL），不清空、不伪造关联。
- `importPracticeAnswerToMistake`：
  1. 读取答题记录仍按 `user_id` 过滤（权限校验保留）；
  2. 先查 `(user_id, source_answer_id)` 是否已有错题，有则**不再插入**，返回同一个 `mistakeId` 且 `alreadyImported=true`；
  3. 无则 `INSERT ... ON DUPLICATE KEY UPDATE mistaken_id = mistake_id` 插入，靠唯一键让并发请求退化为无操作；
  4. 插入成功后用**加锁读**取回 `mistakeId`（并发时另一请求刚提交的行在快照读下不可见）；
  5. 最后 `UPDATE practice_answer SET imported_to_mistake = 1 WHERE answer_id=? AND user_id=?`（补充了 `user_id` 条件）。
  整个方法保留 `@Transactional`：插入失败不会留下「已导入但没有错题」的状态；
  取不到错题 ID 时主动抛错触发回滚。
- 答题记录不存在/非本人：统一 `404 答题记录不存在或无权访问`，不泄露他人记录是否存在。
- 控制器：首次导入返回「已导入错题」，重复导入返回「该题已在错题本中」。

### 3.2 练习提交一致性（任务二）

`submitPractice` 改为「抢占 → 判分（不持锁）→ 一个短事务落库」：

1. 读取测验（不存在/非本人 → `404 测验不存在或无权访问`，不再抛 `EmptyResultDataAccessException`）；
2. `status == submitted` → 直接返回既有成绩（`resultReused=true`），**不判分、不覆盖**；
3. 校验：`answers` 里出现非本次测验题目 ID → `400`；无题目 → `400`；缺答案按未作答 0 分（不调模型）；
4. 一次条件更新抢占提交权：`... SET status='judging' WHERE session_id=? AND user_id=? AND (status NOT IN ('submitted','judging') OR (status='judging' AND update_time < NOW()-INTERVAL 120 SECOND))`
   —— 原子、自动提交、立即对并发可见；**模型调用期间不持有任何数据库锁**；120 秒超时允许异常退出后接管；
5. 逐题判分；判分结果缺少分数、或 provider 为 `*-fallback`（模型调用失败后的本地粗评）→ 视为系统失败：
   回退提交状态、不落任何成绩、抛「主观题自动评分服务暂时不可用，本次提交未保存，请稍后重试」（可安全重试）；
6. 落库在一个事务内：`INSERT ... ON DUPLICATE KEY UPDATE` 写逐条答题 + `UPDATE ... SET status='submitted', total_score=? WHERE ... AND status='judging'`；
   若最终更新影响 0 行（被别的请求接管）→ 回滚本事务，返回既有结果或明确冲突；
7. 并发请求等不到结果时返回 `50010`「本次测验正在判分中，请稍后进入测验记录查看结果」。
8. `deletePractice` 拒绝删除正在判分的测验。

`practice_answer.judge_source` 记录判分来源：`rule`（客观题/未作答）、`model`、`mock`（未配置模型密钥时的确定性判分）。

### 3.3 说明

- 提交方法不再使用方法级 `@Transactional`（否则会在模型调用期间占用连接与行锁），
  改为 `@Autowired(required=false)` 注入 `PlatformTransactionManager` 生成 `TransactionTemplate`，
  只在「落库」这一段开短事务；未注入时（纯单元测试）退化为直接写入。
- 现有前端请求/响应字段全部保留，仅新增字段，详见 `docs/practice-api-changes-for-workbuddy.md`。

## 4. 回归结果（真实数据库，14/14 通过）

| 用例 | 覆盖 | 结果 |
|---|---|---|
| `duplicateImportOfSameAnswerCreatesSingleMistake` | 顺序重复导入同一答案 | 通过 |
| `concurrentImportOfSameAnswerCreatesSingleMistake` | 8 并发导入同一答案，只有一条错题、同一个 `mistakeId` | 通过 |
| `failedMistakeInsertRollsBackAndCanBeRetried` | 用数据库触发器强制插入失败 → 无比标记残留、无错题；移除故障后重试成功 | 通过 |
| `schemaUpgradeIsIncrementalAndKeepsLegacyMistakes` | 模拟改造前的库（无来源列/唯一键）→ 重跑初始化：历史错题不丢、不伪造关联、列与唯一键补齐 | 通过 |
| `anotherAccountCannotImportSomeoneElsesAnswer` | 他人账号导入/读取/删除均被拒且不改数据 | 通过 |
| `repeatedSubmitReturnsFrozenResultWithoutScoringAgain` | 顺序重复提交：成绩与答题记录 ID 不变，模型只调 1 次 | 通过 |
| `resubmittingAfterSuccessCannotRewriteTheFrozenScore` | 已提交后用不同答案再提交：成绩与答案不被改写 | 通过 |
| `concurrentSubmitKeepsSingleConsistentResult` | 两请求并发提交（不同答案、判分耗时 400ms）：无死锁、得分与总分一致、模型只调 1 次 | 通过 |
| `subjectiveModelFailureIsNotSavedAsAScore` | 模型抛异常：不落任何成绩、状态可重试；恢复后重试保存真实分数（模型共调 2 次） | 通过 |
| `heuristicFallbackOfAFailedModelCallIsNotTreatedAsANormalScore` | 模型返回 `deepseek-r1-fallback` 降级结果：拒绝保存 | 通过 |
| `localDeterministicJudgingIsStillAcceptedAsANormalScore` | 未配置密钥时的 `mock` 确定性判分仍视为正常成绩（不误伤本地/演示环境） | 通过 |
| `submitRejectsUnknownQuestionsAndReportsMissingSession` | 非法题目 ID（400）、测验不存在（404）、越权（404）且不留数据 | 通过 |
| `missingAnswersScoreZeroWithoutCallingTheModel` | 缺答案按 0 分，不调用模型 | 通过 |
| `createSubmitAndImportFlowStillWorksEndToEnd` | 原链路：创建测验 → 提交判分 → 导入错题 → 重复导入仍一条 | 通过 |

回归后隔离库无残留数据、无残留触发器。

## 5. 既有单元测试

`QuestionPlatformServiceImpl*Test`、`QuestionSetExporterTest`、`JwtUtilTest` 共 22 项通过（2 项按自身条件跳过）。
说明：本机沙箱不允许 Mockito 的自附加 agent，改为临时启用 `mock-maker-subclass` 跑通后已删除该临时文件，仓库不受影响。

## 6. 仍未处理 / 需要知晓

1. **历史遗留脏数据不回填**：改造前因「先插入后置标记」中断而产生的「有错题但标记为 0」或「标记为 1 但无关联错题」记录保持原样。
   前者再次导入会新增一条关联错题（无法可靠判定是否同一题），后者不会重复插入；两条路径都不会伪造关联。需要人工治理时，可按 `source_answer_id IS NULL` 定位历史数据。
2. **`judging` 中间态**：前端列表若出现该状态建议显示「判分中」；最长 120 秒后允许新提交接管。
3. 判分超时（>120 秒）与另一次提交接管重叠时，双方可能各拿到一个可重试的业务错误，但不会产生不一致数据。
4. 并发提交时被拒绝的一方拿到的是 `50010` 业务错误而非 2xx，属于明确策略，前端按说明提示即可。
5. 未做跨进程压测（真实部署下多实例并发仍由同一套数据库唯一键与条件更新保证一致性，逻辑上不依赖单 JVM 内存锁）。
