<div align="center">

<img src="https://raw.githubusercontent.com/CLXV11/Godot-MCP/main/docs/release/release_banner.svg" width="100%" alt="Godot MCP v1.0.0 Release Banner" />

<br/><br/>

<img src="https://raw.githubusercontent.com/CLXV11/Godot-MCP/main/app/src/main/res/drawable/img_godot_mcp_icon.png" width="76" height="76" alt="Godot MCP Icon" />

### GODOT MCP &nbsp;·&nbsp; v1.0.0

<sub>NATIVE ANDROID AUTONOMOUS AGENT &amp; JSON-RPC 2.0 MCP BRIDGE FOR GODOT 4.0 – 4.8</sub>

<br/>

[![Release](https://img.shields.io/badge/RELEASE-v1.0.0-4D7CFE?style=for-the-badge&logo=github&logoColor=white)](https://github.com/CLXV11/Godot-MCP/releases/tag/v1.0.0)
[![Plugin](https://img.shields.io/badge/GODOT%20PLUGIN-v0.4.0%20(%2022%20TOOLS%20)-478CBF?style=for-the-badge&logo=godotengine&logoColor=white)](https://github.com/CLXV11/Godot-MCP/tree/main/addons/godot_mcp_android)
[![Godot](https://img.shields.io/badge/GODOT-4.0%20--%204.8-478CBF?style=for-the-badge&logo=godotengine&logoColor=white)](https://godotengine.org)
[![Android](https://img.shields.io/badge/ANDROID-API%2024--36-222226?style=for-the-badge&logo=android&logoColor=38C172)](https://github.com/CLXV11/Godot-MCP)
[![Kotlin](https://img.shields.io/badge/KOTLIN-2.4.21-222226?style=for-the-badge&logo=kotlin&logoColor=7F52FF)](https://github.com/CLXV11/Godot-MCP)
[![Compose](https://img.shields.io/badge/COMPOSE-MATERIAL%203-222226?style=for-the-badge&logo=jetpackcompose&logoColor=4D7CFE)](https://github.com/CLXV11/Godot-MCP)

<br/>

<img src="https://raw.githubusercontent.com/CLXV11/Godot-MCP/main/docs/release/divider.svg" width="100%" alt="Divider" />

</div>

> [!IMPORTANT]
> **Production Release (`v1.0.0` / Build `1`) + Bundled Godot Plugin (`v0.4.0`):** Godot MCP pairs a neutral matte-obsidian Jetpack Compose Android controller with the **Godot MCP Android (`v0.4.0`)** editor plugin (`22` built-in MCP tools over HTTP `:8765` and WebSocket `:8766`, verified up to **Godot 4.8.0**) for autonomous scene editing, GDScript authoring, and live diagnostics.

---

## Core Architecture Modules

<table>
  <tr>
    <td width="50%" valign="top">
      <table>
        <tr>
          <td width="48"><img src="https://raw.githubusercontent.com/CLXV11/Godot-MCP/main/docs/release/icons/obsidian_surface.svg" width="36" height="36" alt="Matte Obsidian Workspace"/></td>
          <td><strong>Matte Obsidian Workspace</strong><br/><sub>Compose Material 3 · Zero-Glare System</sub></td>
        </tr>
      </table>
      <p>Calibrated <code>#121213</code> canvas with borderless editorial assistant replies, Copy and Edit-and-Resend user bubbles, a two-row <code>26.dp</code> composer with live MCP capsule, searchable drawer history, and <code>20.dp</code> grouped Settings cards.</p>
    </td>
    <td width="50%" valign="top">
      <table>
        <tr>
          <td width="48"><img src="https://raw.githubusercontent.com/CLXV11/Godot-MCP/main/docs/release/icons/background_daemon.svg" width="36" height="36" alt="Persistent Foreground Engine"/></td>
          <td><strong>Persistent Foreground Engine</strong><br/><sub>AgentEngine · dataSync FGS</sub></td>
        </tr>
      </table>
      <p>Decoupled process-scoped singleton paired with <code>AgentBackgroundService</code> so multi-step loops continue running reliably off-screen with real-time step notifications and an inline Stop action.</p>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <table>
        <tr>
          <td width="48"><img src="https://raw.githubusercontent.com/CLXV11/Godot-MCP/main/docs/release/icons/circuit_breaker.svg" width="36" height="36" alt="Tool Failure Circuit Breaker"/></td>
          <td><strong>Tool Failure Circuit Breaker</strong><br/><sub>ToolFailureTracker · Partial Recovery</sub></td>
        </tr>
      </table>
      <p>Monitors consecutive and repeated MCP tool errors, halts infinite retry loops cleanly after at most one retry, reports the exact failure payload transparently, and preserves all previously collected diagnostic findings.</p>
    </td>
    <td width="50%" valign="top">
      <table>
        <tr>
          <td width="48"><img src="https://raw.githubusercontent.com/CLXV11/Godot-MCP/main/docs/release/icons/multimodal_vision.svg" width="36" height="36" alt="Multimodal Vision and SAF Staging"/></td>
          <td><strong>Multimodal Vision &amp; SAF Staging</strong><br/><sub>Photo Picker · 100 MB Documents</sub></td>
        </tr>
      </table>
      <p>Unified <code>+</code> composer menu integrating zero-permission Android Photo Picker (up to 5 images) and Storage Access Framework file staging (up to 100 MB per file) encoded natively for OpenAI, Anthropic, and Gemini.</p>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <table>
        <tr>
          <td width="48"><img src="https://raw.githubusercontent.com/CLXV11/Godot-MCP/main/docs/release/icons/context_window.svg" width="36" height="36" alt="Multi-Turn Memory and Budgeter"/></td>
          <td><strong>Multi-Turn Memory &amp; Budgeter</strong><br/><sub>ConversationMemoryBuilder · Atomic Store</sub></td>
        </tr>
      </table>
      <p>Atomic local session persistence with instant sidebar search alongside a sliding-window context budgeter that preserves prior turns, system directives, and minified JSON tool outputs without token bloat.</p>
    </td>
    <td width="50%" valign="top">
      <table>
        <tr>
          <td width="48"><img src="https://raw.githubusercontent.com/CLXV11/Godot-MCP/main/docs/release/icons/key_vault.svg" width="36" height="36" alt="Multi-Key Rotation and Discovery"/></td>
          <td><strong>Multi-Key Rotation &amp; Discovery</strong><br/><sub>HTTP 429 Failover · Thinking Signatures</sub></td>
        </tr>
      </table>
      <p>Automatic key-format detection, live <code>/models</code> endpoint probing, multi-line key rotation on HTTP <code>429</code> with exponential backoff, and full preservation of Gemini <code>thought_signature</code> and Anthropic <code>thinking</code> blocks.</p>
    </td>
  </tr>
</table>

<div align="center">
<img src="https://raw.githubusercontent.com/CLXV11/Godot-MCP/main/docs/release/divider.svg" width="100%" alt="Divider" />
</div>

## Bundled Godot 4.0 – 4.8 Editor Plugin (`v0.4.0`)

- **Transport & Protocol:** Non-blocking HTTP JSON-RPC (`127.0.0.1:8765`, `POST /`, `POST /rpc`, `GET /health`) and WebSocket (`ws://127.0.0.1:8766`) implementing MCP `2024-11-05` with query-string routing, `Mcp-Session-Id` CORS headers, and non-disruptive focus recovery.
- **22 Built-In Tools:**
  - **Scene:** `get_scene_tree`, `get_scene_summary`, `add_node`, `set_node_property`, `get_node_property`, `remove_node`, `save_scene`, `set_material_color`, `create_platform_or_floor`, `attach_script`
  - **Filesystem & Editor:** `get_project_info`, `list_files`, `read_file`, `write_file`, `edit_file`, `grep`
  - **Diagnostics & Execution:** `scan_filesystem`, `get_resource_uid`, `validate_resource`, `get_editor_log`, `execute_script`, `ping`
- **Stability & Performance Hardening:**
  - Safe serialization for `Node`, `Control`, `Node2D`, `Node3D`, and all Godot `Packed*Array` property types.
  - Fast `list_files` and `grep` skipping `.godot` / `.git` caches, oversized assets, and binary files; O(1)-tail log reading in `get_editor_log`.
  - Safe `append` guard in `write_file`, clean untitled-scene error in `save_scene`, and automatic `Mcp-Session-Id` reset on server URL switches in Android `McpJsonRpcClient`.
- **Built-In Dock Updater:** Checks `CLXV11/Godot-MCP` releases directly for `godot_mcp_android_*.zip` updates.

---

## Execution Topology

<div align="center">
<img src="https://raw.githubusercontent.com/CLXV11/Godot-MCP/main/docs/release/architecture_blueprint.svg" width="100%" alt="Godot MCP System Execution Topology" />
</div>

---

## Protocols & Provider Coverage

<div align="center">

![OpenAI](https://img.shields.io/badge/OpenAI-1B1C20?style=flat-square&logo=openai&logoColor=white)
![Anthropic](https://img.shields.io/badge/Anthropic%20Claude-1B1C20?style=flat-square&logo=anthropic&logoColor=white)
![Gemini](https://img.shields.io/badge/Gemini%20/%20Firebase-1B1C20?style=flat-square&logo=googlegemini&logoColor=4D7CFE)
![Ollama](https://img.shields.io/badge/Ollama%20/%20Local-1B1C20?style=flat-square&logo=ollama&logoColor=white)
![Firebase](https://img.shields.io/badge/Firebase%20AI%20Logic-1B1C20?style=flat-square&logo=firebase&logoColor=F59E0B)
![Godot](https://img.shields.io/badge/Godot%204%20MCP-1B1C20?style=flat-square&logo=godotengine&logoColor=478CBF)
![Gradle](https://img.shields.io/badge/Gradle%209.1.1-1B1C20?style=flat-square&logo=gradle&logoColor=38C172)

</div>

<details>
<summary><strong>Inspect Full 13-Provider Matrix &amp; Reasoning Support</strong></summary>

| Provider | Protocol | Default Base URL | Reasoning / Discovery |
| :--- | :--- | :--- | :--- |
| **OpenAI** | `OPENAI_COMPATIBLE` | `https://api.openai.com/v1` | `reasoning_effort` (`o1`/`o3`/`o4`/`gpt-5`) |
| **Anthropic Claude** | `ANTHROPIC_MESSAGES` | `https://api.anthropic.com/v1` | Native `thinking.budget_tokens` & signature replay |
| **Groq** | `OPENAI_COMPATIBLE` | `https://api.groq.com/openai/v1` | `gsk_` auto-detect + `reasoning_effort` (`qwen3`/`gpt-oss`) |
| **DeepSeek** | `OPENAI_COMPATIBLE` | `https://api.deepseek.com` | Live `/models` discovery (`sk-` probe) |
| **Qwen (DashScope)** | `OPENAI_COMPATIBLE` | `https://dashscope-intl.aliyuncs.com/compatible-mode/v1` | International + CN mirror failover |
| **GLM (Zhipu AI)** | `OPENAI_COMPATIBLE` | `https://open.bigmodel.cn/api/paas/v4` | Auto-detected `<hex>.<secret>` format |
| **Kimi (Moonshot)** | `OPENAI_COMPATIBLE` | `https://api.moonshot.ai/v1` | Global + `.cn` mirror failover |
| **OpenRouter** | `OPENAI_COMPATIBLE` | `https://openrouter.ai/api/v1` | `sk-or-` auto-detect + `/models` |
| **Mistral AI** | `OPENAI_COMPATIBLE` | `https://api.mistral.ai/v1` | Live `/models` discovery |
| **xAI (Grok)** | `OPENAI_COMPATIBLE` | `https://api.x.ai/v1` | `xai-` auto-detect + `grok-3-mini` effort |
| **Gemini (API Key)** | `OPENAI_COMPATIBLE` | `https://generativelanguage.googleapis.com/v1beta/openai` | `AIza` auto-detect + `thought_signature` replay |
| **Gemini 4 Carbon** | `GEMINI_HIGH_THINKING` | Firebase AI Logic | Zero API key + `ThinkingLevel` planning |
| **Custom / Ollama** | `OPENAI_COMPATIBLE` | `http://127.0.0.1:11434/v1` | Local or self-hosted endpoints |

</details>

---

## Release Assets & Quick Start

1. Download **`app-debug.apk`** and install on Android (`minSdk 24` / Android 7.0+).
2. Download **`godot_mcp_android_v0.4.0.zip`**, extract `addons/godot_mcp_android/` into your Godot `4.0 – 4.8` project, and enable **Godot MCP Android** in **Project -> Project Settings -> Plugins**.
3. Connect directly on `http://127.0.0.1:8765` (same Android device) or forward desktop Godot over ADB:

```bash
adb reverse tcp:8765 tcp:8765
```

> [!TIP]
> After connecting, open **Settings** in the app and tap **Test Connection** to confirm all `22` Godot MCP tools and your selected LLM endpoint before running autonomous prompts.

---

## Credits & Acknowledgements

- The bundled **`godot_mcp_android` (`v0.4.0`)** editor plugin builds upon the original **[`godot-mcp-android`](https://github.com/GeorgeMee/godot-mcp-android)** plugin by **[@GeorgeMee](https://github.com/GeorgeMee)**, upgraded and hardened for **Godot 4.0 – 4.8** and direct integration with **Godot MCP**.
