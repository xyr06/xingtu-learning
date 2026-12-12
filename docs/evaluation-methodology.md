# 测试与评测

自动化测试使用独立数据库和合成用户数据。确定性回归覆盖运行状态、账号归属、草稿确认、引用结构及供应商错误；真实模型评测单独显式启用。

数据集位于 `evals/datasets`，夹具位于 `evals/fixtures`。检查数据集结构：

```shell
node evals/runners/validate-datasets.mjs
```

真实模型评测前配置隔离的 `DEMO_DB_URL`、数据库账号和模型服务。运行：

```powershell
./scripts/run-agent-evals.ps1 -Report evals/reports/qa-run.json
```

分别统计可回答、缺证和冲突样本的正确性、引用支持、拒答、耗时和调用量。模型价格使用运行参数记录，费用以服务提供方结算为准。运行生成的原始报告不随源码分发。

对生成的报告制作独立复核包：

```shell
node evals/runners/prepare-course-review.mjs output/review.json evals/reports/qa-run.json
node evals/runners/summarize-course-eval.mjs evals/reports/qa-run.json output/review-completed.json
```

结构检查和替身测试不代表真实模型的回答质量。
