# Agent 状态与恢复

执行状态从 `QUEUED` 进入 `RUNNING`，可能等待用户补充信息或确认草稿。运行可以完成、失败、取消或过期。`clientRequestId` 对当前账号幂等。补充绑定追问 ID 和版本，确认绑定草稿 ID、草稿版本和基础业务版本。

Worker 通过 MySQL 领取租约，当前租约长度为 150 秒。租约过期后允许接管，旧租约持有者的状态与结果写入会被拒绝。任务存活窗口为 24 小时，单轮受理最多两次执行尝试。恢复可能重新发起模型调用并产生额外用量。正式业务确认和幂等回执在同一事务中写入。

## 持久运行接口

所有接口校验登录账号和运行归属。传入 `sessionId` 时，会话必须属于当前用户。聊天入口继续使用原有 `/chat` 接口。

| 接口 | 处理约定 |
| --- | --- |
| `GET /agent/capabilities` | 读取当前引擎、可受理模式和模型配置状态，并返回星图对话与资料模型各自的能力。模型状态反映当前进程的协议观测，答疑是否发布仍由当次证据核验决定。 |
| `POST /agent/runs` | 接收 `clientRequestId`、`message` 和可选任务参数，返回 HTTP 202。相同键和内容返回原运行，同一键对应不同内容时返回冲突。 |
| `GET /agent/runs`、`GET /agent/runs/{runId}` | 查询本人最近运行或详情。详情包含状态、版本、最后事件序号、下一步输入或结果。 |
| `POST /agent/runs/{runId}/input` | 传回 `questionId`、`expectedVersion` 和补充内容。相同的补充重试复用原受理结果。 |
| `POST /agent/runs/{runId}/confirm` | 传回 `draftId`、`draftVersion`、`baseVersion`。服务端锁定运行与关联业务记录。相同确认返回原回执，基础业务发生变化时拒绝旧草稿。 |
| `GET /agent/runs/{runId}/events`、`GET /agent/runs/{runId}/timeline` | SSE 按事件序号续读，支持 `Last-Event-ID` 或 `after`；时间线返回已记录的阶段和耗时。历史清理后时间线标记 `historyCleared`，SSE 对有效游标返回 HTTP 204。 |
| `POST /agent/runs/{runId}/cancel`、`DELETE /agent/runs/{runId}` | 停止或删除本人任务。删除使现有租约失效，短期保留创建请求指纹，防止迟到重试重新创建任务。 |

持久运行入口默认限制每账号 3 个未结束任务、全局 64 个有效排队任务、每账号每 24 小时 120 次创建。对应配置为 `AGENT_RUNTIME_MAX_ACTIVE_PER_USER`、`AGENT_RUNTIME_MAX_QUEUED` 和 `AGENT_RUNTIME_MAX_RUNS_PER_24H`。幂等重试复用原结果，受理检查由同库短事务执行。事件及检查点的保留和删除规则见[权限与数据边界](security-and-data-boundaries.md)。

## 恢复验收

隔离 MySQL 的双 JVM 验收中，第一进程创建待补充任务后停止，第二进程读取同一追问 ID 与版本。重复创建和补充均返回原运行，事件按旧游标继续，Worker 只执行一次。后续三次进程切换以 `native → legacy → native` 校验原生追问续办、确认回执及账号隔离。租约接管场景另由 `AgentRunStoreTest` 覆盖。[复跑方法](evaluation-methodology.md)
