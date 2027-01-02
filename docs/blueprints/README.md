# Owly Mobile Architecture Blueprint

This blueprint inventories the `owly-mobile` codebase, its Android/iOS parity architecture, contract-first tooling, technical debt, documentation priorities, and analysis exclusions.

## 1. Android / iOS Parity Architecture

`owly-mobile` is designed as a parallel native mobile client monorepo targeting **Android (Kotlin + Jetpack Compose)** and **iOS (Swift + SwiftUI)** against a single pinned `owly-backend` OpenAPI 3.1 contract (`v0.6.0`, release commit `abcca445788ba23de1f7980aa407d35c53625fba`).

```text
+-------------------------------------------------------------------+
|                        owly-mobile Clients                        |
|                                                                   |
|  Android (Implemented: M1, M2-complete, M3-M6)                    |
|  +---------------------------+   +-----------------------------+  |
|  | MainActivity / Compose UI |-->| OwlyViewModel (StateFlow)   |  |
|  | Connect, Chat, History,   |   | Session, Chat, History,     |  |
|  | Settings, GatewaySettings,|   | Capability Gating           |  |
|  | OwnerSettings             |   +--------------+--------------+  |
|  +---------------------------+                  |                 |
|                                   +-------------+--------------+  |
|                                   |                            |  |
|                        +----------v----------+     +-----------v+ |
|                        | Gateway (OkHttp)    |     | SessionStore| |
|                        | REST + /ws/chat     |     | Android     | |
|                        | OpenAPI 0.6.x check |     | Keystore    | |
|                        +----------+----------+     +------------+ |
|                                   |                               |
|  iOS (Planned parity: Swift + SwiftUI + Keychain + URLSession)    |
+-----------------------------------+-------------------------------+
                                    | HTTPS / WSS (TLS required in release)
                                    v
+-------------------------------------------------------------------+
|                    owly-backend (v0.6.0 contract)                 |
|  Local profile (49 paths): /ws/chat complete-only + ops routes    |
|  Shared profile (19 paths): /api/chat + /api/history + M6 owner   |
+-------------------------------------------------------------------+
```

### Delivery Posture
- **Android:** Active standalone single-module Gradle app (`com.owly.mobile`, `minSdk 26`, `compileSdk`/`targetSdk 36`, Kotlin `2.3.0`, AGP `8.13.2`, Gradle `8.13`, Compose Material 3).
- **iOS:** Shares the exact same M1–M6 milestone contract, DTO schemas, and security invariants (`KeychainSessionStore`, volatile owner session), scheduled as an optional follow-up tree (`ios/`) without blocking Android delivery.

## 2. Kotlin Module Inventory (`android/app/src/main/java/com/owly/mobile/`)

| File | Responsibility | Key Declarations |
| :--- | :--- | :--- |
| `Gateway.kt` | HTTP/WebSocket transport client, URL validation, OpenAPI `3.1.x`/`0.6.x` compatibility parsing, wire DTOs, error hierarchy | `Gateway`, `GatewayProfile`, `SavedSession`, `SocketEvent`, `gatewayOrigin`, `pathSegment`, `GatewayFailure`, `CompatibilityFailure`, `InterruptedTurn`, `SocketUnavailable` |
| `SessionStore.kt` | Hardware-backed encrypted persistence for employee session credentials | `SessionStore`, `KeystoreSessionStore` (AES-256-GCM via `AndroidKeyStore` + `AtomicFile` in `noBackupFilesDir`) |
| `OwlyViewModel.kt` | Single lifecycle-aware state holder and reducer for pairing, session restore, chat turns, history, and capability-gated access | `OwlyViewModel`, `OwlyState`, `ChatTurn`, `ChatEntry`, `ToolActivity`, `GatewayAccess`, `errorText` |
| `MainActivity.kt` | Edge-to-edge Activity entry point, Material 3 light/dark theme, bottom navigation, Connect/Chat/History/Settings screens, lightweight Markdown renderer | `MainActivity`, `markdown`, `Heading`, `Feedback`, private screen composables (`OwlyApp`, `ConnectScreen`, `ChatScreen`, `HistoryScreen`, `SettingsScreen`) |
| `GatewaySettings.kt` | Capability-gated operational screens for M4 (Status, Cost, Memory) and M5 (Schedules, Read-Only Config) plus DTOs | `StatusScreen`, `MemoryScreen`, `ScheduleScreen`, `ConfigScreen`, `ConfirmDeletion`, operational DTOs |
| `OwnerSettings.kt` | M6 Host-owned OpenAI settings with volatile in-memory owner token lifecycle, API-key verification/CRUD, browser-based ChatGPT device OAuth polling, and model selection | `OwnerScreen`, `credentialPath`, `OwnerSession`, `CredentialState`, `VerificationState`, `OAuthFlow`, `ModelChoices`, `ModelInput` |

### Test Coverage Inventory
- **JVM Unit Tests:** `android/app/src/test/java/com/owly/mobile/GatewayTest.kt` (OkHttp `MockWebServer` tests for URL origin validation, OpenAPI profile compatibility, login/session/chat/WebSocket decoding, and error mapping).
- **Android Instrumentation Tests:** `LaunchTest.kt`, `ConversationTest.kt`, `OwnerSettingsTest.kt` under `android/app/src/androidTest/java/com/owly/mobile/`.

## 3. Contracts & Automation Inventory (`contracts/` & `scripts/`)

