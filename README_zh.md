# LingoFuse-kotlinAgent

> **Z 系开源项目导航**：本项目属于 Z 系开源生态。项目入口 [github.com/PassByYou888/Z-AgentHub](https://github.com/PassByYou888/Z-AgentHub) · 能力与下载总览 [zpascal.net](https://zpascal.net/) · 桌面工作台 [Z-Studio](https://zpascal.net/zstudio.html) · 开源主页 [GitHub @PassByYou888](https://github.com/PassByYou888) · 问题反馈 [Issues](https://github.com/PassByYou888/LingoFuse-kotlinAgent/issues)

> 中文版：[readme_zh.md](readme_zh.md) | English version: [readme.md](readme.md)

**Z-AgentHub** 统一 LingoFuse JSON 协议的官方 **Kotlin/JVM** 客户端。默认连接 `ipc:z_agenthub` / `ZAgentHub`，提供会话、对话、工具目录、健康检查、能力清单与原始 API 调用的类型化 Kotlin 接口。

- 语言：Kotlin/JVM 2.x（实测 Kotlin 2.4.21、JDK 26.0.2）
- 传输：内置 LingoFuse Kotlin 绑定，基于 JDK FFM API
- 协议：Z-AgentHub 1.1.x（22 APIs / 21 tools）
- 依赖：仅 Kotlin 标准库——不需要 Jackson、JNA、Gradle 或 Maven

<!-- z-agenthub-language-fit-start -->

## Kotlin：从 Android 到 JVM 共用同一个 Agent 入口

Kotlin 团队常常有两张脸：一边是每次点击都重要的移动应用，一边是运行长任务的 JVM 服务。共用一套客户端契约，才能让手机上发起的 Agent 动作在服务端继续、被检查并完成。

### Kotlin 客户端能实现什么

- 在 Android 或 JVM 上用类型化 Kotlin API 和内置 FFM 绑定调用 Z-AgentHub，不需要 Jackson、JNA 或复杂构建链。
- 模型与会话状态交给 Hub，Kotlin 守住感知生命周期的 UI 与协程化的后端任务。
- 手机会话把任务交给 JVM 工具，结果以通知或页面更新返回，不需要第二套协议。

### 手机动作如何接到 JVM 工具

```mermaid
flowchart LR
    Tap["用户在 Android 应用点击"] --> Client["ZAgentHubClient"]
    Client --> Hub["Z-AgentHub 会话"]
    Hub --> Jvm["Kotlin/JVM 工具提供者"]
    Jvm --> Job["长任务或数据查询"]
    Job --> Hub
    Hub --> UI["协程更新界面或通知"]
```

### 移动端与 JVM 工作的碰撞点

- 协程取消、空安全和主线程约束很容易漏掉，生成的代码往往三条全踩。
- Android 生命周期切换可能让请求半路丢失，而 JVM 批处理又需要自己的重试逻辑。
- 为了调用一个 Agent 端点引入重型 JSON 栈，会让一个本来很小的客户端变得难发布。

### Kotlin 场景：常见缺陷与护栏

| 场景 | 常见缺陷 | Kotlin 护栏 |
| --- | --- | --- |
| 离开页面 | 请求仍在后台跑 | 取消跟随生命周期 |
| 解析响应 | 可空字段导致崩溃 | 类型化 Kotlin 访问 |
| JVM 长任务 | 阻塞调用卡住工作 | 协程安全的工具边界 |

推理、会话和编排归 Z-AgentHub；本仓库提供 Kotlin/JVM 客户端、探针和传输绑定。Android 与 JVM 代码保持小而类型清晰。

---

## 架构

```mermaid
flowchart LR
  App["Kotlin 应用"] --> Client["ZAgentHubClient"]
  Client --> Opts["Options / token"]
  Client --> Transport["Transport 接口"]
  Transport --> Real["LingoFuseTransport"]
  Real --> Binding["内置 LingoFuse Kotlin 绑定"]
  Binding --> LF["LingoFuse IPC 运行时"]
  LF --> Hub["Z-AgentHub"]
  Hub --> Caps["会话 / 对话 / 工具"]
  Client -. 单元测试 .-> Fake["Mock Transport"]
```

本客户端与官方 Pascal、C++、C#、TypeScript、Go、Rust、Java、Python、Ruby、Dart、Nim、Elixir、Julia、Zig 客户端使用完全相同的端点和 JSON 信封；多语言客户端可以共享同一个 Hub 和同一份会话存储。

## 请求流程

```mermaid
sequenceDiagram
    participant App as Kotlin 应用
    participant C as ZAgentHubClient
    participant T as LingoFuseTransport
    participant L as LingoFuse 运行时
    participant H as Z-AgentHub
    App->>C: createSession(title, agent)
    C->>C: 注入 token 并构造 JSON
    C->>T: call(api, payload, timeoutMs)
    T->>L: 写入 JSON + NUL 并调用目标应用
    L->>H: ipc:z_agenthub 请求
    H-->>L: JSON 信封 ok/data/error
    L-->>T: 以 NUL 结尾的响应文本
    T-->>C: 解析为 JsonValue
    C->>C: 检查 ok、解包 data、类型化解码
    C-->>App: Session
```

## 连接生命周期

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Connected: connect（prepare + prepareDone）
    Connected --> Connected: callRaw / chat / 会话调用
    Connected --> Closed: close（清理事件、退出、关闭）
    Closed --> [*]
```

## 环境要求

| 组件 | 要求 |
| --- | --- |
| JDK | 22 或更高（FFM API 正式版；实测 26.0.2） |
| Kotlin 编译器 | 2.x（实测 2.4.21） |
| 运行时 | `PATH` 中包含 LingoFuse x64 运行时 DLL |
| 构建依赖 | 仅 Kotlin 标准库 |
| 目标平台 | Windows x64 实测通过 |

`build.ps1` 按 `-Kotlinc`、`KOTLIN_HOME`、`PATH` 顺序解析 `kotlinc`，把 `kotlin-stdlib.jar` 复制到 `build/libs`，编译主代码与测试代码并自动运行协议自测。构建和单元测试不加载运行时 DLL；真实 IPC 需要把 `LingoFuse64.dll` 所在目录放到 `PATH`。

## 构建与测试

```powershell
.\build.ps1 -Kotlinc "<kotlin-home>\bin\kotlinc.bat"
.\build.ps1 -Clean
```

若 `kotlinc` 已在 `PATH` 或已设置 `KOTLIN_HOME`，可省略 `-Kotlinc`。`build.ps1` 编译完成后会自动运行纯 Kotlin 的 `ProtocolSelfTest`。

## 快速开始

```kotlin
import z_agenthub.ZAgentHubClient

fun main() {
    val client = ZAgentHubClient(
        ZAgentHubClient.Options(
            endpoint = "ipc:z_agenthub",
            appName = "ZAgentHub",
            timeoutMs = 10_000L,
            token = ""
        )
    )
    try {
        client.connect()
        val info = client.serviceInfo()
        println("${info["name"]} ${info["version"]}")

        val session = client.createSession("kotlin demo", "default")
        val reply = client.chat("总结当前任务", ZAgentHubClient.ChatOptions(sessionId = session.id))
        println(reply.answer)
        client.deleteSession(session.id)
    } finally {
        client.close()
    }
}
```

需要鉴权时：

```kotlin
val client = ZAgentHubClient(ZAgentHubClient.Options(token = "your-token"))
```

客户端会自动注入配置的 token；若调用方请求体中已经带有 `token` 字段，则保留调用方提供的值。

## 客户端 API

| 能力 | Kotlin API | 验证方式 |
| --- | --- | --- |
| 服务发现 | `serviceInfo()` | 真实 IPC |
| 健康检查 | `health()` | 真实 IPC |
| 能力清单 | `manifest()` | 真实 IPC |
| 工具目录 | `tools()` | 真实 IPC |
| 创建与列出会话 | `createSession()`、`listSessions()` | 真实 IPC |
| 读取与删除会话 | `getSession()`、`deleteSession()` | 跨语言共享会话 |
| 对话 | `chat()`、`ChatOptions` | 单元测试 |
| 原始 API 调用 | `callRaw()` | 单元测试 |
| Token 鉴权 | `Options.token` | 单元测试 |
| 错误模型 | `ApiException` | 单元测试 |

业务响应必须带布尔 `ok` 字段，成功后解包 `data`；`service_info` 直接返回服务对象。失败时抛出 `ZAgentHubClient.ApiException`，包含 `api`、`code`、`status`、`payload` 字段。

常见错误码：`INVALID_ARGUMENT`、`INVALID_RESPONSE`、`API_ERROR`、`CONNECT_FAILED`、`CALL_FAILED`、`CALL_TIMEOUT`。

## 传输抽象与模块

```mermaid
flowchart TD
  Client["ZAgentHubClient"] --> CallRaw["callRaw"]
  CallRaw --> Transport["Transport.call"]
  Transport --> LF["LingoFuseTransport"]
  LF --> Framework["lingofuse.Framework"]
  Framework --> Handle["lingofuse.DataHandle"]
  Handle --> IO["LfIo.writeJson / readString"]
  IO --> Runtime["LingoFuse64.dll"]
  Client --> Decode["ok/data 校验 + 类型化解码"]
```

| 模块 | 职责 |
| --- | --- |
| `src/main/kotlin/z_agenthub/ZAgentHubClient.kt` | 客户端、类型模型、传输抽象与 LingoFuse 桥接 |
| `src/main/kotlin/z_agenthub/ZAgentHubProbe.kt` | 跨语言探针 CLI |
| `src/main/kotlin/lingofuse/` | 内置上游 LingoFuse Kotlin 绑定 |
| `src/test/kotlin/z_agenthub/ProtocolSelfTest.kt` | 不依赖运行时的协议自测 |

## 探针

```powershell
java --enable-native-access=ALL-UNNAMED -cp "build/classes;build/libs/kotlin-stdlib.jar" z_agenthub.ZAgentHubProbe --title "Kotlin Probe" --keep-session
java --enable-native-access=ALL-UNNAMED -cp "build/classes;build/libs/kotlin-stdlib.jar" z_agenthub.ZAgentHubProbe --session sess_xxx --delete-session
```

参数：`--endpoint`、`--app`、`--token`、`--timeout`、`--session`、`--title`、`--keep-session`、`--delete-session`、`--chat`、`--help`。

环境变量默认值：`Z_AGENTHUB_ENDPOINT`、`Z_AGENTHUB_APP`、`Z_AGENTHUB_TOKEN`、`Z_AGENTHUB_SESSION`。运行真实 IPC 探针前，确保 `LingoFuse64.dll` 所在目录位于 `PATH`。

探针输出一行紧凑 JSON，包含 `service`、`version`、`apis_count`、`health_ok`、`manifest_kind`、`tools_count`、`session_id`、`session_ok`、`list_count`、`list_contains_session`、`roundtrip` 等字段。原生运行时可能在 JSON 之前打印 `Quiet = True` 之类启动行，脚本解析时应取最后一条以 `{` 开头的行。

## 互通验证

- 8 项纯 Kotlin 协议测试通过（使用内置 Mock Transport）。
- 真实 IPC 连接 Z-AgentHub 1.1.1：22 APIs、21 tools，`health_ok = true`。
- 探针会话 `sess_f7af4344bf65` 完成创建、读取、列出和删除。
- 跨语言共享会话 `sess_9457dd16ee03`：Kotlin 创建并保留，Go 加入并读取，随后 Kotlin 读取并删除。

官方客户端覆盖 Pascal v1/v3、C++、C#/.NET、TypeScript、Go、Rust、Java、Python、Ruby、Dart、Nim、Elixir、Julia、Zig 与 Kotlin。

## 目录结构

```text
LingoFuse-kotlinAgent/
├─ build.ps1                       构建与自测脚本
├─ src/main/kotlin/z_agenthub/     客户端与探针
├─ src/main/kotlin/lingofuse/      内置上游绑定
├─ src/test/kotlin/z_agenthub/     协议自测
├─ README.md / README_zh.md        文档
├─ THIRD_PARTY_NOTICES.md          第三方声明
└─ LICENSE                         MIT 许可证
```

## 许可证

MIT。详见 [LICENSE](LICENSE) 与 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
