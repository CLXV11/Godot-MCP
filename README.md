# Godot MCP

**Native Android AI Agent Controller and MCP Bridge for Godot 4.**

This repository contains the Android companion application for connecting AI-agent workflows to Godot 4 MCP servers and compatible language-model services.

## Project metadata

- App name: Godot MCP
- Android application ID: `com.aistudio.godotmcp.x7k9m2`
- Current configured version: `1.0` (`versionCode 1`)
- Minimum Android API: 24
- Target Android API: 36
- UI/tooling: Kotlin and Jetpack Compose (see Gradle version catalog)

## Build

Open the project in Android Studio and allow Gradle sync to complete:

```bash
./gradlew assembleDebug
```

The debug APK is normally generated under `app/build/outputs/apk/debug/`.

## Versioning

The version above is read from `app/build.gradle.kts`. It describes the configured source version only; it does not imply that a signed production APK or a GitHub Release has been published.

## License

See [LICENSE](LICENSE) for the project license.
