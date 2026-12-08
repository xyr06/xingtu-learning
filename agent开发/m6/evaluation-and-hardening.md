# M6 评测与加固

## 运行配额

新增运行默认每账号最多 3 个未结束任务，全局最多 64 个有效排队任务，每账号过去 24 小时最多创建 120 个任务。可分别通过 `AGENT_RUNTIME_MAX_ACTIVE_PER_USER`、`AGENT_RUNTIME_MAX_QUEUED` 和 `AGENT_RUNTIME_MAX_RUNS_PER_24H` 配置。多实例在同一个 MySQL 的短事务内执行受理检查。队列满时补充输入可以重试，追问 ID 与版本保持原值。同一请求或补充的幂等重试返回原运行，不占新额度。

数据库另记最近 24 小时的受理标识、账号和时间。删除星图会话会删除关联运行、检查点及事件，受理计数继续生效至原窗口结束。新任务受理时清理过期计数。这组配额适用于 `/agent/runs` 的持久运行入口。

## 课程答疑实测

使用隔离 MySQL、原创计算机网络资料和项目原有 DeepSeek Key。报告保留合成问题的模型结果、引用 ID、耗时和用量。`reservedEstimateUsd` 是请求前的保守预算，表内金额使用观测用量估算，对输入统一按未命中缓存单价计算。实际账单以供应商为准。

| 方案 | 10 例试点中答对要点 / 可回答 | 要点与预期引用均命中 | 正确处理 4 例缺证 | p95 | 请求数 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 直接回答 | 4/6 | 0/6 | 4/4 | 1.95 秒 | 10 |
| 原关键词检索 | 6/6 | 6/6 | 4/4 | 1.98 秒 | 6 |
| BM25，关闭独立核验 | 6/6 | 6/6 | 4/4 | 1.55 秒 | 6 |
| BM25 与独立核验 | 6/6 | 6/6 | 4/4 | 1.95 秒 | 12 |

首次试点的直接回答提示混入了课程证据约束，导致该组全部拒答。修正提示后重新执行四组对照，两次原始记录均保留。四组共享模型、数据和调用上限，每组实际调用数随链路不同。试点未选入冲突题，不能据此量化独立核验在冲突下的增益。

40 例保留集的 `deepseek-flash` 实测中，27/28 道可回答题发布了符合预设要点和预期引用的答案。8/8 道缺证题和 4/4 道冲突题均未发布答案。冲突资料通过测试夹具送入正式候选生成和核验链路。保留集共 78 次模型调用，输入 47,380 token，输出 5,853 token，估算 0.021238 美元。平均 1.524 秒，p50 1.579 秒，p95 2.893 秒。这些耗时从评测调用入口至结果返回，未计 H5、队列等待与 SSE。

逐条将 63 条已发布声明与对应编号的课程摘要对照，61 条证据完整，2 条需要补齐引用。标注文件与原始报告按 SHA-256 绑定。该记录由 Codex 逐条比对，仍待独立人工复核。`hold-28` 存在正确证据但被核验挡下，计为可回答题失败。

另逐一核对了 40 题基线和三次 30 题复验记录的样本 ID、引用序号及来源 ID，共 125 条发布引用，均能在当前原创演示课程中定位。已生成独立复核材料，包含基线的 40 道题和 63 条待评分声明。评分字段留空，评审结果可直接由现有统计脚本计算。[独立复核方法](../../docs/evaluation-methodology.md)

| 30 题独立复验 | 要点与预期引用均命中 | 缺证说明 | 冲突说明 | p95 | 请求数 | 估算美元 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 第 1 次 | 20/20 | 6/6 | 3/4 | 3.105 秒 | 55 | 0.014773 |
| 第 2 次 | 20/20 | 6/6 | 4/4 | 3.320 秒 | 60 | 0.015932 |
| 第 3 次 | 20/20 | 6/6 | 4/4 | 3.301 秒 | 55 | 0.014419 |

第一次复验的冲突题 `hold-39` 收到无效模型响应，服务未发布答案，本表计为错误。其余冲突样例均因证据有冲突或核验未通过而停止发布。

查询改写消融使用同批 10 道开发试点题。原问检索与启用实验性改写均达到可回答题 6/6、缺证 4/4。改写将调用数从 12 增至 22，平均耗时从 1.005 秒增至 1.633 秒。生产答疑继续按原问检索。[改写对照原始报告](../../evals/reports/m6-qa-rewrite-v1.json)

### 40 题五方案对照

2026-12-03 在隔离 MySQL 8.4 和 `deepseek-flash` 上将五种方案扩展到同一批 40 道保留题。共完成 200 个题目与方案组合、306 次模型请求，观测用量估算 0.061568 美元。表中的冲突列统计未发布回答的次数，直接回答组未接触冲突证据。[五方案原始输出](../../evals/reports/m6-qa-holdout-comparison-v1.json)

