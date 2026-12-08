# 星图 Xingtu Learning

星图是一套可在本机运行的个性化学习系统。用户可以通过对话建立学习画像，生成学习路径和每日计划，也可以上传自己的课程资料，在答疑后打开对应的原文。项目适用于希望用自己的数据库、资料和模型 Key 演示完整学习流程的学习者与开发者。

## 核心功能

- **个性化学习规划**。结合目标、基础和可投入的时间建立学习画像，生成学习路径和每日计划，并支持按反馈调整。
- **支持追问的课程答疑**。识别普通问句和课程问题，短追问可沿用当前话题。在规划中插入一个问题后，用户可以回到原任务继续。
- **资料索引与可追溯引用**。上传 TXT 或 PDF 后自动解析和索引。答疑优先检索当前用户的资料，可回退到课程依据。通用回答明确标注模型来源；有依据时可打开对应片段或 PDF 页码。
- **独立部署**。使用自己的 MySQL 和 DeepSeek API Key。模型 Key 由后端进程持有，H5 默认通过同源 `/api` 访问后端。无 Key 时仍可上传资料、查看原文和历史、使用练习。

## 技术栈

| 层 | 实现 |
| --- | --- |
| H5 | uni-app、Vue 3、Vite |
| 后端 | Java、Spring Boot、MySQL |
| 学习 Agent | 意图路由、任务状态与对话上下文、资料检索和引用核验、DeepSeek |
| 部署 | Windows PowerShell 启动器、同源 H5 与 API、空库初始化 |

首发为 Windows H5 本机演示版。准备好 Java、Maven、Node.js、MySQL 和自己的服务端 DeepSeek Key 后，按下方步骤启动。默认页面为 `http://127.0.0.1:19292`。

## 1. 环境

| 依赖 | 版本 | 说明 |
| --- | --- | --- |
| Windows | 10 / 11 | 本轮实测环境；Linux/macOS 命令等价，但本轮未实测 |
| Java | 17 或 21 | `java -version` 可用即可（实测 21.0.8 / 17.0.16） |
| Node.js | 22.12.0 或更高版本（已验收 24.14.1） | 同源 H5 服务与前端构建 |
| MySQL | 8.0+（实测 8.4.13） | 需要一个能建库/建表的账号；库与表由脚本与后端自动创建 |
| Maven | 3.9+ 或后端自带 `mvnw.cmd` | 只有缺少 jar 时才需要构建 |

## 2. 一条命令启动（推荐）

在项目根目录执行（**先注入服务端 Key**）：

```powershell
$env:DEEPSEEK_API_KEY = '<部署方自己的 DeepSeek Key>'
powershell -NoProfile -File .\start-local.ps1 -DbUser root -DbPassword 你的数据库口令
```

如果部署环境把 Key 放在服务端私有文件里（GitHub 部署方常用做法），用 `-ServerKeyFile` 指过去（文件里只放 Key 一行，或 `DEEPSEEK_API_KEY=...`）：

```powershell
powershell -NoProfile -File .\start-local.ps1 -ServerKeyFile C:\secrets\deepseek-api-key.txt -DbUser root -DbPassword 你的数据库口令
```

不带 Key 也能启动（资料、历史、练习可用，答疑/规划返回 `40911`）：

```powershell
powershell -NoProfile -File .\start-local.ps1 -DbUser root -DbPassword 你的数据库口令
```

**首发支持的调用方式**：Windows PowerShell 5.1（`powershell -NoProfile -File .\start-local.ps1 …`）。发布机器上没有安装 PowerShell 7（`pwsh`），因此 PowerShell 7 的调用本轮**未实测**；脚本已改成「参数以干净元素传给子脚本、不再手工拼引号」，理论上两边都能用，但首发只承诺 Windows PowerShell。用 `pwsh` 时请自行确认。

首次运行会：

1. 生成被 Git 忽略的本机配置 `.env.agent.local`（数据库连接、端口、**资料目录**、内部密钥：令牌密钥与归档主密钥；**不再写服务端模型 Key**），写入前落实并验证文件权限；
2. 若数据库不存在则创建（表结构含 `V013__material_search_index.sql` 资料检索索引迁移，演示数据由后端首次启动自动建立：52 张表、2 门课的知识图谱、3 套题集、4 篇文章、1 个演示视频）；
3. 后端就绪后读取服务端模型公开状态，并启动同源 H5（静态文件 + `/api` 反代到后端，前端默认同源 `/api`，无需手填后端地址）。

