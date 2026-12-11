# terrace

[shell-tool](../shell-tool) / [go-shell](../go-shell) 的 Android 客户端：通过 HTTP API 连接命令行 AI 助手，
流式展示思考过程与工具调用；**对话历史仅保存在本机 SQLite**，方便在手机上回看。
两端服务端协议一致（`/chat`、`/chat/stream`、`/interject`、`/interject/status`、`/health`），任选其一即可。

## 功能

- **流式对话** — 消费 `POST /chat/stream` 的 SSE 语义事件，实时渲染思考（reasoning）与正文（Markdown）
- **工具调用可视化** — 每轮工具调用/结果聚合成「工具调用」卡片，点击查看完整参数与输出
- **本地历史** — 全部消息落本地 Room（SQLite），会话列表按「今天 / 昨天 / 本周 / 更早」分组，
  切换即秒开，**不向服务端读取历史**
- **服务端会话绑定** — 记住 `session` 事件给出的会话 id，后续消息用 `-s` 指认，
  手机和电脑同时用不会互相顶掉上下文；服务端换了机器/清库时自动改用 `-n` 重开
- **极简设置** — 填写服务端 `Host` 与 `Port`（可选填访问验证码），一键保存并测试连通性，
  测试时顺带查 `/interject/status`，直接告诉你这端能不能中途插话
- **中途插话** — 这轮还在跑的时候直接打字发出去：能插就插进本轮（模型下一步照新要求改道），
  插不进就排到本轮结束后作为新问题发出；插进去的话在聊天里带「插话」标记
- **上下文水位** — 服务端 `usage` 事件带 `context_*` 时，底部统计多一行「上下文 x% · used / limit」
- **告警不吞** — 服务端的 `warning`（水位、限流重试、工具轮数、后台任务回注）与
  `handoff`（交接文档注入）都会以提示条显示出来
- **新会话** — 新建对话时在服务端新开 session（等价 CLI 的 `-n`）

## 使用

1. 在运行 shell-tool 或 go-shell 的机器上启动 HTTP 服务：

   ```bash
   cd shell-tool && python server/api.py    # Python 版，默认 0.0.0.0:8000
   # 或
   cd go-shell && go-shell server           # Go 版，端口取 .env 的 SERVER_PORT
   ```

2. 安装 APK 后打开应用，进入 **设置**，填写运行服务的机器 IP 与端口（如 `192.168.1.10` / `8000`）。
   若服务端启用了访问验证码（`.env` 的 `API_ACCESS_KEY`），把同一个值填进「访问验证码」；
   留空表示服务端不校验。每个已保存的服务端各存一份，切换时一起切换。
3. 返回对话页即可开始聊天。

> 手机与服务器需在同一局域网，且服务器防火墙放行对应端口。

## 升级 / 覆盖安装

支持直接覆盖安装（无需卸载），且本地对话历史会保留：

- **同一包名** `com.terrace`；
- **同一签名**：debug 与 release 均复用仓库内固定的 `app/keystore.jks`，签名一致即可覆盖安装；
- **versionCode 递增**：由 CI 的 `GITHUB_RUN_NUMBER` 生成，每次构建自动增大，系统识别为升级。

只要不在应用内更换包名或签名密钥，后续版本都能一路覆盖升级。

## 技术栈

- **语言**: Kotlin
- **UI**: Jetpack Compose + Material 3
- **数据库**: Room (SQLite)
- **网络**: OkHttp（SSE 流式）+ Gson
- **构建**: Gradle + GitHub Actions（手动触发构建，可选发布 Release）

## 构建

本仓库不含 Gradle Wrapper jar 之外的构建产物，推荐直接用 GitHub Actions：

- 在 Actions 里**手动触发** `Build Terrace APK`（仅 `workflow_dispatch`，push 不再自动构建）；
- 勾选 `publish_release` 才创建 Release（tag `terrace-v1.0.<run_number>`）；不勾选只编译，
  产物留在 Actions 的 Artifacts（`terrace-apk`）；
- 版本号 `1.0.<GITHUB_RUN_NUMBER>` 随 CI 运行号累加，APK 命名 `terrace_v1.0.<run_number>.apk`。

本地构建（需 JDK 17 + Android SDK）：

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

## 目录结构