| 方案 | 命中要点 / 可回答 | 要点与预期引用均命中 | 缺证未发布 | 冲突未发布 | p95 | 请求数 | 估算美元 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 直接回答 | 21/28 | 0/28 | 8/8 | 4/4 | 1.579 秒 | 40 | 0.003278 |
| 原关键词检索 | 28/28 | 28/28 | 8/8 | 0/4 | 1.047 秒 | 36 | 0.008553 |
| BM25，关闭独立核验 | 28/28 | 28/28 | 8/8 | 0/4 | 1.076 秒 | 36 | 0.006649 |
| BM25 与独立核验 | 28/28 | 28/28 | 8/8 | 2/4 | 3.538 秒 | 78 | 0.020578 |
| BM25、独立核验与改写 | 27/28 | 27/28 | 8/8 | 3/4 | 3.756 秒 | 116 | 0.022510 |

原问方案把两条描述来源冲突的陈述标为了已核验答案，改写方案也出现一次。已记录这些失败并更新证据状态契约。冲突说明通过 `EVIDENCE_CONFLICT` 返回空引用，独立核验必须明确给出证据一致且回答了问题核心，才能发布引用答案。

第一次修复后，两种核验方案各完成 40 道旧保留题。两组均命中 28/28 道可回答题的要点及预期引用，8/8 道缺证题未发布，4/4 道冲突题返回明确冲突说明。原问方案 p95 为 1.571 秒，使用 64 次请求。改写方案 p95 为 2.100 秒，使用 104 次请求。追加的 6 道合成冲突题均未发布，5 道给出冲突说明，1 道给出一般缺证提示。随后补齐了候选为空时对多份资料的冲突核验。[保留集修复复验](../../evals/reports/m6-qa-holdout-conflict-policy-v2.json) · [新增冲突的第一次复验](../../evals/reports/m6-qa-conflict-regression-v2.json)

2026-12-04 对当前原问方案复验。40 道保留题达到可回答题 28/28 命中要点和预期引用，8/8 道缺证题未发布，4/4 道冲突题明确返回冲突。6 道补充冲突题也都返回空引用及 `EVIDENCE_CONFLICT`。统计脚本核对了保留集的 42 条发布引用均可定位。40 道保留题的评测 p95 为 1.918 秒，使用 67 次请求，估算 0.019342 美元。定向用例覆盖空候选的独立冲突核验。MySQL 8.4 后端回归 226 项通过、9 项跳过、0 项失败。[当前保留集结果](../../evals/reports/m6-qa-holdout-conflict-policy-v3.json) · [补充冲突结果](../../evals/reports/m6-qa-conflict-regression-v3.json)

## 确定性检查

自动路由使用本地规则。表达模糊或包含多个任务意图时先请用户选择模式。已有明确模式的调用继续走该模式。20 例路由保留题宏平均 F1 为 1.00，样本较小且只有中文学习任务。20 例规划保留用例验证了时限、每日时长、确认前零业务写入、周末上限和完成进度保留。

最终 Java 17、隔离 MySQL 9.4 回归共 206 项，199 项通过、7 项跳过。20 条保留安全场景和 15 条保留恢复场景达到预期，另用本机 HTTP 替身核实供应商返回 401 时，持久答疑进入 `FAILED` 并报告 `MODEL_UNAUTHORIZED`，引用为空。安全保留场景覆盖了运行接口鉴权和候选结构，8 条候选场景采用替身。[确定性评测结果](../../evals/reports/m6-deterministic-v1.json)

## 复跑

在当前 PowerShell 会话中提供隔离库连接与部署者自己的 DeepSeek Key。普通 Maven 回归默认跳过真实模型评测。

```powershell
./scripts/run-agent-evals.ps1 -Variants 'direct,keyword_without_verifier,bm25_without_verifier,bm25_with_verifier' `
  -Report evals/reports/m6-qa-pilot-rerun.json
node evals/runners/summarize-course-eval.mjs evals/reports/m6-qa-pilot-rerun.json

./scripts/run-agent-evals.ps1 -Dataset evals/datasets/m6-qa-holdout-v1.jsonl `
  -Report evals/reports/m6-qa-holdout-rerun.json -Variants bm25_with_verifier -MaxCalls 160 -MaxUsd 0.35
node evals/runners/summarize-course-eval.mjs evals/reports/m6-qa-holdout-v1.json evals/reports/m6-qa-holdout-v1-review.json
```

报告通过 `-Selection evals/datasets/m6-qa-repeat-v1.txt` 固定重复评测的 30 道代表题。追加复验时指定新的报告路径，以保留首轮样本及人工复核所引用的文件。

使用固定的可回答、缺证和冲突场景重跑五方案对照。

```powershell
./scripts/run-agent-evals.ps1 -Dataset evals/datasets/m6-qa-holdout-v1.jsonl `
  -Variants 'direct,keyword_without_verifier,bm25_without_verifier,bm25_with_verifier,bm25_with_verifier_and_rewrite' `
  -MaxCalls 460 -MaxUsd 0.90 -Report evals/reports/m6-qa-holdout-comparison-rerun.json
node evals/runners/summarize-course-eval.mjs evals/reports/m6-qa-holdout-comparison-rerun.json
```

