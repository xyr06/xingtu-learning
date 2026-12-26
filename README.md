# 星图（Xingtu Learning）

[体验 v0.2.0-beta.1 预发布版](https://github.com/xyr06/xingtu-learning/releases/tag/v0.2.0-beta.1) · [最新正式版](https://github.com/xyr06/xingtu-learning/releases/latest) · [更新记录](CHANGELOG.md) · [版本规则](docs/release-checklist.md)

预发布版面向自部署测试，提供源码。建议使用单独的数据库和自制资料，试用前阅读更新记录中的已知限制。

[![Learning Agent checks](https://github.com/xyr06/xingtu-learning/actions/workflows/agent-ci.yml/badge.svg)](https://github.com/xyr06/xingtu-learning/actions/workflows/agent-ci.yml)
![Java](https://img.shields.io/badge/Java-17%20%7C%2021-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.x-brightgreen)
![Vue](https://img.shields.io/badge/uni--app-Vue%203-42b883)
![MySQL](https://img.shields.io/badge/MySQL-8.0%2B-blue)

面向高校专业课程的**多智能体个性化学习系统**，围绕「学习画像 → 学习路径规划 → 每日学习计划 → 可信课程问答 → 私有资料解析」构建完整学习闭环。前端基于 uni-app / Vue 3（支持 H5 与移动端打包），后端基于 Spring Boot、MyBatis-Plus 与 MySQL。

> **架构演进说明**：项目最初基于讯飞星辰工作流实现业务编排（保留完整适配与单测），后续重构演进为自研原生多智能体运行时（支持 OpenAI / DeepSeek 兼容接口、独立资料解析智能体、持久任务租约与状态恢复），并通过配置支持引擎切换及跨 JVM 回归验证。

---

## 界面预览

### 1. 多智能体个性化学习闭环（规划确认 → 路径时间轴 → 多单元每日计划）

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/images/01-starchat-planning.png" alt="星图对话与规划确认" width="240" /><br />
      <sub><b>星图对话 · 多轮采集与画像确认</b><br />动态追问缺失项 → 收敛画像待确认</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/images/02-learning-path.png" alt="学习路径时间轴" width="240" /><br />
      <sub><b>学习路径时间轴</b><br />阶段拆解与先修依赖/压缩提示</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/images/03-home-daily-plan.png" alt="首页多单元每日计划" width="240" /><br />
      <sub><b>首页 · 多单元每日学习计划</b><br />多课程并行与单日单元拆解</sub>
    </td>
  </tr>
</table>

### 2. 可信 RAG 与证据核验对比（课程资料依据 · 原文溯源 · 证据不足拒答 · 通用对话）

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/images/04-rag-grounded.png" alt="命中课程资料依据" width="195" /><br />
      <sub><b>命中课程资料依据</b><br />内联角标 + 4 条声明已核验</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/images/05-rag-citations.png" alt="展开引用原文详情" width="195" /><br />
      <sub><b>展开引用与原文溯源</b><br />章节、v1 版本号与原文定位</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/images/06-rag-abstain.png" alt="证据不足拒答" width="195" /><br />
      <sub><b>绑定资料 · 证据不足拒答</b><br />课外题标注「资料不足」防幻觉</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/images/07-rag-general-llm.png" alt="通用大模型回复" width="195" /><br />
      <sub><b>普通模式 · 通用大模型回复</b><br />无资料依据标签的通用解答</sub>
    </td>
  </tr>
</table>

---

## 系统架构

```mermaid
flowchart LR
    Client["学习端 (uni-app / Vue 3 / H5 / Android)"]
    Admin["管理接口 (/admin/*, 按开关启用)"]

    subgraph Backend["Spring Boot 后端 (/api & SSE)"]
        API["Controller 层\nChatController (SSE) / AgentRunController / Profile / Path / Library"]
        Router["意图路由与引擎选择\nAgentIntentRouter / AgentEngineSelection"]
        Native["原生多智能体引擎\nStarConversationAgent / NativeStudyPlanner\nAgentRunWorker (租约与恢复)"]
        Workflow["工作流引擎适配 (v1)\nXfyunWorkflowClient / BusinessWorkflowAgentClient"]
        RAG["检索与可信问答\nBm25CourseRetrieval / VerifiedCourseQa\nAnswerTrustService / QaCitationAccess"]
        Material["资料解析智能体\nMaterialParsingAgent / AgentMaterialExtractor"]
        Draft["草稿确认与一致性\n归属校验 + 版本校验 + 事务原子更新 + 幂等回执"]
    end

    subgraph Storage["数据与存储"]
        MySQL[("MySQL 8.0\n用户 / 画像 / 路径 / 计划 / 运行状态")]
        FileStore["本地存储 / 可选阿里云 OSS\n(私有原文资料经后端鉴权访问)"]
    end

    Client -->|"同源 /api & SSE"| API
    Admin -->|"AdminAuthorizationInterceptor"| API
    API --> Router
    Router --> Native
    Router -.->|"engine 切换"| Workflow
    Native --> RAG
    Native --> Material
    Native --> Draft
    Workflow --> Draft
    RAG --> MySQL
    Draft --> MySQL
    Material --> FileStore
```

---

## 核心技术亮点与代码导览

为便于快速审阅，以下列出核心设计对应的源码与测试入口：

| 模块 | 核心设计要点 | 关键源码 | 对应测试 |
| --- | --- | --- | --- |
| **多智能体编排与意图路由** | 结合会话上下文与意图路由分发画像采集、路径规划、每日计划与课程问答；支持自研原生 Agent 运行时与讯飞星辰工作流双引擎切换 | [AgentIntentRouter.java](backend/src/main/java/com/a3/multi_agent_backend/agent/run/AgentIntentRouter.java)<br>[AgentEngineSelection.java](backend/src/main/java/com/a3/multi_agent_backend/agent/AgentEngineSelection.java)<br>[BusinessWorkflowAgentClient.java](backend/src/main/java/com/a3/multi_agent_backend/service/agent/BusinessWorkflowAgentClient.java) | [AgentIntentRouterTest.java](backend/src/test/java/com/a3/multi_agent_backend/agent/run/AgentIntentRouterTest.java)<br>[BusinessWorkflowAgentClientTest.java](backend/src/test/java/com/a3/multi_agent_backend/service/agent/BusinessWorkflowAgentClientTest.java) |
| **可信问答与证据溯源** | 对授权课程知识点与私有资料执行 BM25 检索与证据注入；通过来源 ID 白名单、置信度阈值及质检字段拦截虚构引用，证据不足时降级响应；读取历史引用时重校验权限与资料版本 | [Bm25CourseRetrieval.java](backend/src/main/java/com/a3/multi_agent_backend/agent/retrieval/Bm25CourseRetrieval.java)<br>[VerifiedCourseQa.java](backend/src/main/java/com/a3/multi_agent_backend/agent/verification/VerifiedCourseQa.java)<br>[AnswerTrustService.java](backend/src/main/java/com/a3/multi_agent_backend/service/AnswerTrustService.java) | [Bm25CourseRetrievalTest.java](backend/src/test/java/com/a3/multi_agent_backend/agent/retrieval/Bm25CourseRetrievalTest.java)<br>[VerifiedCourseQaTest.java](backend/src/test/java/com/a3/multi_agent_backend/agent/verification/VerifiedCourseQaTest.java)<br>[AnswerTrustServiceTest.java](backend/src/test/java/com/a3/multi_agent_backend/service/AnswerTrustServiceTest.java) |
| **草稿确认与数据一致性** | 画像、学习路径与每日计划均先以草稿呈现；确认导入时在 Spring 事务内执行归属校验、基础版本校验与带状态条件的原子更新，防止并发/重复提交，拦截过期草稿并返回幂等回执 | [NativeStudyPlanner.java](backend/src/main/java/com/a3/multi_agent_backend/agent/planning/NativeStudyPlanner.java)<br>[ChatArtifactServiceImpl.java](backend/src/main/java/com/a3/multi_agent_backend/service/impl/ChatArtifactServiceImpl.java)<br>[LearningPathServiceImpl.java](backend/src/main/java/com/a3/multi_agent_backend/service/impl/LearningPathServiceImpl.java) | [NativePlanningIntegrationTest.java](backend/src/test/java/com/a3/multi_agent_backend/agent/run/NativePlanningIntegrationTest.java)<br>[ChatArtifactServiceImplTest.java](backend/src/test/java/com/a3/multi_agent_backend/service/impl/ChatArtifactServiceImplTest.java)<br>[LearningPathServiceImplTest.java](backend/src/test/java/com/a3/multi_agent_backend/service/impl/LearningPathServiceImplTest.java) |
| **流式交互与持久任务恢复** | 基于 `SseEmitter` 向学习端实时推送对话与任务进度；后台持久 Worker 基于租约领取任务，支持中断恢复与状态持久化 | [ChatController.java](backend/src/main/java/com/a3/multi_agent_backend/controller/ChatController.java)<br>[AgentRunWorker.java](backend/src/main/java/com/a3/multi_agent_backend/agent/run/AgentRunWorker.java)<br>[AgentRunStore.java](backend/src/main/java/com/a3/multi_agent_backend/agent/run/AgentRunStore.java) | [AgentRunStoreTest.java](backend/src/test/java/com/a3/multi_agent_backend/agent/run/AgentRunStoreTest.java)<br>[ChatServiceImplTest.java](backend/src/test/java/com/a3/multi_agent_backend/service/impl/ChatServiceImplTest.java) |
| **资料解析与安全边界** | 独立配置资料解析智能体与视觉能力；用户模型凭据加密存储；私有原文资料与题目图片严格按归属鉴权；管理端接口由 `app.admin.enabled` 开关与独立鉴权拦截器保护 | [MaterialParsingAgent.java](backend/src/main/java/com/a3/multi_agent_backend/agent/material/MaterialParsingAgent.java)<br>[CredentialCipher.java](backend/src/main/java/com/a3/multi_agent_backend/agent/credential/CredentialCipher.java)<br>[AdminQuestionPlatformController.java](backend/src/main/java/com/a3/multi_agent_backend/controller/AdminQuestionPlatformController.java) | [AgentMaterialVersionChainIntegrationTest.java](backend/src/test/java/com/a3/multi_agent_backend/agent/material/AgentMaterialVersionChainIntegrationTest.java)<br>[CredentialCipherTest.java](backend/src/test/java/com/a3/multi_agent_backend/agent/credential/CredentialCipherTest.java)<br>[AdminAuthorizationIntegrationTest.java](backend/src/test/java/com/a3/multi_agent_backend/controller/AdminAuthorizationIntegrationTest.java) |

---

## 测试、评测与 CI 保障

仓库配置了完整的自动化测试、离线评测集与持续集成流水线（[.github/workflows/agent-ci.yml](.github/workflows/agent-ci.yml)）：

- **后端单元与集成测试（60+ 测试类）**：使用 JUnit 5、Mockito 与 Spring Boot Test，在 CI 中连接 MySQL 8.4 服务容器执行 `mvn verify`，覆盖意图路由、BM25 检索排序、虚构引用拦截、低置信度降级、草稿幂等确认、资料版本链及权限隔离。
- **跨进程引擎切换验证**：CI 中执行 [引擎切换回归脚本](evals/runners/verify-agent-engine-switch.mjs)，在三次独立 JVM 启动间验证引擎切换与状态一致性。
- **离线评测数据集（`evals/`）**：包含路由、规划、问答冲突回归、任务恢复、安全与部署等 dev/holdout 数据集与校验脚本，详见 [评测数据集说明](evals/datasets/README.md) 与 [评测方法文档](docs/evaluation-methodology.md)。
- **构建与发布边界校验**：CI 自动执行 H5 生产构建（`npm run build:h5`）、前端交接与缓存回归测试、源码边界扫描与发布包完整性验证。

---

## 仓库目录结构

```text
.
├── backend/   # Spring Boot 后端源码与 60+ 单元/集成测试
│   └── ...controller/Admin*.java              # 管理端后端接口（默认关闭，需显式开启 app.admin.enabled=true）
├── frontend/       # uni-app / Vue 3 学习端（支持 H5 与移动端）
├── docs/                                      # 架构、状态恢复、工具契约、安全边界、评测与部署文档
├── evals/                                     # 离线评测数据集（datasets/）、测试夹具与验证脚本（runners/）
├── scripts/                                   # 本地配置初始化、演示启动、冒烟测试与发布包校验脚本
├── config/                                    # 环境变量模板（.env.example）、Docker Compose 与 Nginx 配置
├── .github/workflows/agent-ci.yml             # GitHub Actions CI 流水线
└── start-local.ps1                            # Windows 一键启动/停止本地前后端脚本
```

> 注：本仓库聚焦开源可运行的学习端与完整后端服务（含 `/admin/*` 管理接口）；不包含真实密钥、线上数据库备份或私有部署配置。

---

## 快速开始

### 1. 不接入 OSS：本地部署

准备 Java 17 或 21、Maven 3.9+（也可使用 Maven Wrapper）、Node.js 22.12+ 和 MySQL 8.0+。

**创建数据库和应用账号**，也可使用已有数据库：

```sql
CREATE DATABASE xingtu_local CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER 'xingtu'@'localhost' IDENTIFIED BY 'replace-with-your-password';
GRANT ALL PRIVILEGES ON xingtu_local.* TO 'xingtu'@'localhost';
```

**复制配置模板**，在项目根目录执行：

```powershell
Copy-Item ./config/.env.example ./config/.env.agent.local
```

编辑 `config/.env.agent.local`：

```dotenv
DB_HOST=127.0.0.1
DB_PORT=3306
DB_NAME=xingtu_local
DB_USER=xingtu
DB_PASSWORD=replace-with-your-password
OSS_ENABLED=false
UPLOAD_DIR=./uploads-local
BACKEND_PORT=19280
H5_PORT=19292
```

在同一文件中填写模型服务配置：

| 配置 | 用途 |
| --- | --- |
| `DEEPSEEK_API_KEY`、`DEEPSEEK_BASE_URL`、`AGENT_DEEPSEEK_MODEL` | 星图对话与学习规划 |
| `MATERIAL_AGENT_API_KEY`、`MATERIAL_AGENT_BASE_URL`、`MATERIAL_AGENT_MODEL` | 上传资料解析 |
| `STAR_AGENT_VISION`、`MATERIAL_AGENT_VISION` | 对应模型的视觉能力，可设 `auto`、`true` 或 `false` |

模型名称与 API 地址按所使用的服务填写。未配置模型时可启动应用，AI 功能会提示服务未配置。密钥仅在后端配置。

**启动前后端**，Windows 下从项目根目录执行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\start-local.ps1
```

首次启动会初始化数据库表，并生成所需的 JWT 签名密钥和内部加密密钥。默认访问地址：

- H5 页面：[http://127.0.0.1:19292](http://127.0.0.1:19292)
- 后端就绪检查：[http://127.0.0.1:19280/ready](http://127.0.0.1:19280/ready)

上传文件保存在 `uploads-local`，需与数据库一同持久保存。

停止前后端：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\start-local.ps1 -Stop
```

IDE、Maven、前端热更新和 Docker 启动方式见 [部署文档](docs/deployment.md)。

### 2. 接入阿里云 OSS：部署

先完成上述数据库、模型及应用配置，再准备 OSS：

1. 创建 Bucket，记录桶名及所在地域的 Endpoint。
2. 创建供后端使用的 RAM 凭据，授权访问所需 Bucket 的上传、读取和删除操作。
3. 为需要在页面展示的对象配置可访问的域名和读取权限。

修改 `config/.env.agent.local`：

```dotenv
OSS_ENABLED=true
OSS_BUCKET_NAME=your-bucket-name
OSS_ENDPOINT=oss-cn-hangzhou.aliyuncs.com
OSS_PUBLIC_DOMAIN=
OSS_ACCESS_KEY_ID=
OSS_ACCESS_KEY_SECRET=
```

填入有效的 AccessKey。`OSS_ENDPOINT` 和可选的 `OSS_PUBLIC_DOMAIN` 均填写主机名，不带 `https://`、路径或末尾斜杠；Endpoint 必须对应 Bucket 地域。留空 `OSS_PUBLIC_DOMAIN` 时使用 Bucket 默认访问域名。

保存后重启应用。支持对象存储的图片、头像和资源上传会使用 OSS；私有原文资料仍由后端保存和鉴权，因此仍需保留上传目录。已有本地文件不会自动迁移到 OSS。

服务器与 Docker 部署、域名要求和上传验证见 [OSS 部署说明](docs/deployment.md#接入-oss)。

---

## 项目文档

- [系统架构说明](docs/architecture.md)
- [架构决策记录：Agent 运行时边界](docs/adr/0001-agent-runtime-boundary.md)
- [运行状态、接口与任务恢复](docs/agent-state-and-recovery.md)
- [Agent 工具契约](docs/agent-tool-contracts.md)
- [安全与数据权限边界](docs/security-and-data-boundaries.md)
- [评测方法与回归基线](docs/evaluation-methodology.md)
- [本地、Docker 与 OSS 部署指南](docs/deployment.md)
- [发布检查清单](docs/release-checklist.md)
- [更新记录](CHANGELOG.md)
