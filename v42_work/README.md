# APK Forge Pro V17

## Bundled apktool (required before first build)

**Easiest** (needs JDK 17+, Android SDK, git):

```bash
./scripts/setup_apktool.sh
```

**Manual:**

```bash
git clone https://github.com/anirudhmalik/apktool-android
cd apktool-android
./gradlew :brut.apktool:apktool-android:assembleRelease :brut.apktool:apktool-android:collectRuntimeJars
```

- Copy `brut.apktool/apktool-android/build/outputs/aar/apktool-android-release.aar` → `app/libs/apktool/apktool-android.aar`
- Copy `brut.apktool/apktool-android/build/libs-bundle/*.jar` → `app/libs/apktool/runtime/`
- If Gradle reports "Duplicate class", delete the duplicated jar from `runtime/` (jadx already pulls it)

## V17 improvements

- apktool + aapt2 run inside the app (no external tool paths)
- Optional PKCS#12 keystore for Full Build
- "Check Bundled Tools" in Settings
- **AI multi-provider**: Claude, DeepSeek, OpenAI, Grok (xAI)
- **Streaming** replies (SSE) for all providers
- Expanded **AI Agent tools** (manifest, activities, services, smali search, edit/append)
- Unified `AiClient.askProvider()` / `askProviderStream()`
- API keys encrypted with Android Keystore (AES-GCM)
- Helper script: `scripts/setup_apktool.sh`

Not fully compiled or run on a device yet (needs local Android SDK + the apktool AAR). The notes below are mostly from V16.

Android app (Kotlin, Compose) for inspecting and modifying APKs.

## Build

Needs JDK 17 and the Android SDK (platform 34). Set `sdk.dir` in `local.properties` or `ANDROID_HOME`.

    ./gradlew :app:testDebugUnitTest
    ./gradlew :app:assembleDebug        # gradlew.bat on Windows

Output: `app/build/outputs/apk/debug/app-debug.apk`

## Status

- `core/` (except `Storage.kt`, `InstalledApps.kt`, `DeviceKey.kt`, `JavaExporter.kt`) compiles and passes the unit tests on a desktop JVM.
- The UI and Android-specific code have **not** been compiled or run on a device.

## New in V17

- AI multi-provider: Claude, DeepSeek, OpenAI, Grok (xAI)
- Streaming (SSE) answers in the chat UI
- Expanded Agent tool set (15 tools: components, smali, native libs, edit/append)
- Agent works with DeepSeek / OpenAI / Grok via function calling
- **Split APK merge** (`SplitApks` + Analyzer "Merge Splits" button)
- ZIP64 detection warning on analyze
- Unified provider API + larger context window
- API keys protected by Android Keystore
- `scripts/setup_apktool.sh` to fetch/build bundled apktool
- Project name and defaults aligned to V17

## New in V16