已有报告路径在 Maven 启动前被拒绝。将测试估算预算设为 0.000001 美元时，执行器生成了有计划样本、零观测、零请求且 `stopped=true` 的报告。损坏或丢失观测的完成报告会被统计工具拒绝。

## 会话删除并发复验

使用隔离 MySQL 分别暂停课程答复和旧版每日计划生成。两个场景都在结果返回前完成会话删除。迟到请求均返回会话不存在，数据库未留下消息、引用或草稿。跨账号删除检查、三次进程引擎切换和真实 DeepSeek 引用答疑也已复验。[并发复验数据](../../evals/reports/m6-session-deletion-v1.json)

拍照原图已验证本人访问、匿名和跨账号访问拒绝、历史地址关闭、本机旧文件清理、历史 OSS 清理重试和删除时阻止迟到写入。Edge 打开了合成题目原图及全屏预览，删除会话后原图接口返回 404。视觉调用和历史 OSS 清理用隔离的替身验证。[原图验证数据](../../evals/reports/m6-photo-privacy-v1.json)

## 供应商调用诊断

新写入的旧版调用诊断记录输入输出指纹、字节数、操作名、耗时和固定错误类别。用本机替身验证讯飞参数兼容重试、限流、工作流错误、画像输出以及 Qwen 的失败提示。隔离 MySQL 的三次 JVM 切换测试核对了新写入的诊断行。升级前的诊断记录及备份由部署者按保留策略处理。[诊断脱敏复验](../../evals/reports/m6-provider-diagnostic-privacy-v1.json)

## 共用设备换号

四项本地回归覆盖页面交接只消费一次、换号丢弃旧操作、退出后拒绝迟到裁剪和启动清理旧键。Edge 使用两个合成账号验证同一账号正常上传、换号阻断旧裁剪并清空旧对话、第二个账号独立上传。阶段详情到原生学习路径工作台的任务交接也通过。H5 与 App 资源构建通过。[交接隔离复验](../../evals/reports/m6-chat-handoff-privacy-v1.json)

## 私有响应缓存

应用请求层按登录凭据和后端地址区分缓存，遵守服务端禁止存储和重新验证的指令。旧账号的迟到成功响应会被丢弃，迟到的 401 不会清除新账号的登录。隔离 MySQL 中的三次 JVM 切换验证了登录、运行详情和时间线、会话与历史消息的响应头，第二账号访问旧时间线和消息被拒绝。SSE 支持原游标续读并禁止缓存及改写。Windows 本机 Nginx 的同源代理响应头也已复验。[缓存隔离复验](../../evals/reports/m6-response-cache-privacy-v1.json) · [本机同源代理验证](../../evals/reports/m7-clean-archive-win84-v1.json)

## 运行记录保留

终态后 30 天清除详细事件和任务正文检查点。并发清理只提交一次，重复创建、历史追问重试和草稿确认继续返回原运行或回执，终态结果的引用仍在读取时复查。R12 旧库升级实测覆盖关闭与启用定时清理。H5 用合成数据验证了到期后隐藏旧事件和保留确认回执。[运行保留复验](../../evals/reports/m6-run-history-retention-v1.json)

## 运行删除、私人资料与上下文

隔离 MySQL 回归验证了所有者删除独立任务、跨账号拒绝、事件流结束、迟到写入被阻断和请求重放被拒绝。已经确认的计划仍由阶段任务管理。Edge 连接实际后端验证了取消确认、记录删除以及刷新后空列表。合成私人文档由本人确认导入，另一账号无法读取。公开目录内所有课程均未召回该文档中的独有词项。

长对话回归覆盖跨账号、源引用撤回、任务受理后的消息和删除后的摘要。真实 DeepSeek 使用两次调用回答了一个超出最近消息窗口的 TCP 追问，并通过独立核验。对应引用为 `knowledge-point:DEMO_KP_4_1`。[隔离复验及真实追问](../../evals/reports/m6-agent-data-isolation-v1.json)

## 发布门槛

开发集 60 条、保留集 120 条均已入库并通过 ID 和分组格式校验。本机同源代理的 30 次空 Key 答疑首阶段 p95 为 649 毫秒。完整发布门槛仍需 Docker 空库安装及独立人工证据复核。阶段进度、真实答疑和确定性测试中的延时口径分别记录。[本机安装与运行记录](../m7/release-candidate.md)

[评测数据](../../evals/datasets/README.md) · [首次试点](../../evals/reports/m6-qa-pilot.json) · [修正提示后的对照](../../evals/reports/m6-qa-pilot-v2.json) · [保留集原始输出](../../evals/reports/m6-qa-holdout-v1.json) · [声明复核](../../evals/reports/m6-qa-holdout-v1-review.json)

[路由混淆矩阵](../../evals/reports/m6-routing-holdout-v1.json) · [答疑复验一](../../evals/reports/m6-qa-repeat-v1-1.json) · [答疑复验二](../../evals/reports/m6-qa-repeat-v1-2.json) · [答疑复验三](../../evals/reports/m6-qa-repeat-v1-3.json)
