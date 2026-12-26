# 测试与评测

自动化测试使用独立数据库和合成用户数据。确定性回归覆盖运行状态、账号归属、草稿确认、引用结构及供应商错误；真实模型评测单独显式启用。

数据集位于 `evals/datasets`，夹具位于 `evals/fixtures`。检查数据集结构：

```shell
node evals/runners/validate-datasets.mjs
```

真实模型评测前配置隔离的 `DEMO_DB_URL`、数据库账号和模型服务。以下命令运行固定的 40 题保留集，便于随后制作人工复核包。

```powershell
./scripts/run-agent-evals.ps1 -Dataset evals/datasets/m6-qa-holdout-v1.jsonl `
  -Variants bm25_with_verifier -MaxCalls 160 -MaxUsd 0.35 -Report evals/reports/qa-run.json
```

分别统计可回答、缺证和冲突样本的正确性、引用支持、拒答、耗时和调用量。模型价格使用运行参数记录，费用以服务提供方结算为准。运行生成的原始报告不随源码分发。

创建本地 `output` 目录后，生成独立复核包。评审填写其中的 `independentReview`，用完成的文件重新计算结果。

```shell
node evals/runners/prepare-course-review.mjs output/review.json evals/reports/qa-run.json
node evals/runners/summarize-course-eval.mjs evals/reports/qa-run.json output/review.json
```

结构检查和替身测试不代表真实模型的回答质量。

## 分层验证与复跑

| 层次 | 覆盖与入口 |
| --- | --- |
| 执行器与协议 | 在后端目录运行 `mvn test '-Dtest=AgentExecutorTest,CourseQuestionAgentTest,DeepSeekModelGatewayTest'`，使用替身覆盖白名单、工具响应关联、模型失败和取消。 |
| 持久运行与规划 | 在独立演示库运行 `mvn test '-Dtest=AgentRunStoreTest,NativePlanningIntegrationTest' '-Dspring.profiles.active=demo'`，覆盖租约接管、SSE 续读、各类草稿、并发确认及旧稿冲突。 |
| 接口和发布 | GitHub Actions 的 `backend-tests` 作业使用隔离 MySQL，并调用引擎切换验证。`clean-compose` 从空库验证 H5 同源代理和后端。独立源码安装、出站检查和平台范围见[发布检查](release-checklist.md)。 |
| 真实协议冒烟 | 在提供授权测试配置后，于后端目录单独启用 `DeepSeekProtocolLiveTest`、`CourseQuestionAgentLiveTest` 或 `VerifiedCourseQaLiveTest`。环境开关依次为 `AGENT_DEEPSEEK_PROTOCOL_LIVE=1`、`AGENT_M1_LIVE=1`、`AGENT_M2_LIVE=1`。常规回归保持这些开关关闭。 |

课程答疑对照可使用同一个固定的 40 题保留集。运行前准备隔离数据库和本轮评测预算，报告使用新的文件名。

```powershell
./scripts/run-agent-evals.ps1 -Dataset evals/datasets/m6-qa-holdout-v1.jsonl `
  -Variants 'direct,keyword_without_verifier,bm25_without_verifier,bm25_with_verifier,bm25_with_verifier_and_rewrite' `
  -MaxCalls 460 -MaxUsd 0.90 -Report evals/reports/qa-comparison-rerun.json
node evals/runners/summarize-course-eval.mjs evals/reports/qa-comparison-rerun.json
```

固定的 30 题重复测量可使用 `-Selection evals/datasets/m6-qa-repeat-v1.txt`。复核工具对初版 40 题的声明标注绑定原始报告摘要，使用原始报告 `m6-qa-holdout-v1.json` 复核初版答复。修订版结果使用自己的报告和复核记录。

## 历史评测基线

下列结果对应当时的样本和环境。发布新版本时在相同口径下重跑，并记录版本和配置。

| 验证 | 观察结果与适用范围 |
| --- | --- |
| 真实 DeepSeek 协议 | 普通多轮、结构化 JSON 和思考模式流式双工具往返通过。一个工具失败后模型仍能完成续轮。HTTP 401、429、超时和取消通过本机替身验证。 |
| 初版 40 题答疑 | 27/28 道可回答题命中预设要点及引用，8/8 道缺证题与 4/4 道冲突题均未发布答案。逐条检查的 63 条声明中，61 条证据完整、2 条需补引用。该标注由 Codex 完成，独立人工复核待补。同批 78 次请求，评测入口至结果的 p95 为 2.893 秒，费用估算 0.021238 美元。原始报告为 `m6-qa-holdout-v1.json`。 |
| 五方案对照 | 同批 40 题、306 次调用。原问 BM25 无核验组命中 28/28 道可回答题，4 道冲突题均发布了答复。旧独立核验策略仍发布了 2 道冲突题，随后增加明确的证据状态与发布条件。 |
| 冲突策略修订后 | `deepseek-flash` 的原问 BM25 与独立核验链路命中 28/28 道可回答题的要点及预期引用，8/8 道缺证题未发布，4/4 道冲突题明确返回冲突。6 道新增合成冲突题全部返回冲突且引用为空。40 题使用 67 次请求，p95 为 1.918 秒，估算 0.019342 美元。 |
| 查询改写 | 10 道开发题中，可回答题 6/6、缺证题 4/4，两种策略持平。增加改写后，请求从 12 次变为 22 次，平均耗时从 1.005 秒变为 1.633 秒。当轮保留原问检索。 |
| 确定性场景 | 20 条路由、20 条规划、20 条权限与候选校验、15 条恢复保留用例达到预期。规划覆盖时限、周末上限和确认前零正式写入。恢复覆盖重启、续读、取消及幂等确认。部分场景使用替身。 |

答疑时延从评测入口算至结果返回；浏览器、排队及 SSE 首阶段另测。题目主要来自原创计算机网络课程。可回答命中、引用可定位和逐条证据支持分别计量。本地生成的原始报告保存在 `evals/reports`，其中修订结果文件为 `m6-qa-holdout-conflict-policy-v3.json`，原始对照为 `m6-qa-holdout-comparison-v1.json`。评测集与验证脚本随源码保留。[数据集说明](../evals/datasets/README.md)
