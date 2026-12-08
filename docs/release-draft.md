# Release 草稿（发布候选）

> 状态：发布候选，尚未对外公开。版本号待最终确认后定稿。远程推送、公开仓库与线上服务变更须经授权后再执行。

## 版本

- 后端 `softwareCup_backend/multi-agent-backend`：`0.0.1-SNAPSHOT`（Spring Boot 3.5.13，Java 17/21）
- H5 / App `softwareCup_front/softwareCup_front`：`1.0.1`（uni-app Vue 3，`versionCode 101`）
- 候选包：`deliverables/software-cup-agent-candidate-r21.zip`（源文件数量与逐文件 SHA-256 以包内 `CANDIDATE-MANIFEST.json` 为准；包整体哈希由打包脚本输出，不在此手写）

## 变化说明

- 新增原生学习 Agent（`AGENT_ENGINE=native`，默认启用）：画像采集、学习路径、每日计划、反馈调整在服务端以本地规则生成草稿并经确认导入；运行持久化支持进程重启恢复、重复提交幂等与并发冲突处理。
- 可信课程答疑：BM25 检索 + 声明级独立核验，只有证据完整时才发布答案与引用；缺证或冲突时返回说明与空引用。
- 旧讯飞兼容模式（`AGENT_ENGINE=legacy`）保留，供需要讯飞工作流凭据与 flow ID 的既有环境使用；原生模式在调用层禁用讯飞工作流，不依赖讯飞凭据即可运行规划与练习。
- 私有题集：本人导入、本人确认、本人练习，服务端从登录态确定归属；公共题库与文章、视频使用项目内原创演示样本。
- 提供 Compose（MySQL 8.4 + 后端 + H5）、同源 Nginx 代理与 SSE 流式、GitHub Actions CI、空库冒烟与源码候选包打包脚本。

## 安装步骤

最简路径（本机开发，无需模型 Key）：

```sh
# 1. 启动演示数据库（监听本机 3307，独立 software_cup_demo 库）
docker compose up -d --wait

# 2. 启动后端（Windows PowerShell；macOS/Linux 用 bash mvnw）
./scripts/start-demo.ps1

# 3. 启动前端
cd softwareCup_front/softwareCup_front
npm ci
npm run dev:h5
```

浏览器打开 `http://127.0.0.1:5173`，后端 `http://127.0.0.1:8080`。

完整容器部署见 [部署说明](deployment.md)：复制 `.env.example` 为 `.env.agent`，填入两种数据库密码与随机 JWT 密钥，然后：

```powershell
docker compose --env-file .env.agent -f compose.agent.yaml up -d --build --wait
```

本机打开 `http://127.0.0.1:8090`。

## 后端配置方式

| 配置项 | 作用 | 缺省行为 |
| --- | --- | --- |
| `DEEPSEEK_API_KEY` | 可信课程答疑、主观题评分、AI 出题 | 留空则注册、练习、错题、原生规划正常运行，课程问答明确返回 `MODEL_NOT_CONFIGURED` |
| `AGENT_DEEPSEEK_MODEL` | 原生答疑模型 | `deepseek-flash` |
| `QWEN_LONG_API_KEY` / `QWEN_VL_API_KEY` | PDF / Word 识题 | 留空则页面对应能力标记未启用 |
| `AGENT_ENGINE` | `native` / `legacy` | `native` |
| `XFYUN_*` | 仅旧版讯飞工作流需要 | 原生模式不需要 |
| `DEMO_DB_URL` / `DEMO_DB_USERNAME` / `DEMO_DB_PASSWORD` / `DEMO_JWT_SECRET` | 演示库连接与 JWT | 本地开发默认值，仅监听本机 |

演示配置通过 `--spring.profiles.active=demo --app.env-imports=optional:file:./.env.test-disabled[.properties]` 加载，不读取真实 `.env`。部署公网前必须替换演示 JWT 与数据库密码。

## 演示范围

- 不需要任何模型 Key：注册登录、私人题集 JSON 导入、客观题本地评分、练习记录、错题、学习笔记、原生学习规划（画像→路径→每日计划→反馈调整）。
- 配置 `DEEPSEEK_API_KEY` 后：可信课程答疑（含引用与声明核验）、主观题评分、AI 出题。
- 配置 `QWEN_LONG_API_KEY`（无文本/扫描 PDF 另配 `QWEN_VL_API_KEY`）后：PDF / Word 自动识题与确认导入；未配置时页面对应能力标记未启用，不会假装识别成功。
- H5：完整可用；同源代理与 SSE 已实测。
- Android：`build:app` 资源构建通过，系统文档选择器已接入；尚未连接真机，未生成 APK。当前阶段交付 H5 / App 资源，不提供 APK 下载链接。

## 已知问题

- 本机无 Docker Engine，Compose 空库端到端与 Linux 镜像构建尚未在本机执行，由 CI `clean-compose` 作业与具备 Docker 的机器承接（见 [发布检查](release-checklist.md)）。
- 未生成并安装 APK；Android 相机、系统文档选择器返回、与电脑后端连通等仍需真机验收。
- 无项目级开源许可证；静态素材来源（品牌图、分类横幅、App 图标）与 uview-plus 引用的远程 iconfont 字体需权利人确认或替换为原创，之后才能对外公开。
- 原 `.git` 目录为空，无法审计历史提交中是否曾出现凭据；当前工作树经扫描不含真实凭据。
- 自动化评测的“独立人工复核”尚未完成；模型审查不等同于人工复核。

## 实际可交付文件

- 源码候选包：`deliverables/software-cup-agent-candidate-r21.zip`（含逐文件 SHA-256 清单）
- 部署：`compose.yaml`、`compose.agent.yaml`、`deploy/`（Dockerfile、Nginx）、`.env.example`
- CI：`.github/workflows/agent-ci.yml`
- 脚本：`scripts/`（启动、冒烟、纯净安装、打包、发行清单、评测）
- 文档：`README.md`、`docs/`（部署、发布检查、演示、证据）、`agent开发/`
- 演示视频：`deliverables/learning-agent-h5-demo.mp4`、`deliverables/learning-agent-walkthrough.mp4`
