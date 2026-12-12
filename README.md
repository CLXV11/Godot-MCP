<div align="center">

<img src="app/src/main/res/drawable/img_godot_mcp_icon.png" width="84" height="84" alt="Godot MCP App Icon" />

# Godot MCP

**Native Android AI Agent Controller & JSON-RPC 2.0 Bridge for Godot 4**

[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![Android API](https://img.shields.io/badge/Android-SDK%2024--36-3DDC84?style=flat-square&logo=android&logoColor=white)](app/build.gradle.kts)
[![Godot 4](https://img.shields.io/badge/Godot%204-Plugin%20v0.4.0-478CBF?style=flat-square&logo=godotengine&logoColor=white)](addons/godot_mcp_android/plugin.cfg)
[![Firebase AI Logic](https://img.shields.io/badge/Firebase-AI%20Logic-DD2C00?style=flat-square&logo=firebase&logoColor=white)](app/src/main/java/com/example/ai/GeminiThinkingClient.kt)
[![GitHub Actions](https://img.shields.io/badge/CI-APK%20Build-2088FF?style=flat-square&logo=githubactions&logoColor=white)](.github/workflows/build-apk.yml)

</div>

---

Godot MCP replaces raw terminal loops on Android with a neutral matte-obsidian Jetpack Compose controller paired with the **Godot MCP Android (`v0.4.0`)** editor plugin. It connects directly to a local or ADB-tunneled Godot 4 MCP server over HTTP/JSON-RPC 2.0 (`22` built-in scene, script, filesystem, and diagnostic tools) and runs an autonomous, persistent multi-turn agent loop across OpenAI-compatible endpoints, Anthropic Messages, and Firebase AI Logic—with multimodal image/file attachments, live session history, and foreground background execution.

---

## Architecture & Data Flow

```mermaid
flowchart LR
    UI["Compose UI\nConsole, Drawer & Settings"] --> VM["AgentViewModel\nLifecycle State Bridge"]
    VM --> Engine["AgentEngine\nProcess-Scoped Singleton"]
    Engine <--> Store["ChatHistoryRepository & SettingsRepository\nAtomic Sessions & DataStore"]
    Engine <--> Media["AttachmentProcessor\nPhoto Picker & 100 MB SAF Staging"]
    Engine <--> FGS["AgentBackgroundService\nForeground dataSync + Notification"]
    Engine --> Runner["AgentLoopRunner\nLoop, Findings & ToolFailureTracker"]
    Runner --> Memory["ConversationMemoryBuilder\n& ContextBudgetManager"]
    Memory --> OpenAI["OpenAiLlmClient\n/chat/completions + thought_signature"]
    Memory --> Claude["AnthropicLlmClient\n/v1/messages + thinking"]
    Memory --> Gemini["GeminiThinkingClient\nFirebase AI Logic + ThinkingLevel"]
    OpenAI --> Rotator["HttpClients\nMulti-Key Rotation & 429 Backoff"]
    Claude --> Rotator
    Runner --> MCP["McpJsonRpcClient\nJSON-RPC 2.0 + Session Recovery"]
    MCP <-->|http://127.0.0.1:8765| Godot["Godot 4 MCP Server\ntools/list · tools/call"]
```

---

## Technical Highlights

| Subsystem | Implementation | Source |
| :--- | :--- | :--- |
| **Background Execution** | Process-scoped `AgentEngine` paired with an Android `dataSync` foreground service (`AgentBackgroundService`) featuring live step progress notifications, Android 13+ permission handling, and an inline Stop action | [`AgentBackgroundService.kt`](app/src/main/java/com/example/service/AgentBackgroundService.kt) |
| **Multi-Turn Memory** | `ConversationMemoryBuilder` reconstructs prior prompts, tool diagnostics, and assistant responses into multi-turn provider history while `ChatHistoryRepository` persists sessions atomically with live drawer search | [`ConversationMemoryBuilder.kt`](app/src/main/java/com/example/service/ConversationMemoryBuilder.kt) |
| **Failure Circuit Breaker** | `ToolFailureTracker` tracks consecutive and repeated MCP tool errors, stopping the loop cleanly after at most 1 retry (2 failures) while preserving any `collectedFindings` already gathered | [`ToolFailureTracker.kt`](app/src/main/java/com/example/model/ToolFailureTracker.kt) |
| **Multimodal Attachments** | Unified `+` composer menu supporting zero-permission Photo Picker (`PickMultipleVisualMedia`, max 5 images) and SAF (`OpenMultipleDocuments`, max 100 MB per file), formatted natively for OpenAI, Anthropic, and Gemini | [`AttachmentProcessor.kt`](app/src/main/java/com/example/data/AttachmentProcessor.kt) |
| **MCP Transport** | JSON-RPC 2.0 `initialize`, `tools/list`, and `tools/call` with `Mcp-Session-Id` lifecycle and automatic recovery on stale-session errors | [`McpJsonRpcClient.kt`](app/src/main/java/com/example/network/McpJsonRpcClient.kt) |
| **Context Budget** | Sliding window keeping System Prompt + Initial Task + last `N` turns (soft cap `24,000` chars) and pure-Kotlin JSON whitespace compaction + `[truncated]` cap | [`ContextBudgetManager.kt`](app/src/main/java/com/example/network/ContextBudgetManager.kt) |
| **Multi-Key Rotation** | Multi-line API key input rotating automatically to the next key on HTTP `429` before falling back to `Retry-After` / `retryDelay` exponential backoff | [`HttpClients.kt`](app/src/main/java/com/example/network/HttpClients.kt) |
| **Thinking Signatures** | Preserves OpenAI `extra_content.google.thought_signature` on `tool_calls` and Anthropic raw `thinking` / `redacted_thinking` blocks on `tool_use` replays | [`OpenAiLlmClient.kt`](app/src/main/java/com/example/network/OpenAiLlmClient.kt) |
| **Capability Gating** | `ModelCapabilityInspector` exposes and transmits `reasoning_effort`, Anthropic `thinking.budget_tokens`, or `ThinkingLevel` strictly for models that support them | [`ProviderCatalog.kt`](app/src/main/java/com/example/model/ProviderCatalog.kt) |
| **Live Key Discovery** | Detects unambiguous key prefixes (`sk-ant-`, `gsk_`, `sk-or-`, `xai-`, `AIza`, `sk-proj-`, Zhipu format) and probes live `/models` endpoints across mirrors | [`OpenAiLlmClient.kt`](app/src/main/java/com/example/network/OpenAiLlmClient.kt) |
| **Matte Obsidian UI** | Neutral `#121213` canvas, borderless assistant responses, Copy / Edit-and-Resend user message bubbles, two-row `26.dp` composer with MCP capsule, and grouped `20.dp` Settings cards | [`AgentConsoleScreen.kt`](app/src/main/java/com/example/ui/screens/AgentConsoleScreen.kt) |
| **Instant Cold Start** | Window splash background synced to `#121213` with non-blocking background Firebase App Check initialization off the main thread | [`AppCheckInitializer.kt`](app/src/main/java/com/example/firebase/AppCheckInitializer.kt) |
| **Strict EN / AR Locale** | Dedicated language switcher in Settings with isolated English/Arabic string tables, accurate Arabic singular/dual/plural/11+ counters, and automatic RTL/LTR layout adaptation | [`AppStrings.kt`](app/src/main/java/com/example/ui/i18n/AppStrings.kt) |

---

## Supported Providers & Protocols

All 13 provider presets are accessible through a unified searchable modal picker in Settings:

| Provider | Protocol | Default Endpoint | Key Prefix / Notes |
| :--- | :--- | :--- | :--- |
| **OpenAI** | `OPENAI_COMPATIBLE` | `https://api.openai.com/v1` | `sk-proj-` / `reasoning_effort` on `o1`, `o3`, `o4`, `gpt-5` |
| **Claude (Anthropic)** | `ANTHROPIC_MESSAGES` | `https://api.anthropic.com/v1` | `sk-ant-` / native `/v1/messages` & `thinking.budget_tokens` |
| **Groq** | `OPENAI_COMPATIBLE` | `https://api.groq.com/openai/v1` | `gsk_` / `reasoning_effort` on `qwen3` and `gpt-oss` |
| **DeepSeek** | `OPENAI_COMPATIBLE` | `https://api.deepseek.com` | Live `/models` probe for shared `sk-` keys |
| **Qwen (DashScope)** | `OPENAI_COMPATIBLE` | `https://dashscope-intl.aliyuncs.com/compatible-mode/v1` | Includes CN mirror fallback |
| **GLM (Zhipu AI)** | `OPENAI_COMPATIBLE` | `https://open.bigmodel.cn/api/paas/v4` | Auto-detected `<hex>.<secret>` key format |
| **Kimi (Moonshot)** | `OPENAI_COMPATIBLE` | `https://api.moonshot.ai/v1` | Includes `.cn` mirror fallback |
| **OpenRouter** | `OPENAI_COMPATIBLE` | `https://openrouter.ai/api/v1` | `sk-or-` |
| **Mistral AI** | `OPENAI_COMPATIBLE` | `https://api.mistral.ai/v1` | Live `/models` discovery |
| **xAI (Grok)** | `OPENAI_COMPATIBLE` | `https://api.x.ai/v1` | `xai-` / `reasoning_effort` on `grok-3-mini` |
| **Gemini (API Key)** | `OPENAI_COMPATIBLE` | `https://generativelanguage.googleapis.com/v1beta/openai` | `AIza` / preserves `thought_signature` |
| **Gemini 4 Carbon** | `GEMINI_HIGH_THINKING` | Firebase AI Logic | Zero API key required; optional pre-execution planning |
| **Custom / Ollama** | `OPENAI_COMPATIBLE` | `http://127.0.0.1:11434/v1` | Local or self-hosted OpenAI-compatible servers |

---

## Repository Structure

```text
.
├── .github/workflows/build-apk.yml       # CI pipeline: unit tests + debug APK artifact
├── addons/godot_mcp_android/             # Godot 4 Editor Plugin (v0.4.0, 22 MCP tools, HTTP :8765 / WS :8766)
├── docs/release/                         # Vector release banners, architecture blueprint, and module icons
├── app/
│   ├── build.gradle.kts                  # AGP 9.1.1, Compose BOM, DataStore, OkHttp, Firebase AI
│   └── src/
│       ├── main/java/com/example/
│       │   ├── ai/                       # GeminiThinkingClient (Firebase AI Logic + fallback)
│       │   ├── data/                     # SettingsRepository, ChatHistoryRepository, AttachmentProcessor
│       │   ├── firebase/                 # Non-blocking App Check initialization
│       │   ├── model/                    # AgentModels, ChatModels, ProviderCatalog, ToolFailureTracker
│       │   ├── network/                  # McpJsonRpcClient, OpenAiLlmClient, AnthropicLlmClient,
│       │   │                             # HttpClients (429 key rotation), ContextBudgetManager
│       │   ├── service/                  # AgentEngine, AgentLoopRunner, ConversationMemoryBuilder,
│       │   │                             # AgentBackgroundService (dataSync foreground service)
│       │   ├── ui/
│       │   │   ├── components/           # AgentTopBar, ChatHistoryDrawer, InputDockComponents,
│       │   │   │                         # StepCard, ToolsPanel
│       │   │   ├── i18n/                 # Strict English & Arabic string resources + plural grammar
│       │   │   ├── screens/              # AgentConsoleScreen, SettingsScreen, SettingsComponents
│       │   │   └── theme/                # Neutral matte obsidian palette, shapes, typography
│       │   ├── viewmodel/                # AgentViewModel (UI lifecycle bridge to AgentEngine)
│       │   └── MainActivity.kt           # Edge-to-edge host + instant splash handoff
│       └── test/java/com/example/        # BridgeNetworkUnitTest, ExampleUnitTest, ExampleRobolectricTest
├── godot_mcp_android_v0.4.0.zip          # Ready-to-install Godot 4 plugin archive
├── gradle/libs.versions.toml             # Centralized dependency catalog
└── .env.example                          # Secrets Gradle Plugin template
```

---

## Connecting to Godot 4 MCP

1. **Install the Editor Plugin (`v0.4.0`):** Copy `addons/godot_mcp_android/` (or extract `godot_mcp_android_v0.4.0.zip`) into your Godot `4.0 – 4.8` project's `res://addons/godot_mcp_android` directory and enable **Godot MCP Android** in **Project -> Project Settings -> Plugins**.
   - Default HTTP JSON-RPC endpoint: `http://127.0.0.1:8765` (`POST /` or `POST /rpc`, `GET /health`)
   - Companion WebSocket server: `ws://127.0.0.1:8766`
   - Built-in dock updater checks `CLXV11/Godot-MCP` releases for `godot_mcp_android_*.zip`.
2. **Bridge Connection:**
   - **Godot 4 running on the same Android device:** Keep the default `http://127.0.0.1:8765` in Settings.
   - **Godot 4 running on desktop / workstation:** Forward port `8765` to your Android device over ADB:

```bash
adb reverse tcp:8765 tcp:8765
```

3. **Configure Provider & Verify:**
   - Open **Settings** inside the app and verify **Godot MCP URL** is set to `http://127.0.0.1:8765`.
   - Tap the provider row under **Connection** to select a provider, paste one or more API keys (one per line for automatic `429` rotation), and tap **Verify & Load Models**.
   - Tap **Test Connection** to verify both Godot `tools/list` discovery (`22` tools) and the selected LLM endpoint before running prompts.

---

## Build, Testing & CI

### Run JVM Unit Tests

```bash
./gradlew :app:testDebugUnitTest --tests "com.example.BridgeNetworkUnitTest" --tests "com.example.ExampleUnitTest"
```

### Build Debug APK Locally

Ensure `.env` exists (copy from `.env.example`) before assembling:

```bash
cp -n .env.example .env
./gradlew :app:assembleDebug
```

Output APK path: `app/build/outputs/apk/debug/app-debug.apk` (`applicationId = com.aistudio.godotmcp.x7k9m2`).

### GitHub Actions Workflow

Every push or pull request targeting `main` or `master` (as well as manual `workflow_dispatch`) triggers [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml), which:

1. Decodes `debug.keystore` (or generates an ephemeral CI debug keystore if absent).
2. Runs the JVM unit test suite (`BridgeNetworkUnitTest`, `ExampleUnitTest`).
3. Assembles `:app:assembleDebug` and uploads `godot-mcp-debug-apk` as a workflow artifact.

---

## Credits & Acknowledgements

- The bundled **`addons/godot_mcp_android`** (`v0.4.0`) Godot editor plugin is built upon and extended from the original **[`godot-mcp-android`](https://github.com/GeorgeMee/godot-mcp-android)** project created by **[@GeorgeMee](https://github.com/GeorgeMee)** (upgraded from `v0.3.2` with Godot `4.0 – 4.8` hardening, expanded tool coverage, and `CLXV11/Godot-MCP` integration).

---

## Security Hardening

### Local MCP connection

- The HTTP MCP listener binds to loopback only (127.0.0.1). LAN and public bind addresses are rejected.
- HTTP requests require a per-editor, cryptographically random 256-bit bearer token. The token is stored in the local Godot Editor Settings, not in the project repository.
- In the Godot MCP dock, use **Copy Authenticated HTTP URL** and paste the copied value into the Android app's **Settings → MCP URL** field. The URL contains a private local credential in its fragment. Do not publish it, put it in screenshots, or commit it.
- Requests from non-loopback browser Origins and non-loopback Host headers are rejected. CORS is not used as authentication; the bearer token is required independently.
- The app strips the URL fragment before making the HTTP request and sends the credential as an Authorization: Bearer header.

### High-risk capabilities

- execute_script is disabled by default. Enable **Allow GDScript execution through MCP** only when the connected client is trusted. It permits code execution inside the Godot editor process.
- WebSocket transport is disabled by default. It currently has no bearer-token authentication; enabling it is a deliberate local-only compatibility choice and is not recommended while browsing untrusted websites.
- The app disables Android backup and denies cleartext traffic except for the configured loopback endpoints. External provider APIs must use HTTPS.

### Plugin updates

- Automatic release updates must come from the official GitHub HTTPS release host and include a GitHub SHA-256 asset digest. The downloaded ZIP is hashed before installation.
- ZIP entries are checked for absolute paths, traversal, Windows path syntax, and unexpected paths. The installer caps the number and aggregate size of plugin files, stages files before installation, and preserves the previous file if a replacement fails.
- Manually selected ZIP files receive path and size validation but cannot be authenticated against a GitHub release digest. Install only archives from a source you trust.

### CI and signed Android releases

The Actions workflow runs all local unit tests and Android lint before building the Debug APK. A version-tag build can additionally create a signed Release APK when these repository Actions secrets are configured:

- RELEASE_KEYSTORE_BASE64: base64-encoded upload keystore.
- RELEASE_STORE_PASSWORD: keystore password.
- RELEASE_KEY_PASSWORD: key password.

The keystore must contain the upload alias expected by app/build.gradle.kts. Keep the keystore and passwords outside Git. Without all three secrets, the signed Release job is skipped; CI does not silently create a new publishing key. The Debug APK is not a production-signed release.

### First connection after upgrading

The new HTTP server requires authentication. Existing Android settings that contain only http://127.0.0.1:8765 will receive HTTP 401 until the authenticated URL is copied from the updated Godot MCP dock and pasted into the app's MCP URL setting.