- APK Editor: delete screens, change the start screen, debuggable/allowBackup/exported, delete/replace/add/edit files.
- Native library patcher: symbols, byte patterns, ARM64/ARM/Thumb/x86_64 templates, undo, put back into the APK.
- Tools: ELF symbols, DEX classes and strings, hex, strings, SHA-256, built-in zipalign.
- Binary manifest decoding, v1/v2/v3 signature detection.
- Built-in APK v2 signing.
- Java source export with jadx 1.5.6 (Tools > Java source). minSdk is now 26.
- About page (dev: CTX Cortex, https://t.me/CTX_Team_X).
- AI assistant (your own Anthropic API key; context is sent only when you press Send).
- New design.

## Fixed

- Zip Slip when extracting an APK.
- "Open Project" ignored the chosen folder.
- Extracted and decompiled projects showed no files; snapshot crashed on them.
- Unsigned copies were saved as `_signed.apk`; keystore password was printed to the console.
- Replace and Save could corrupt binary files.
- Share/Reinstall of installed apps crashed.
- Permissions were never read from binary manifests.

## Limits

- The jadx integration has **not been compiled or run**. jadx's own wiki says the library is not suited
  for Android (memory, CPU). If the build or the feature fails, delete `JavaExporter.kt`, the `JAVA`
  tool in `ToolsScreen.kt` and the two `jadx-*` dependencies.
- Split APKs: use **Merge Splits** in Analyzer when base + config splits sit in the same folder.
  Merged output is unsigned. Dynamic feature modules / asset packs are not fully handled.
- Signing uses a built-in v2 signer and a key in the Android Keystore (Android 7+). It has not been
  checked with `apksigner` or on a device. The signature differs from the original app, so the original
  must be uninstalled first (its data is lost). Uninstalling APK Forge destroys the key.
- Deleting a screen removes its manifest entry only; code that still starts it will crash.
- Adding a manifest attribute that is absent is not supported (except `exported` on a new start screen).
- No full disassembler (use Tools hex/strings/ELF symbols). ZIP64 is detected and warned; full ZIP64 IO is limited.
- API keys are encrypted with Android Keystore (AES-GCM) via SecretBox. Older plain-text keys are still accepted.

## V19 AI Agent upgrades
- Autonomous project mapping and compact task memory.
- Smali method-block and call-site tracing tools.
- Checkpoints and explicit rollback for risky multi-file edits.
- Compact file diff review against agent backups.
- Combined build-and-validate tool for self-healing build loops.
- Stronger required tool-argument schemas for function calling.


## V26 AI Studio upgrades
- Local mission history (last 30 runs) with status, edits and duration.
- Mission Control dashboard with recent runs and live activity log.
- Agent run telemetry is metadata-only; API keys and secrets are never persisted.
- Version 26.0.0 / versionCode 26.

## V29 AI Team Agent

The Agent now supports multi-model collaboration. In **AI Team** mode, every configured provider participates as a read-only advisor (Local AI, Claude, DeepSeek, OpenAI, and xAI), then one selected lead agent reconciles the dossier and performs edits/build/validation. Advisors never mutate the project concurrently, preventing conflicting edits.

- Team roster is discovered from the saved provider keys.
- DeepSeek V4.1 Flash can be the lead and keeps its thinking/reasoning controls.
- Local AI can participate without an API key.
- A lead is required for mutation; if the selected lead is unavailable, the first configured cloud provider is selected.
- Existing Power Mode, checkpoints, tools, build/validate, history, and system instructions remain available.

## V31 — AI Verified Agent
The collaborative team now has an evidence gate after execution and after repair. The app builds the
actual project, validates the resulting APK, scans for empty source files and unresolved merge markers,
records an artifact SHA-256, and refuses to report a verified success when the build/validation gate fails.
A bounded second repair pass is available when the first repair still fails verification.

## V33 – AI Fusion Studio
- Shared AI Fusion Center across Local, DeepSeek, Claude, OpenAI and xAI.
- Evidence-first web research workflow: search -> read -> compare -> approve -> download -> inspect -> verify -> adopt.
- Artifact evidence reports with SHA-256 and archive path checks; downloaded artifacts are never auto-executed.
- Agent tools: artifact_report, verify_artifact, research_checklist.
- Existing V32 web search, URL reading, controlled downloads, verification gate, team QA, Power Mode and mission history are preserved.


## V34 verification policy

The team agent now uses a strict read-only path for Local AI during discovery and peer review.
Run history no longer labels a team mission as SUCCESS unless the final evidence gate reports `FINAL STATUS: VERIFIED`.
Possible team outcomes are `VERIFIED`, `FAILED_VERIFICATION`, or `ERROR`.

Android device/emulator execution is not claimed by this build; verification currently means project checks + APK build + APK validation when those callbacks are available.

## V35 — Evidence + Final QA hardening
- APK validation is now fail-closed: an empty validator response cannot pass.
- A verified APK must positively prove ZIP structure, AndroidManifest.xml, and DEX payload in addition to having no FAIL entries.
- Verification evidence is written to `output/verification_<task>.txt` with artifact path, size, timestamp, SHA-256 and gate lines.
- Team `VERIFIED` now requires both the evidence gate and an explicit unanimous `VERDICT: PASS` from the QA round.
- After any repair, QA runs again against the repaired state; pre-repair QA is never reused as proof.
- Android emulator/device execution is still not claimed unless an actual external device test is available.

## V36 — Runtime Verification

V36 adds an explicit **host-side Android runtime verification** stage. This is intentionally separate from the in-app APK evidence gate because an Android application cannot assume that `adb` is available inside its own sandbox.

### Runtime verifier

Use `scripts/runtime_verify.sh` from a machine with:
- Android `adb` in `PATH`.
- `aapt` or `apkanalyzer` in `PATH`.
- A connected Android device or emulator.
- USB debugging / emulator access enabled.

Safety is fail-closed: the script refuses to install or launch anything unless the caller explicitly sets `APK_FORGE_ALLOW_DEVICE_TEST=1`.

Example:

```bash
APK_FORGE_ALLOW_DEVICE_TEST=1 ./scripts/runtime_verify.sh /path/to/app.apk
```

Optional environment variables:
- `ANDROID_SERIAL` — select a specific device/emulator.
- `APK_FORGE_RUNTIME_TIMEOUT` — stabilization wait in seconds (default 12).
- `APK_FORGE_RUNTIME_OUT_DIR` — directory for the evidence report.
- `ADB` — alternate adb executable path.

The verifier records:
- APK package and launch activity.
- Device serial.
- Install result.
- Launch result.
- Process/PID status after stabilization.
- Fatal exception / ANR scan from logcat.
- Final `STATUS=PASS` or `STATUS=FAIL`.

### Verification levels

V36 keeps the existing build evidence gate and adds a separate runtime evidence layer:

`BUILD_VERIFIED` = APK structure/build evidence passed.

`RUNTIME_VERIFIED` = the APK was installed and launched on an actual connected Android target, remained running during the stabilization window, and no fatal exception/ANR signature was detected in the captured logcat.

A runtime PASS is **not** claimed unless the host-side verifier actually ran. A missing device/ADB is reported as unavailable/failure rather than being treated as success.


## V37 — Mission Engine

V37 adds a deterministic Mission Engine before team execution. A free-form goal is converted into a bounded, auditable `REQ-*` checklist with verification hints. Discovery, peer review, execution, and final QA receive the same checklist. Final QA must explicitly mark every generated requirement `PASS` in addition to the existing evidence gate and overall `VERDICT: PASS`; otherwise the mission remains `FAILED_VERIFICATION`.

This is requirement tracking, not proof that arbitrary natural-language intent is perfectly understood. The checklist is deliberately conservative and bounded, and reviewers are instructed to challenge it rather than treat it as ground truth.

## V38 — Agent Intelligence

V38 adds a deterministic offline Project Intelligence pre-flight before collaborative AI discovery. It ranks likely target files from mission keywords, extracts manifest components and Gradle dependencies, summarizes the existing architecture graph, and reports risks. The results are inserted into the shared team dossier as hypotheses only; the execution lead must inspect each target before editing. This improves file targeting and dependency awareness without pretending the heuristic layer is an LLM.

V38 also bumps the Android version to 38.0.0. Runtime verification from V36 and mission evidence/QA hardening from V37 remain in place.


## V39 — Production Hardening

V39 adds operational safety around the existing AI/build pipeline:
- `CrashReporter` stores capped local crash evidence without API keys, prompts, or project file contents.
- `MissionJournal` records the active mission lifecycle and managed checkpoint path so interrupted/failed runs can be recovered.
- The Agent UI exposes a guarded **Restore checkpoint** action; restoration is limited to managed backup directories.
- Cleartext HTTP is explicitly disabled in the Android application manifest.
- `scripts/security_preflight.sh` checks for obvious plaintext provider-key patterns and required Android hardening flags.
- API secrets remain encrypted with Android Keystore through `SecretBox`; legacy plaintext values are only read for migration compatibility and are not newly written.

V39 does **not** claim a successful Android build or runtime test unless those operations are actually executed on an available Gradle environment/device.

## V40 — Autonomous Build & Test Loop

V40 adds a bounded autonomous stabilization loop around the execution lead:

- Build the current project.
- Validate the produced APK using the real validator.
- If validation fails, provide the diagnostics back to the execution lead for an evidence-backed repair.
- Retry up to 3 attempts; no unbounded autonomous loop.
- Continue to the existing Verification Gate and independent QA only after the stabilization loop.
- AI text alone never counts as build or validation evidence.
- Runtime/device testing remains separate and requires an available ADB device/emulator.

V40 does not claim a successful Android build/runtime in environments where Gradle, tools, or a device are unavailable.

## V41 — Verification Center + UI polish
V41 focuses on the last-mile reliability and usability layer. The home screen now exposes a compact Verification Center for BUILD / RUNTIME / MISSION evidence without inventing success states. The design system adds Aurora and Obsidian presets while preserving the existing theme editor. The host runtime verifier is hardened to require an unambiguous device selection when multiple ADB devices are connected, force-stop the target before launch, and scope fatal-log inspection to the target package/runtime signals. V41 remains honest about environment limits: it does not claim a Gradle build or device runtime pass unless those operations actually execute.

## V42 — Full Verification + UX polish
V42 adds a stronger last-mile verification dashboard and UI polish. The dashboard shows BUILD / RUNTIME / MISSION as evidence-backed states, a compact progress indicator, the latest evidence line, and direct navigation actions. The home hero now presents the product as an AI build studio with clearer workflow cues. A compile-blocking import in `MainActivity` was corrected (`CrashReporter` from `core`). Version metadata is 42.0.0.

Verification remains honest: source/static checks can be performed in this environment, but a Gradle build and real device runtime are only marked PASS when they actually execute against the required toolchain/device.
