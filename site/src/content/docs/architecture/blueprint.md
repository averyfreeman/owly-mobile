---
title: Architecture Blueprint
description: Component architecture, Kotlin module map, contract tooling, technical debt register, and documentation boundaries for Owly Mobile.
---

This page summarizes the canonical engineering blueprint maintained in [`docs/blueprints/README.md`](https://github.com/averyfreeman/owly-mobile/blob/main/docs/blueprints/README.md).

## Client Architecture

`owly-mobile` is a single-module Android Jetpack Compose application (`com.owly.mobile`) built around one lifecycle-aware `StateFlow` reducer (`OwlyViewModel`), one transport client (`Gateway`), and one hardware-backed persistence interface (`SessionStore`).

```text
MainActivity (Edge-to-edge Compose Material 3 + NavigationBar)
  ├── ConnectScreen         ──┐
  ├── ChatScreen            ──┼──► OwlyViewModel (StateFlow<OwlyState>)
  ├── HistoryScreen         ──┤       ├── Gateway (OkHttp REST + /ws/chat + OpenAPI 0.6.x)
  └── SettingsScreen        ──┘       └── KeystoreSessionStore (AndroidKeyStore AES-256-GCM)
        ├── StatusScreen    ──┐
        ├── MemoryScreen    ──┼──► GatewayAccess (auto-invalidates session on HTTP 401)
        ├── ScheduleScreen  ──┤
        ├── ConfigScreen    ──┘
        └── OwnerScreen     ────► Volatile OwnerSession (process memory only, M6)
```

## Kotlin Source Modules

Located under `android/app/src/main/java/com/owly/mobile/`:

- **`Gateway.kt`** — OkHttp REST and `/ws/chat` WebSocket client, `gatewayOrigin()` TLS/loopback validation, `GatewayProfile.parse()` OpenAPI `3.1.x` / `0.6.x` compatibility verification, `pathSegment()` encoding, wire DTOs, and typed exceptions.
- **`SessionStore.kt`** — `SessionStore` interface and `KeystoreSessionStore` implementation encrypting `SavedSession` with AES-256-GCM into `noBackupFilesDir`.
- **`OwlyViewModel.kt`** — Central `OwlyState` reducer, `ChatTurn` event accumulator, foreground session restore, transport selection (local WebSocket vs. shared HTTP), thread resumption, `GatewayAccess`, and redacted `errorText()` mapping.
- **`MainActivity.kt`** — Edge-to-edge `ComponentActivity`, light/dark Material 3 palette, `NavHost` routing, Connect/Chat/History/Settings composables, and safe Markdown-to-`AnnotatedString` renderer.
- **`GatewaySettings.kt`** — Capability-gated operational screens for M4 (`StatusScreen`, `MemoryScreen`) and M5 (`ScheduleScreen`, `ConfigScreen`) plus shared `ConfirmDeletion` dialog and DTOs.
- **`OwnerSettings.kt`** — M6 `OwnerScreen` managing volatile `OwnerSession`, 15-minute expiry timer, OpenAI API-key verification/CRUD, and browser-based ChatGPT device OAuth polling/revocation.

See the generated [Kotlin Client Reference](../reference/kotlin-client/) for symbol-level KDoc extracted directly from these six files.

## Contracts & Automation Tooling

- **`contracts/contract.lock.json`**, **`contracts/openapi.json`**, **`docs/openapi.json`** — Locked OpenAPI `3.1.0` snapshot from `owly-backend` `v0.6.0` (`abcca445788ba23de1f7980aa407d35c53625fba`).
- **`contracts/fixtures/v0.6.0/`** — Deterministic 49-path local and 19-path shared OpenAPI profiles, provider catalog, shared thread sequence, and local complete-only WebSocket fixture.
- **`scripts/contracts.py`** — Deterministic `refresh`, `check`, and sanitized `capture-live` CLI.
- **`scripts/gen_docs_reference.py`** — Python 3 stdlib generator producing the Kotlin and OpenAPI reference pages.
- **`scripts/ci-android.sh`, `qa-android.sh`, `release-apk.sh`, `verify-release-apk.sh`, `qa-release-fixtures.py`, `smoke-release-flow.py`, `release-fixture-proxy.go`** — Reproducible local/CI build, emulator QA, TLS fixture, and signed APK verification pipeline.

## Active Technical Debt & Roadmap Boundaries

1. **M2 Backend True Streaming (`#6`, `#7`, `owly-backend#21`):** Incremental `chunk`/`tool_call`/`tool_result` delivery awaits a future pinned backend release and capability gate.
2. **First Signed Android Prerelease Pipeline (`#5`):** Protected signing secrets and hosted emulator verification are wired in scripts and tracked for release automation.
3. **iOS Client Bootstrap:** The `ios/` Swift/SwiftUI source tree is planned as an independent parity follow-up sharing the same M1–M6 contract.