```
app/src/main/java/com/terrace/
├── ShellToolApp.kt              # Application：初始化配置与数据库
├── MainActivity.kt              # 单 Activity + Navigation（chat / settings）
├── data/
│   ├── AppPreferences.kt        # host / port / 访问验证码
│   ├── HttpClientProvider.kt    # OkHttp 客户端（普通 / 流式）
│   ├── api/ShellToolClient.kt   # /chat/stream SSE + /interject(+status) + /health
│   ├── db/                      # Room：AppDatabase / MessageDao / SessionDao
│   └── model/                   # Message / ChatSession
├── engine/ChatEngine.kt         # 事件流 → 本地消息映射与落库
└── ui/
    ├── chat/                    # ChatScreen / ChatViewModel / 工具卡
    ├── settings/SettingsScreen.kt
    └── theme/                   # Compose 主题与设计令牌
```

## 事件映射

服务端 `/chat/stream` 只发送「变化的数据」，客户端自行组织展示：

| 事件 | 处理 |
|------|------|
| `start` / `done` | 流开始与正常结束（客户端以流关闭为准，不单独处理） |
| `content` / `reasoning` | 增量拼接，流式渲染为正文 / 深度思考 |
| `tool_call` / `tool_result` | 聚合成工具调用卡片并落库 |
| `continuing` | 工具轮边界，落一轮 assistant(tool_calls) + tool 结果 |
| `session` | `action` 为 `new`/`resume`/`saved`，`id` 存进会话；后续消息用它发 `-s` |
| `turn` | 本轮 id：记下来用于中途插话（收到即代表服务端支持插话） |
| `interject` | 插话已进上下文（回执另有 HTTP 返回，界面以它为准） |
| `usage` | 累计 token / 费用 / 余额写入会话；带 `context_used`/`context_limit`/`context_percent` 时一并记录，底部显示上下文水位 |
| `warning` | 服务端告警（水位、限流重试、工具轮数、后台任务回注），走提示条 |
| `handoff` | 上下文压缩后的交接文档已注入（`chars` 字符），提示本轮按新会话继续 |
| `log` | 非对话动作的输出文本（列会话 / 列技能 / 只开新会话），落一条消息展示 |
| `question` / `memory` / `tool_round` / `search` / `db` / `config` / `reasoning_header` | 终端渲染用的辅助事件，手机端不需要，忽略 |
| `error` | 提示错误（带 `code` 时一起显示） |

> 服务端返回 400 时客户端直接透出 `error` 字段原话；401 会翻成「缺验证码 / 验证码不对」的操作提示。

## 服务端会话绑定

不带 `-n` / `-s` 时，服务端用的是它自己的**全局「当前会话」**——手机发一轮、电脑再发一轮，
上下文就串了。所以客户端收到 `session` 事件后把 `id` 存进本地会话，之后每条消息都带
`args: ["-s", "<id>"]`。

如果服务端换了机器、清过库，这个 id 会失效（返回「会话 xxx 不存在」）：客户端清掉它，
自动改用 `-n` 重开一轮并重发本次问题，不用手动去设置里折腾。

## 中途插话

一轮还在跑时，输入框依然可以打字，发出去的行为是「能插就插，插不了排后面」：

1. 客户端把话 `POST /interject`（`Authorization: Bearer <code>`，带本轮 `turn_id` 与
   服务端 `session`，Python 版靠后者兜底找轮次）；
2. 服务端等这一轮走到**工具边界**（一批工具结果刚回来、下一次请求还没发）才把话作为
   user 消息插进上下文，所以 HTTP 最多可能等 `INTERJECT_GRACE`（默认 20 秒）；
3. 返回 `injected` → 这句话已进本轮，模型下一步就会照新要求走；
4. 返回 `timeout` / `expired` / `idle`，或服务端根本没有这个接口（旧版）→ 这句话排进
   本地队列，等本轮结束后作为**新一轮的问题**自动发出，不丢。

设置页「保存并测试」会顺带查 `GET /interject/status`，回执里直接说明这端支不支持插话、
最多等几秒（`grace`）；没这个接口就是旧版服务端，界面照旧走排队。

这句话无论是插进去还是排队，都会**立刻**落本地库显示在聊天里，插进去的那条带「插话」标签。

## License

MIT
