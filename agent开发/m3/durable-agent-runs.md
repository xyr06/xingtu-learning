# M3 多轮状态与恢复

M3 先将 M2 的只读课程答疑接到新的持久化运行接口。缺少课程时，运行进入 `WAITING_INPUT`，该状态和追问 ID 保存在 MySQL。补充课程时，服务端核对拥有者、追问 ID 和预期版本，再让运行进入队列。

## 接口

所有请求使用现有的 `Token` 登录请求头。事件游标只传序号。

| 操作 | 约定 |
| --- | --- |
| `POST /agent/runs` | 提供 `clientRequestId`、`message`，可选 `sessionId`、`courseId`。返回 HTTP 202。相同请求键和内容返回原运行，改用同一键提交不同内容会冲突 |
| `GET /agent/runs/{runId}` | 返回运行状态、版本、最后事件序号、尝试数及终态结果。等待输入时返回 `nextAction.questionId` |
| `POST /agent/runs/{runId}/input` | 提供 `questionId`、`expectedVersion`、`courseId`。重复提交同一补充输入返回同一运行 |
| `GET /agent/runs/{runId}/events` | SSE 每条事件以序号为 `id`。用 `Last-Event-ID` 或 `after` 续读。终态事件清理后，合法游标的请求返回 HTTP 204 |
| `GET /agent/runs/{runId}/timeline` | 返回执行记录。到期后以 `historyCleared: true` 和空事件列表表示记录已清理 |
| `POST /agent/runs/{runId}/cancel` | 显式终止未完成运行。已终结运行返回原状态 |
| `DELETE /agent/runs/{runId}` | 所有者可删除任务、输入、结果、事件和检查点。删除后查询、确认和事件续读返回业务码 `404`。同一创建请求标识在 24 小时内重放返回业务码 `410` |

`courseId` 来自登录后的 `GET /chat/courses`。可选 `sessionId` 必须属于当前用户，同一个会话最多一个活动运行。删除会话时同步清除对应运行、检查点和事件。

## 存储与恢复

- 初始版本脚本 `agent/migrations/V001__durable_agent_runs.sql` 创建 `agent_run`、`agent_checkpoint`、`agent_event`。脚本可以重复执行，和现有业务数据库初始化分开。
- 数据库在短事务中写入状态、检查点和事件。worker 通过数据库租约抢占队列，随机租约令牌阻断旧 worker 写入。模型执行阶段使用独立事务记录进度。
- 运行存活窗口为 24 小时，等待补充输入期间可以重启。活动尝试的租约为 150 秒，单次答疑仍使用 M2 的 120 秒执行预算。若服务在运行中停止，租约过期后可以从持久化输入重做整个只读答疑，最多两次尝试。重新执行可能再次产生模型用量。
- 结果和终态一起写入，取消与成功由数据库状态和租约令牌决定。SSE 只重放阶段和终态，候选答案留在核验链路内。终态正文和证据可通过拥有者的运行查询读取。
- 终态后的默认保留期为 30 天。系统清除已到期的阶段事件和详细检查点后，任务仍可从最近任务中打开，返回终态结果及重试回执。[部署配置](../../docs/deployment.md#运行执行记录保留)

当前接入对象为课程答疑，运行由新接口访问。星图现有 M2 同步交互沿用原入口。画像槽位、草稿确认和可写业务提交在后续阶段接入这套运行机制。

## 验证方法

在隔离 MySQL 的 `demo` 配置下，从后端目录运行如下测试。Maven 测试关闭后台轮询，测试显式驱动 worker 并使用下游替身。

```powershell
mvn test '-Dtest=AgentRunStoreTest' '-Dspring.profiles.active=demo'
```

## 验收记录

隔离 MySQL 上的 M3 集成测试共 5 项，覆盖更换运行实例后的追问恢复、并发幂等创建、租约接管、取消阻断旧结果、SSE 续读、拥有者访问和会话删除。后端全量回归共 149 项，143 项通过、6 项跳过，后端可执行 JAR 打包通过。

2026 年 12 月 3 日，使用两个先后启动的 JVM 连接同一个隔离库。第一个进程创建待补充课程的运行后停止，第二个进程读回同一追问 ID 和版本。重复创建与重复补充输入均返回原运行。SSE 从事件 2 之后按序返回 3、4、5、6，worker 只执行一次。无资料样例返回说明，真实模型调用数为 0。
