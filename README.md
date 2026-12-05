# A1ex

[![CI](https://github.com/BeforeG/A1ex/actions/workflows/ci.yml/badge.svg)](https://github.com/BeforeG/A1ex/actions/workflows/ci.yml)

A1ex 是一个开源的**个人智能体**：Spring Boot 后端 + Vue 网页，用户填自己的 API Key 即可对话、调用工具、检索私有知识库、使用长期记忆、执行计划与定时任务。

- **桌面单用户版**：只监听 `127.0.0.1`，数据全部留在本机；代码保留在分支 [`legacy/desktop-single-user`](https://github.com/BeforeG/A1ex/tree/legacy/desktop-single-user)（多用户改造前的完整版本）。
- **服务器多用户版（main 分支）**：支持账号注册、登录，**每个账号一个 SQLite 库**，对话、知识库、记忆、计划、定时任务、模型 API Key 全部按账号隔离；可部署到公网 ECS，见 [docs/DEPLOY.md](docs/DEPLOY.md)。
- 只有发给云端模型的对话、知识库片段和图片会离开本机（首次启动/注册后会明确告知）。
- 不执行任意 Shell 命令，不控制鼠标键盘。

当前状态：**M7 定时任务与图片输入、M9 多用户账号与数据隔离完成；M8 打磨与正式发布未开始**（详见 [docs/PROGRESS.md](docs/PROGRESS.md)）。

![首页](docs/images/m0-home.png)

## 功能范围（首版）

| 功能 | 首版做到什么程度 | 里程碑 |
| --- | --- | --- |
| 多轮对话与上下文记忆 | 会话增删改查，历史持久化，超长时裁剪并摘要 | M2 |
| 流式输出 | 逐字显示回答和思考过程，可停止生成 | M2 |
| 工具调用 | 当前时间、列目录、读写与搜索工作区文件、抓取网页；危险操作先确认 | M3 |
| 私有知识库 | 导入 TXT、Markdown、PDF、DOCX；回答附来源；可删除、重建索引 | M4 |
| 长期记忆与用户画像 | 模型提议记忆，用户确认后保存；可查看、编辑、删除、关闭 | M5 |
| 自主规划与多步执行 | 先列计划再逐步执行；有步数和用量上限；可取消 | M6 |
| 主动触发与定时任务 | 一次性和周期任务，结果写入应用内通知；仅在应用运行时执行 | M7 |
| 多模态 | 只做图片输入（上传、粘贴）；不做语音和图片生成 | M7 |
| 账号与多用户 | 注册/登录、第一个账号自动管理员、每账号独立数据库与 API Key、改密码、用户管理 | M9 |
| 补充功能 | 设置向导、用量统计、日志脱敏、数据导出与备份 | M1、M8 |

不做：邮箱验证/找回密码（首版开放注册）、OAuth 第三方登录、云同步、手机端、多智能体协作、任意 Shell 命令执行、控制鼠标键盘。

## 账号与数据隔离

- 开放注册：**第一个注册的账号自动成为管理员**，之后注册的都是普通用户。
- 每个账号一个 SQLite 库：`<data-dir>/agent.db` 是第一个管理员（沿用老数据），其他账号在 `<data-dir>/users/<账号id>/agent.db`；账号之间物理隔离，A 看不到 B 的对话、文档、记忆、计划、定时任务和 API Key。
- 模型 API Key 按账号分别保存（第一个管理员用配置目录旧文件，其他账号在 `users/<账号id>/secrets.json`），不共用。
- 管理员可在「设置 → 用户管理」停用/启用账号、重置密码；普通用户只能改自己的密码。

## 环境要求

| 谁 | 需要预装 |
| --- | --- |
| 普通用户（下载发布包） | 现代浏览器、能访问模型接口的网络、API Key。无需 Java、Node、数据库、Docker 或 Ollama |
| 从源码运行的用户 | JDK 21、Git；首次构建需联网下载依赖 |
| 开发者 | JDK 21、Git、Node.js 当前 LTS（前端热更新用）、IDE |

首版只支持 Windows 11 x64（Windows 10 22H2 尽量兼容）。

## 从源码构建

```bash
# 完整构建：后端编译与测试、前端安装与构建、打包
./mvnw verify

# 运行（构建完成后打开 http://127.0.0.1:8080）
./mvnw -pl agent-app spring-boot:run
```

首次打开是登录/注册页：**第一个注册的账号自动成为管理员**，然后到「设置」里填自己的模型接口地址和 API Key 就能开始用。公网服务器部署（ECS + 反向代理 + HTTPS）见 [docs/DEPLOY.md](docs/DEPLOY.md)。

前端单独开发（热更新）：

```bash
cd web
npm install
npm run dev
```

## Windows 发布包

发布包是自带 Java 运行时的绿色压缩包：解压后双击 `A1ex.exe` 即可启动，不需要用户预装 Java。

```bash
# 生成 agent-app/target/dist/A1ex/ 与 agent-app/target/A1ex-<版本>-win-x64.zip
bash scripts/package-windows.sh 0.4.0
```

实现方式：`jpackage --type app-image` 把 Spring Boot fat jar 和一份精简 JDK 运行时打进同一个目录，再压缩成 zip。启动后打开浏览器访问 `http://127.0.0.1:8080`，注册/登录后使用；本机运行同样支持多账号隔离，只是不对外开放。

> 需要原来那种「启动即用、不需要登录」的单用户桌面版，请从分支 `legacy/desktop-single-user` 构建，两个版本的数据目录结构不同，不要混用同一个数据目录。

正式发布走 `.github/workflows/release.yml`：给 `main` 打 `v*` 标签并推送后，CI 会完整跑测试、打 Windows 包、创建 GitHub Release 并附上 zip。手动触发同一工作流只构建和上传 artifact，不创建 Release。

界面右上角的「退出应用」会调用 `POST /api/app/exit`，后端先返回响应，再关闭 Spring 上下文并结束进程。

## 目录结构

```text
A1ex/
├─ pom.xml            Maven 聚合与依赖版本管理
├─ agent-core/        领域模型、Agent 循环、工具接口、权限策略（不依赖 Web）
├─ agent-infra/       SQLite、模型工厂、嵌入、文件与网页工具、调度
├─ agent-app/         Spring Boot 启动、REST、SSE、安全过滤、打包
├─ web/               Vue 前端
├─ docs/              架构、决策记录、进度、用户手册、前端导读
└─ .github/           workflows、dependabot
```

调用方向：网页 → `agent-app` → `agent-core`；`agent-infra` 实现 `agent-core` 定义的接口。

## 文档

- [开发计划](Personal%20Agent%20开发计划.md)：里程碑与任务书
- [进度](docs/PROGRESS.md)：已完成、进行中、遗留问题
- [服务器部署](docs/DEPLOY.md)：ECS + 反向代理 + HTTPS + 备份 + 公网安全清单
- [AGENTS.md](AGENTS.md)：给 AI/新协作者的仓库规则
- [docs/FRONTEND.md](docs/FRONTEND.md)：前端目录、启动方法与请求链路

## 安全提示

- 密码用 PBKDF2-HMAC-SHA512 加盐哈希后入库，会话只存 token 的 SHA-256；密码和会话都不会写日志。
- API Key 按账号保存在配置目录（`%USERPROFILE%\.a1ex\secrets.json` 或 `%USERPROFILE%\.a1ex\users\<账号id>\secrets.json`），首版为明文文件，用 NTFS ACL/600 权限限制为当前用户可读；也会读取环境变量覆盖。
- API Key 不会回传前端（只显示掩码），不写日志，不进 Git、测试数据或发布包。
- 公网部署务必按 [docs/DEPLOY.md](docs/DEPLOY.md) 只监听回环、反向代理 HTTPS、开启 Secure Cookie/HSTS，并限制 8080 对外。

## 许可证

MIT，见 [LICENSE](LICENSE)。