### `contracts/` and `docs/`
- `contracts/contract.lock.json`: Pins `averyfreeman/owly-backend` v0.6.0 commit `abcca445788ba23de1f7980aa407d35c53625fba` and snapshot SHA-256.
- `contracts/openapi.json` & `docs/openapi.json`: Byte-for-byte OpenAPI 3.1.0 snapshots (49 local paths).
- `contracts/fixtures/v0.6.0/`: Deterministic HTTP and WebSocket fixtures (`openapi-local.json`, `openapi-shared.json`, `providers.json`, `shared-saved-thread.json`, `local-complete-only.json`, illustrative `backend-streaming-gated.json`).
- `docs/CONTRACTS.md` & `docs/OPENAPI.md`: Human-readable contract lifecycle, transport matrix, and M1–M6 endpoint roadmap.

### `scripts/`
| Script | Language | Purpose |
| :--- | :--- | :--- |
| `contracts.py` | Python | Deterministic `refresh`, `check`, and sanitized `capture-live` contract CLI |
| `fixture-server.py` | Python | Local-only synthetic HTTP(S) pairing fixture (`246810` -> `owly_fixture_token_v1`) |
| `qa-release-fixtures.py` | Python | Ephemeral loopback local/shared daemon + mock provider harness for signed APK QA |
| `smoke-release-flow.py` | Python | ADB `uiautomator` end-to-end smoke driver against the installed release APK |
| `sync-issues.py` | Python | Dry-run-by-default GitHub Issue backlog synchronizer for `specs/001-android-client/tasks.md` |
| `gen_docs_reference.py` | Python | *(Added in 002)* Extracts KDoc declarations and OpenAPI parity tables into Starlight reference Markdown |
| `release-fixture-proxy.go` | Go | Loopback TLS terminator (including WebSocket upgrades) for release QA fixtures |
| `android-env.sh` | Bash | Sourceable JDK 17, Gradle wrapper, and Android SDK discovery helpers |
| `bootstrap-android.sh` | Bash | Provisions local JDK 17 / Gradle host toolchain |
| `ci-android.sh` | Bash | Runs deterministic Android CI checks and captures sanitized logs |
| `qa-android.sh` | Bash | Debug APK build, install, UI-tree, screenshot, and logcat QA collector |
| `qa-android-release.sh` | Bash | Protected prerelease gate exercising local and shared TLS gateways |
| `release-apk.sh` | Bash | Builds unsigned (local) or protected-secret signed (CI) release APK |
| `verify-release-apk.sh` | Bash | Verifies APK SHA-256 checksum, signing certificate, package ID, and installed bytes |
| `backend-tls-gate.sh` | Bash | Opt-in real-gateway HTTPS contract and optional auth verification gate |
| `trust-release-fixture-ca.sh` | Bash | Injects an ephemeral test CA overlay into an API 36 emulator |

## 4. Technical Debt & Maintenance Inventory

1. **Orphaned Local Directory:** An untracked empty directory `owly-mobile-android/scripts/` exists inside the main checkout root (left over before worktree isolation) and should be removed without touching the sibling `../owly-mobile-android` worktree.
2. **Duplicate Gradle Test Dependency:** `android/app/build.gradle.kts` declares `androidTestImplementation(libs.mockwebserver)` twice.
3. **M2 True Streaming Gate (`#6`, `#7`, `owly-backend#21`):** `ChatTurn.accept` already handles `chunk`, `tool_call`, `tool_result`, `done`, and `error`, but the pinned `v0.6.0` local backend emits complete-only `done` frames. True streaming remains gated on a future backend contract release.
4. **First Android Prerelease Pipeline (`#5`):** Protected signing and prerelease asset verification remain open until CI signing secrets and emulator QA gates run on a release tag.
5. **iOS Client Tree:** `ios/` has not yet been bootstrapped; contracts and UX specifications remain ready for parallel Swift/SwiftUI implementation.
6. **Documentation Coverage:** Android Kotlin sources currently have zero KDoc comments, and several shell/Python scripts lack structured usage/parameter documentation.

## 5. Top-5 Docstring Priorities

1. **`Gateway.kt`** — Transport boundary, OpenAPI `0.6.x` compatibility contract, URL security checks (`gatewayOrigin`), WebSocket flow lifecycle, and wire DTOs.
2. **`OwlyViewModel.kt`** — Central state machine (`OwlyState`, `ChatTurn`), foreground validation, ambiguous-disconnect handling, and `GatewayAccess` unauthorized callback.
3. **`OwnerSettings.kt`** — Security-critical M6 volatile owner-token lifecycle, 15-minute expiry timer, API key verification states, and OAuth device-code polling/revocation.
4. **`SessionStore.kt`** — Hardware-backed Android Keystore AES-256-GCM encryption and atomic wipe guarantees on sign-out.
5. **`GatewaySettings.kt` & `MainActivity.kt` (+ `scripts/`)** — Capability-gated M4/M5 operational screens, lightweight Markdown formatter, and reproducible CLI/QA tooling headers.

## 6. Documentation & Tooling Exclusions

The following generated, vendored, test, or local-state paths are excluded from source docstring passes and reference generation:
- Gradle and Android build artifacts: `.gradle/`, `android/.gradle/`, `android/**/build/`, `android/**/captures/`, `android/**/.cxx/`, `.kotlin/`, `android/gradle/wrapper/`, `*.gradle.kts`
- Test sources: `android/app/src/test/`, `android/app/src/androidTest/`
- Documentation build artifacts: `site/dist/`, `site/.astro/`, `site/node_modules/`
- Local QA, IDE, worktree, and queue state: `artifacts/`, `.worktrees/`, `.task-runner/`, `.idea/`, `*.iml`, `scripts/__pycache__/`