实测首次启动输出（Windows 11 / Java 21 / MySQL 8.4，空库，服务端 Key 已注入）：

```text
== 1) 本机配置、服务端模型 Key 与内部密钥 ==
本机配置：D:\...\software_cup\.env.agent.local
  数据库：127.0.0.1:3306/software_cup_local 用户=root
  资料目录：./uploads-local
  令牌密钥：本次生成并写入本机配置
  主密钥：yvMz…ioI=（归档用，已本次生成）
  文件权限：已落实并验证（只允许当前用户访问）
  服务端模型 Key：已注入（来源=environment；只进 java 后端子进程的环境变量，启动器自身环境已清空，不落盘、不进命令行）
  型号与引擎：deepseek-flash / native
== 2) 数据库 ==
  已创建空库：127.0.0.1:3306/software_cup_local
== 3) 后端 jar 与 H5 产物 ==
  后端 jar 已存在
== 4) 启动后端 ==
  后端就绪：http://127.0.0.1:19280  （/ready 5780 ms）
== 5) 服务端模型公开状态 ==
  status=UNVERIFIED usable=True error=null
== 6) 同源 H5 ==
  H5 就绪：http://127.0.0.1:19292   （同源 /api/health code=200）

================ D13 本地演示已就绪 ================
  浏览器打开：http://127.0.0.1:19292
  后端接口：http://127.0.0.1:19280/health   就绪检查：/ready
  服务端模型：UNVERIFIED（型号 deepseek-flash，整台实例共用；Key 已注入 java 后端子进程（不落盘、不外溢））
  数据库  ：127.0.0.1:3306/software_cup_local   资料目录：./uploads-local
  下一步  ：注册账号（手机号格式即可，不发短信）→ 星图答疑 / 我的 → 开发者 → 星图资料库（上传并查看原文）
  自定义后端地址：只在 README「自定义后端地址」一节说明；同源部署保持默认 /api 即可
  停止    ：powershell -NoProfile -File .\start-local.ps1 -Stop
```

首次启动通常是 30–120 秒（建表 + 迁移 + 写入演示数据），`/health` 会先于 `/ready` 返回 200；`/ready` 之前的请求会返回 503，这是预期行为。

常用参数：

| 参数 | 作用 |
| --- | --- |
| `-DbHost` / `-DbPort` / `-Database` / `-DbUser` / `-DbPassword` | 数据库连接（写入本机配置后，下次可省略） |
| `-ServerKeyFile` / `-ServerBaseUrl` / `-AgentModel` | 服务端私有 Key 文件、供应商或受控中继根路径、型号（值缺省时读 `$env:DEEPSEEK_API_KEY`、`https://api.deepseek.com`、`deepseek-flash`）。`-ServerApiKey` 已于 D13 停用：命令行明文会进进程表与日志，传入会被拒绝 |
| `-BackendPort` / `-H5Port` | 端口（默认 19280 / 19292；被占用时会直接报错而不是假装启动成功） |
| `-Stop` | 停止**本次启动记录里的**后端与 H5 |
| `-SkipBuild` / `-SkipH5Build` | 缺少 jar / H5 产物时不要自动构建 |
| `-NoServeH5` | 只起后端（前端另行 `npm run dev:h5` 时使用） |

### 启动与停止只处理自己启动的进程

- 启动记录写在项目根目录 `.d13-local.pids.json`：每个子进程记 **PID + 进程启动时间 + 命令行指纹**。
- `-Stop` 只有三项都对上才停止；PID 被别的程序复用、命令行不一致、或端口已被别的程序重新占用时，
  只报告不停止，并打印「确认后自行 `Stop-Process -Id …`」的提示。
- 重复执行 `-Stop` 是安全的：没有记录时什么都不做。
- 启动失败（端口被占、`/ready` 超时、H5 未就绪）只清理本次记录里的进程，不碰任何外部进程。

### 密钥不在命令行里

