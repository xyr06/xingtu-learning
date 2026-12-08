# Agent 评测方法

用独立的 MySQL 和原创语料准备样本。开发与保留场景按主题分组。确定性测试覆盖状态、归属、草稿与引用结构。协议测试使用替身制造供应商错误。真实答疑运行使用明确启用的 DeepSeek 配置，并记录模型、预算、输出、耗时和用量。

以可回答样本、缺证样本和冲突样本分别统计。自动指标用题目要点与预期引用判断命中，另计未发布回答和无效响应。声明评审逐项比对对应的来源正文。直接回答组未提供课程资料，其冲突题空答案仅计为未发布，无法证明模型发现了冲突。[原始数据与复跑](../agent开发/m6/evaluation-and-hardening.md)

原始报告按题目和方案记录回复、耗时、调用和用量。新报告记录数据集、选择文件及课程种子文件的 SHA-256。统计脚本检查题目与方案矩阵的完整性，把预算中途停止的请求单列。评测命令只写入新的报告路径，未指定时自动生成名字。费用估算统一使用输入缓存未命中高峰价，每百万输入和输出 token 分别按 0.30 和 1.20 美元计算。项目脚本接受其他记账价格，实际费用由供应商结算。[DeepSeek 官方价格](https://api-docs.deepseek.com/quick_start/pricing/)

## 独立证据复核

使用冻结的答疑输出生成盲审包。盲审包给出题目、预期核对项、原答复、编号引用及原创知识点正文，并记录数据集、答疑报告和课程资料的 SHA-256。评审人应先独立打分，再查看已有自动或 Codex 标注。

```powershell
node evals/runners/prepare-course-review.mjs deliverables/m6-course-qa-independent-review.json
```

可在输出路径之后传入新的 40 题原始报告，生成该报告中 `bm25_with_verifier` 方案的评审包。合成冲突片段标记为评测夹具。统计时使用对应的原始报告及填好评分的评审包。

评审时填写 `independentReview.method`，逐题将 `caseJudgments` 中的值改为 `pass` 或 `fail`。可回答题须同时符合正确、相关和引用支持，缺证与冲突题按对应核对项检查。对已发布的每条声明，将 `labels` 中的值改为 `supported`、`partial` 或 `unsupported`。保留填写完成的副本，使用下面的命令计算结果。

```powershell
node evals/runners/summarize-course-eval.mjs evals/reports/m6-qa-holdout-v1.json deliverables/m6-course-qa-completed-review.json
```
