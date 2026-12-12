# 星图

个性化学习应用，提供学习对话、学习画像、学习路径、每日计划和资料管理。前端使用 uni-app / Vue 3，后端使用 Spring Boot 和 MySQL。

## 1. 不接入 OSS：本地部署

准备 Java 17 或 21、Maven 3.9+（也可使用 Maven Wrapper）、Node.js 22.12+ 和 MySQL 8.0+。

**创建数据库和应用账号**，也可使用已有数据库：

```sql
CREATE DATABASE xingtu_local CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER 'xingtu'@'localhost' IDENTIFIED BY 'replace-with-your-password';
GRANT ALL PRIVILEGES ON xingtu_local.* TO 'xingtu'@'localhost';
```

**复制配置模板**，在项目根目录执行：

```powershell
Copy-Item ./配置类/.env.example ./配置类/.env.agent.local
```

编辑 `配置类/.env.agent.local`：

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

## 2. 接入阿里云 OSS：部署

先完成上述数据库、模型及应用配置，再准备 OSS：

1. 创建 Bucket，记录桶名及所在地域的 Endpoint。
2. 创建供后端使用的 RAM 凭据，授权访问所需 Bucket 的上传、读取和删除操作。
3. 为需要在页面展示的对象配置可访问的域名和读取权限。

修改 `配置类/.env.agent.local`：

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