数据库口令、令牌密钥、归档主密钥**只写进运行期配置文件** `logs/d13-runtime/application-demo.properties`
（该目录被 `.gitignore` 忽略），`java` 命令行只有一个
`--spring.config.additional-location=optional:file:./logs/d13-runtime/`；
服务端模型 Key **不写文件、不进命令行**，只经 java 后端子进程的环境变量传递：启动器取值后立刻清空
自身环境，只在拉起 java 的那一瞬间短暂放回，所以构建、数据库客户端与 H5 这些子进程都拿不到它。
密钥值不出现在进程参数、不进源码包、不进日志，启动器也只打印「是否注入 / 注入来源 / Key 作用域」。

### 落盘的密钥先验文件权限

`.env.agent.local` 与 `logs/d13-runtime/application-demo.properties` 在写入前，先用
`scripts/win-secret-file.ps1` 落实并验证 Windows 文件权限（`icacls` + `Get-Acl` 双重核对：
去掉继承、只允许当前用户）；验证失败会打印可读错误并停止，不会把密钥写进其他账号可读的文件。
（在不允许改 ACL 的限制令牌下运行，启动器会明确失败而不是降级放行。）

## 3. 服务端模型 Key（部署方注入，不落盘）

| 服务端变量 | 含义 |
| --- | --- |
| `AGENT_ENGINE` | 首发使用星图原生引擎（默认 `native`） |
| `DEEPSEEK_API_KEY` | 服务端模型 Key，整台实例共用；由部署方注入（`$env:DEEPSEEK_API_KEY` 或 `-ServerKeyFile` 指向的服务端私有文件）。D12 起不写进本机配置与运行期属性文件；D13 起只进 java 后端子进程的环境变量 |
| `DEEPSEEK_BASE_URL` | 供应商根路径，或受控中继根路径（可 HTTPS；离线回放可用回环 HTTP） |
| `AGENT_DEEPSEEK_MODEL` | 部署实例的唯一原生型号，默认 `deepseek-flash` |
| `AGENT_MATERIAL_MODEL_KEYWORDS_ENABLED` | 默认 `false`；开启后资料任务才会把有界原文样本提交给上面这个适配器 |

Key 的取值顺序：`-ServerKeyFile` 文件 → `$env:DEEPSEEK_API_KEY` →
既有 `.env.agent.local` 里的 D11 旧值（只读、不删不改，仅用于兼容旧部署）。
`-ServerApiKey` 明文命令行入口已停用（D13）：传入即拒绝启动并提示改用上面两条路径。
Key 只经 java 后端子进程的环境变量传递：不写 `.env.agent.local`、不写 `logs/d13-runtime`、不进 java 命令行、
不进日志；启动器取到 Key 后**立刻清空自己的进程环境**，只在拉起 java 时短暂放回，构建 / 数据库客户端 /
H5 node / 重启 / 失败清理这些子进程都继承不到。`D13-STARTUP` 机器行只报
`serverKeyPresent` / `serverKeySource` / `serverKeyPersisted=false` / `serverKeyScope=backend-java-process-only` /
`serverKeyInLauncherEnvAfterSpawn=false`。

公开状态（读状态不会调用供应商）：

| 状态 | 可用标志 | 业务含义 |
| --- | --- | --- |
| `NOT_CONFIGURED` | `false` | 缺 Key、型号或有效端点。答疑与规划入口返回业务码 `40911` |
| `UNVERIFIED` | `true` | 配置齐备，进程尚未观察到生成成功 |
| `VERIFIED` | `true` | 最近一次生成成功 |
| `UNAVAILABLE` | `false` | 最近一次生成失败，可重试；常见类别 `MODEL_UNAUTHORIZED`、`MODEL_UNAVAILABLE`、`MODEL_RATE_LIMITED`、`MODEL_UNREACHABLE`、`MODEL_TIMEOUT` |

```http
GET /agent/model/readiness

HTTP/1.1 200 OK
{"code":200,"data":{"status":"UNVERIFIED","usable":true,"error":null}}

GET /agent/capabilities
Token: {{LOGIN_TOKEN}}

HTTP/1.1 200 OK
{"code":200,"data":{"modelStatus":"VERIFIED","modelUsable":true,"modelError":null,"engine":"native","modes":["AUTO","LEARNING_QA"]}}

PUT /agent/model/config
Token: {{LOGIN_TOKEN}}

HTTP/1.1 410 Gone
{"code":41010,"data":null,"message":"账号模型配置已停用。星图模型由部署管理员统一设置。"}
```

