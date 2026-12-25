# LingoFuse-kotlinAgent

> **Z-series open-source navigation**: this project is part of the Z-series open-source ecosystem. Project entry [github.com/PassByYou888/Z-AgentHub](https://github.com/PassByYou888/Z-AgentHub) · Capability and download overview [zpascal.net](https://zpascal.net/) · Desktop workbench [Z-Studio](https://zpascal.net/zstudio.html) · GitHub [@PassByYou888](https://github.com/PassByYou888) · Feedback [Issues](https://github.com/PassByYou888/LingoFuse-kotlinAgent/issues)

> Chinese version: [readme_zh.md](readme_zh.md) | English version: [readme.md](readme.md)

Official **Kotlin/JVM** client for the unified **Z-AgentHub** LingoFuse JSON protocol. It connects to `ipc:z_agenthub` / `ZAgentHub` by default and exposes typed Kotlin APIs for sessions, chat, tools, health checks, capability manifests and raw API calls.

- Language: Kotlin/JVM 2.x (verified with Kotlin 2.4.21, JDK 26.0.2)
- Transport: vendored LingoFuse Kotlin binding over the JDK FFM API
- Protocol: Z-AgentHub 1.1.x (22 APIs / 21 tools)
- Dependencies: Kotlin standard library only — no Jackson, JNA, Gradle or Maven

<!-- z-agenthub-language-fit-start -->

## Kotlin: one Agent entry point from Android to the JVM

A Kotlin team often has two faces: a mobile app where every tap matters, and a JVM service where long tasks run. Sharing one client contract means an Agent action started on a phone can be continued, inspected and finished on the server.

### What the Kotlin client makes possible

- Call Z-AgentHub from Android or JVM with a typed Kotlin API and a vendored FFM binding; no Jackson, JNA or build-system sprawl is required.
- Let the Hub own models and session state while Kotlin owns lifecycle-aware UI and coroutine-friendly backend tasks.
- Hand a task from a phone session to a JVM tool, then surface the result as a notification or an updated screen without a second protocol.

### A phone action continuing through a JVM tool

```mermaid
flowchart LR
    Tap["User taps in Android app"] --> Client["ZAgentHubClient"]
    Client --> Hub["Z-AgentHub session"]
    Hub --> Jvm["Kotlin/JVM tool provider"]
    Jvm --> Job["Long task or data lookup"]
    Job --> Hub
    Hub --> UI["Coroutine updates UI or notification"]
```

### Where mobile and JVM work collide

- Coroutine cancellation, null-safety and main-thread rules are easy to miss, and generated code often ignores all three.
- Android lifecycle changes can drop a request halfway through, while JVM batch jobs need their own retry story.
- Adding a heavyweight JSON stack just to call one Agent endpoint makes a small client expensive to ship.

### Kotlin moment: common bug and guardrail

| Moment | Common bug | Kotlin guardrail |
| --- | --- | --- |
| Leave a screen | Request keeps running | Cancellation follows lifecycle |
| Parse response | Nullable field crashes | Typed Kotlin access |
| Long JVM task | Blocking call stalls work | Coroutine-safe tool boundary |

Z-AgentHub owns reasoning, sessions and orchestration; this repository ships the Kotlin/JVM client, probe and transport binding. Android and JVM code stay small, typed and lifecycle-aware.

---

## Architecture

```mermaid
flowchart LR
  App["Kotlin application"] --> Client["ZAgentHubClient"]
  Client --> Opts["Options / token"]
  Client --> Transport["Transport interface"]
  Transport --> Real["LingoFuseTransport"]
  Real --> Binding["Vendored LingoFuse Kotlin binding"]
  Binding --> LF["LingoFuse IPC runtime"]
  LF --> Hub["Z-AgentHub"]
  Hub --> Caps["Sessions / chat / tools"]
  Client -. unit tests .-> Fake["Mock transport"]
```

This client uses exactly the same endpoint and JSON envelopes as the official Pascal, C++, C#, TypeScript, Go, Rust, Java, Python, Ruby, Dart, Nim, Elixir, Julia and Zig clients. Multiple language clients can share one Hub and the same session store.

## Request flow

```mermaid
sequenceDiagram
    participant App as Kotlin app
    participant C as ZAgentHubClient
    participant T as LingoFuseTransport
    participant L as LingoFuse runtime
    participant H as Z-AgentHub
    App->>C: createSession(title, agent)
    C->>C: inject token and build JSON
    C->>T: call(api, payload, timeoutMs)
    T->>L: write JSON + NUL and call target app
    L->>H: ipc:z_agenthub request
    H-->>L: JSON envelope ok/data/error
    L-->>T: NUL-terminated response text
    T-->>C: parsed JsonValue
    C->>C: check ok, unwrap data, decode
    C-->>App: Session
```

## Connection lifecycle

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Connected: connect (prepare + prepareDone)
    Connected --> Connected: callRaw / chat / session calls
    Connected --> Closed: close (clear events, exit, shutdown)
    Closed --> [*]
```

## Requirements

| Component | Requirement |
| --- | --- |
| JDK | 22+ (FFM API final; verified 26.0.2) |
| Kotlin compiler | 2.x (verified with 2.4.21) |
| Runtime | LingoFuse x64 runtime DLL on `PATH` |
| Build deps | Kotlin standard library only |
| Target | Verified on Windows x64 |

`build.ps1` resolves `kotlinc` from `-Kotlinc`, `KOTLIN_HOME` or `PATH`, copies `kotlin-stdlib.jar` into `build/libs`, compiles main and test sources, and runs the protocol self-test. Building and unit tests do not load the runtime DLL; real IPC requires the directory containing `LingoFuse64.dll` on `PATH`.

## Build and test

```powershell
.\build.ps1 -Kotlinc "<kotlin-home>\bin\kotlinc.bat"
.\build.ps1 -Clean
```

If `kotlinc` is on `PATH` or `KOTLIN_HOME` is set, `-Kotlinc` can be omitted. `build.ps1` runs the plain-Kotlin `ProtocolSelfTest` automatically after compiling.

## Quick start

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
        val reply = client.chat("Summarize the current task", ZAgentHubClient.ChatOptions(sessionId = session.id))
        println(reply.answer)
        client.deleteSession(session.id)
    } finally {
        client.close()
    }
}
```

Enable token authentication when required:

```kotlin
val client = ZAgentHubClient(ZAgentHubClient.Options(token = "your-token"))
```

The client injects the configured token unless the request payload already contains a `token` field.

## Client API

| Capability | Kotlin API | Verified by |
| --- | --- | --- |
| Service discovery | `serviceInfo()` | Real IPC |
| Health check | `health()` | Real IPC |
| Capability manifest | `manifest()` | Real IPC |
| Tool catalog | `tools()` | Real IPC |
| Create and list sessions | `createSession()`, `listSessions()` | Real IPC |
| Read and delete session | `getSession()`, `deleteSession()` | Shared session |
| Chat | `chat()`, `ChatOptions` | Unit tests |
| Raw API call | `callRaw()` | Unit tests |
| Token auth | `Options.token` | Unit tests |
| Error model | `ApiException` | Unit tests |

Business responses must contain a boolean `ok` field; `data` is unwrapped. `service_info` returns the service object directly. Failures raise `ZAgentHubClient.ApiException` with `api`, `code`, `status` and `payload` fields.

Common error codes: `INVALID_ARGUMENT`, `INVALID_RESPONSE`, `API_ERROR`, `CONNECT_FAILED`, `CALL_FAILED`, `CALL_TIMEOUT`.

## Transport abstraction and modules

```mermaid
flowchart TD
  Client["ZAgentHubClient"] --> CallRaw["callRaw"]
  CallRaw --> Transport["Transport.call"]
  Transport --> LF["LingoFuseTransport"]
  LF --> Framework["lingofuse.Framework"]
  Framework --> Handle["lingofuse.DataHandle"]
  Handle --> IO["LfIo.writeJson / readString"]
  IO --> Runtime["LingoFuse64.dll"]
  Client --> Decode["ok/data validation + typed decode"]
```

| Module | Responsibility |
| --- | --- |
| `z_agenthub/ZAgentHubClient.kt` | Client, models, transport and LF bridge |
| `z_agenthub/ZAgentHubProbe.kt` | Interop probe CLI |
| `lingofuse/` | Vendored upstream LingoFuse Kotlin binding |
| `z_agenthub/ProtocolSelfTest.kt` | Runtime-free protocol self-test |

## Probe

```powershell
java --enable-native-access=ALL-UNNAMED -cp "build/classes;build/libs/kotlin-stdlib.jar" z_agenthub.ZAgentHubProbe --title "Kotlin Probe" --keep-session
java --enable-native-access=ALL-UNNAMED -cp "build/classes;build/libs/kotlin-stdlib.jar" z_agenthub.ZAgentHubProbe --session sess_xxx --delete-session
```

Options: `--endpoint`, `--app`, `--token`, `--timeout`, `--session`, `--title`, `--keep-session`, `--delete-session`, `--chat`, `--help`.

Environment defaults: `Z_AGENTHUB_ENDPOINT`, `Z_AGENTHUB_APP`, `Z_AGENTHUB_TOKEN`, `Z_AGENTHUB_SESSION`. Ensure the directory containing `LingoFuse64.dll` is on `PATH` before running the real IPC probe.

The probe prints a compact JSON line with `service`, `version`, `apis_count`, `health_ok`, `manifest_kind`, `tools_count`, `session_id`, `session_ok`, `list_count`, `list_contains_session`, `roundtrip` and related fields. The native runtime may print a startup line such as `Quiet = True` before the JSON, so scripts should parse the last line beginning with `{`.

## Interoperability validation

- 8 plain-Kotlin protocol tests passed with the built-in mock transport.
- Real IPC to Z-AgentHub 1.1.1: 22 APIs, 21 tools, `health_ok = true`.
- Probe session `sess_f7af4344bf65` completed create, read, list and delete.
- Shared session `sess_9457dd16ee03`: Kotlin created and kept it, Go joined and read it, then Kotlin read and deleted it.

Official clients cover Pascal v1/v3, C++, C#/.NET, TypeScript, Go, Rust, Java, Python, Ruby, Dart, Nim, Elixir, Julia, Zig and Kotlin.

## Layout

```text
LingoFuse-kotlinAgent/
├─ build.ps1                       Build and self-test script
├─ src/main/kotlin/z_agenthub/     Client and probe
├─ src/main/kotlin/lingofuse/      Vendored upstream binding
├─ src/test/kotlin/z_agenthub/     Protocol self-test
├─ README.md / README_zh.md        Documentation
├─ THIRD_PARTY_NOTICES.md          Third-party notices
└─ LICENSE                         MIT License
```

## License

MIT. See [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Licensing and legal risk self-assessment checklist

> This checklist is an engineering self-assessment. It is not legal advice and does not warrant clean title; read the root `LICENSE`, `THIRD_PARTY_NOTICES.md` and `LICENSES/` before use or distribution.

- **Root license**: MIT (see the root `LICENSE`); third-party components (if any) retain their own licenses.
- **Source redistribution**: keep the root `LICENSE`, copyright notices, source-file headers and third-party license notices; when modifying third-party files, keep the original notices and state the changes.
- **Binary and model distribution**: ship this repository's license and third-party notices with the package; if Release assets contain third-party libraries or models, attach their full license texts and attribution as required upstream.
- **Commercial / closed-source distribution**: you may use the original parts after retaining the copyright and license notices; if GPL/LGPL/proprietary third-party files are included, check their obligations item by item and replace them or obtain a license first.
- **Patents and standards**: where codecs, algorithms, models or industry standards are involved, the repository license grants no patent license; perform your own FTO / patent assessment before commercial distribution.
- **No warranty**: the software is provided "as is", without warranties of merchantability, fitness for a particular purpose or non-infringement; use at your own risk.
- **Conclusion**: if you cannot accept any residual risk above, replace the relevant components, obtain a license, or stop using or distributing the project.