两个登录账号共用同一个服务端适配器：任一台实例上 A、B 两个账号的答疑都走服务端 Key，
`/agent/capabilities` 对两者返回同一个 `modelStatus`；账号之间仍按登录态隔离资料、历史与练习。

旧 `GET/PUT/DELETE /agent/model/config`、`POST /agent/model/config/test`、`GET /agent/model/providers`、
`GET /agent/model/decision` 与此命名空间下其他旧配置路径都已关闭（HTTP `410` / 业务码 `41010`）；
开发者页只保留「服务连接」与「星图资料库」入口，旧 H5 链接会转到开发者主页。

### 自定义后端地址（唯一说明处）

前后端同源部署（推荐）时不用改任何东西：H5 由 `scripts/serve-local-h5.cjs` 在本机提供，
`/api` 反代到后端，前端构建时默认 `VITE_API_BASE_URL=/api`。

只有把前端单独部署到别的域名/端口时才需要改地址，入口只有一处：**H5「我的 → 开发者 → 后端地址（服务地址）」**，
可填完整 `http(s)://host:port` 或同源 `/api`；保存会清理登录态，需要重新登录（登录后可在「我的 → 开发者 → 服务连接」核对当前生效地址）。
App 端只支持完整地址（USB 调试可先 `adb reverse tcp:19280 tcp:19280`）。

## 4. 内部密钥与备份

- **首次启动自动生成**：`JWT_SECRET`（登录令牌签名）与 `AGENT_CREDENTIAL_MASTER_KEY`（历史账号 Key 归档密文的解密材料）
  都用系统安全随机源生成并写入 `.env.agent.local`；文件被 `.gitignore` 的 `.env.*` 规则忽略，不进源码、不进候选包、不打印完整值。
  写入前先落实并验证文件权限（只允许当前用户访问）。
- **重启与升级沿用**：只要配置文件里的值还在，就不会重新生成。
- **归档主密钥不再阻塞启动**：D11 之后应用路径不再读取或解密历史账号 Key 密文，
  因此启动器不再依据数据库里的历史密文拒绝生成密钥，也不再输出 `masterKeyRequiresRecovery` / `50310` 这类旧口号。
  如需离线核对历史归档，请用备份的 `AGENT_CREDENTIAL_MASTER_KEY`。
- **备份三件套**：① 数据库（`mysqldump` 或数据目录）；② 资料目录（默认 `uploads-local/`，或你配置的 `UPLOAD_DIR`）；③ `.env.agent.local`（尤其内部密钥）。三者缺一，恢复后资料或密钥会对不上。服务端 Key 不随备份走：部署方用环境变量或 Key 文件重新注入。
- **服务端 Key 不进浏览器、也不进构建链**：`DEEPSEEK_API_KEY` 只在 Java 后端进程的环境里（启动器自身在拉起 java 后立即清除），H5 产物、源码包、进程命令行与可共享日志里都没有它的明文。

## 5. 手动启动（不用脚本）

```powershell
# 数据库先自行创建（utf8mb4），然后：
$env:DEMO_DB_URL      = 'jdbc:mysql://127.0.0.1:3306/software_cup_local?...'
$env:DEMO_DB_USERNAME = 'root'
$env:DEMO_DB_PASSWORD = '你的口令'
$env:DEMO_JWT_SECRET  = '<至少 32 字节随机值>'   # demo profile 读的是这个变量名
$env:APP_UPLOAD_DIR   = './uploads-local'
$env:DEEPSEEK_API_KEY = '<服务端 Key>'           # 服务端模型；留空则模型状态 NOT_CONFIGURED
$env:AGENT_DEEPSEEK_MODEL = 'deepseek-flash'

java -jar softwareCup_backend/multi-agent-backend/target/multi-agent-backend-0.0.1-SNAPSHOT.jar `
  --spring.profiles.active=demo --server.port=19280 `
  --app.env-imports=optional:file:./.env.disabled[.properties] --oss.enabled=false
```

> 演示 profile 的占位符是 `${DEMO_DB_*}` 与 `${DEMO_JWT_SECRET}`；`${DB_*}` / `${JWT_SECRET}` 只在非 demo profile 生效。
> 口令、服务端 Key、令牌密钥都通过环境变量或运行期配置文件传递，**不要**写成 `--spring.datasource.password=` / `--model.deepseek.api-key=` 之类的命令行参数（会进进程表与日志）。

同源 H5（可选，需要 Node）：

```powershell
node scripts/serve-local-h5.cjs --h5-dir softwareCup_front/softwareCup_front/dist/build/h5 --port 19292 --backend-port 19280
```

前端开发模式（热更新，非首发必需）：

```powershell
cd softwareCup_front/softwareCup_front
npm ci
npm run dev:h5        # 打开终端提示的地址（默认 http://127.0.0.1:5173）
```

构建产物：`npm run build:h5`（产物 `dist/build/h5`，构建前设 `VITE_API_BASE_URL=/api` 走同源）；`npm run build:app`（产物 `dist/build/app`，**资源构建不等于 APK**，APK 需 HBuilderX 打包，本轮未产出）。

## 6. 最小演示流程

注册 → 登录 → 星图对话（或「+」选择操作）→ 画像 / 学习路径 / 每日计划 → 拓展阅读 → 专项练习 → 提交评分 → 错题与学习记录。

- 个人题集：本人导入、本人确认、本人练习；服务端按登录态确定归属，忽略客户端的伪造归属。
- 公共题库、文章、视频：demo 首次启动提供项目原创样本（3 套题集 / 4 篇文章 / 1 个视频），无需管理员审核。
- 个人 PDF / Word 上传使用独立登录接口与持久化识别任务，原文件存私有目录，识别结果只对上传者可见。
- 「我的 → 开发者 → 星图资料库」：上传自己的资料（PDF/DOCX/TXT/MD）供 Agent 检索与引用，可查看分段与原文字符页码、重试、删除；资料同样只对自己可见，删除或替换后旧片段退出检索。

### PDF / Word 识题需要单独的 Qwen Key

识题链路使用 Qwen（DashScope）。两种配置方式，任选其一：

- 部署者级：在本机配置里设 `QWEN_LONG_API_KEY`（无文本/扫描 PDF 可另设 `QWEN_VL_API_KEY`，留空复用 Long Key）；
- 未配置时页面对应能力标记未启用、上传返回可读原因（不会假装识别成功）。

限制：单文件 10MB、PDF 最多 20 页、文本最多 10 万字符、结果最多 100 题；超限明确失败。图片型 Word 请先导出 PDF。文件内容会发送到你自己配置的模型服务。

JSON 格式见 [示例题集](softwareCup_front/softwareCup_front/static/demo-question-set.json)；题型 `single` / `multiple` / `judge` / `fill` / `subjective`，每次 1–100 题。

## 7. 验证

```powershell
# 后端测试（需要独立 schema；缺 JWT_SECRET 会因上下文加载失败而报错，属于测试环境配置缺失）
cd softwareCup_backend/multi-agent-backend
mvn -o -B test

# 端到端冒烟（创建两个测试账号、题集、练习与错题）
powershell -NoProfile -File .\scripts\smoke-demo.ps1
```

发布候选包自检（清单、逐文件哈希、必需入口、配置模板口径、敏感内容排除）：

```powershell
powershell -NoProfile -File .\scripts\verify-release-package.ps1 -Package <候选包.zip>
# exit 0 通过；1 发现漏包/哈希不符/敏感内容/README 或配置模板口径不一致；2 包完整但 Git 边界无法扫描（不按通过处理）
```

检查器把 README 启动入口当必需文件：`start-local.ps1`、`scripts/bootstrap-local-config.ps1`、
`scripts/serve-local-h5.cjs` 缺任何一个都直接失败；清单 `CANDIDATE-MANIFEST.json` 还要声明
`startupEntry` / `startupEntryFiles`，README 里点名的脚本也必须都在包里；配置模板必须声明服务端
`DEEPSEEK_API_KEY` 且不得再出现已退役的账号 Key 开关。

## 8. 首发验证

首发实测环境为 Windows PowerShell 5.1、Java 21、Node.js 24.14.1 和 MySQL 8.4。已用公开源码包从空库构建，验证了真实 DeepSeek 答疑、短追问、资料优先、TXT/PDF 和课程引用跳转、账号隔离及无 Key 时的资料读取。Windows H5 是本次验证的交付形态。

## 9. 许可证

项目以 MIT 许可证发布，第三方组件和素材适用各自的许可。公开源码使用自绘 App 图标。 [项目许可证](LICENSE) · [第三方声明](THIRD-PARTY-NOTICES.md)
