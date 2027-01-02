# Owly Mobile Constitution

## Core Principles

### I. Parallel Parity & Standalone Android Delivery
`owly-mobile` targets native **Android (Kotlin + Jetpack Compose)** and **iOS (Swift + SwiftUI)** clients sharing a single platform-neutral protocol, milestone roadmap (M1–M6), and error taxonomy. Every feature, state transition, and error path implemented across platforms MUST preserve zero contract drift between `android/` and `ios/`. Android work executes and releases independently without blocking on iOS bootstrap; platform-neutral contracts, fixtures, and state semantics ensure iOS parity can adopt the exact same specification cleanly.

### II. Contract-First API Integration
All gateway requests, DTOs, and transport states MUST derive 1:1 from the pinned backend OpenAPI 3.1 contract in `contracts/openapi.json` (mirrored byte-for-byte in `docs/openapi.json` and locked in `contracts/contract.lock.json`). Contract refreshes and integrity checks MUST run deterministically via `python3 scripts/contracts.py` against a pinned `owly-backend` Git object—never by copying from a mutable working tree or inventing ad-hoc JSON fields. Clients MUST verify `GET /api/openapi.json` on connect/reconnect, require OpenAPI `3.1.x` and minor-line compatibility (`0.6.x`), and leave saved credentials intact when an incompatible or unreachable gateway is encountered.

### III. Explicit Transport Profiles & Streaming Discipline
Local and shared gateway modes follow explicit, non-overlapping transport contracts:
- **Local daemon:** WebSocket `/ws/chat` complete-only turns in `v0.6.x` (`done` / `error` terminal events). True incremental token and tool streaming remains behind an explicit `backend_true_streaming` capability gate until a pinned backend release publishes versioned streaming frames.
- **Shared gateway:** Complete HTTP turns via `POST /api/chat` with employee-scoped durable history via `GET /api/history` and `GET /api/session/{thread_id}`.
- **Diagnostics:** `/api/events` SSE MUST remain opt-in behind an explicit developer diagnostics toggle (`?observability=off` otherwise).
- **No Silent Replay:** Ambiguous mid-turn disconnects MUST surface an interrupted state and require explicit user retry rather than silently replaying prompts.

### IV. Transport Security, Credential Isolation & Zero Secret Logging
- **HTTPS / WSS Only in Release:** Production builds MUST enforce TLS (`https://` and `wss://`) and reject cleartext traffic via `network_security_config.xml` and URL validation (`gatewayOrigin`). Cleartext loopback (`127.0.0.1`, `10.0.2.2`) is permitted only in debug builds.
- **Hardware-Backed Session Storage:** Employee pairing sessions (`origin`, `token`, `expires_at`) MUST be stored in app-private encrypted storage backed by Android Keystore (AES-256-GCM) or iOS Keychain, validated on launch/foreground, and cleared on sign-out or confirmed `401` revocation.
- **Volatile Host-Owner Token:** Host-owner tokens exchanged via `POST /api/auth/owner/exchange` (M6) MUST live exclusively in process memory—never persisted beside employee credentials—and MUST be revoked via `POST /api/auth/owner/logout` when leaving Settings and cleared on `401`, process restart, or 15-minute expiry.
- **Zero Secret Logging:** Access tokens, pairing codes, invitation codes, API keys, owner tokens, message bodies, and full URLs with query credentials MUST never be logged or committed in fixtures or QA artifacts.

### V. English-Only Documentation & Reviewable Source Docs
All repository documentation, specifications, architecture blueprints, KDoc/SwiftDoc comments, script docstrings, and published Astro Starlight site pages MUST be written in clear, concise English. Source docstrings MUST accurately reflect verified implementation behavior without claiming unsupported concurrency, retry, or network guarantees, and generated reference pages MUST stay synchronized with source files via deterministic scripts.

## Security & Verification Gates

- **Contract Verification:** `python3 scripts/contracts.py check --backend ../owly-backend` (when sibling backend is present) and fixture schema checks.
- **Android Toolchain:** Pinned Gradle wrapper (`android/gradlew`, Gradle 8.13, AGP 8.13.2, Kotlin 2.3.0, JDK 17, `compileSdk`/`targetSdk` 36, `minSdk` 26). Before claiming Android code changes complete on a host with JDK 17 + Android SDK, run `./gradlew testDebugUnitTest lintDebug assembleDebug`. When local SDK/JDK verification is unavailable, disclose the exact gap honestly.
- **Scripts & Docs Verification:** Run `python3 -m py_compile scripts/*.py`, `bash -n scripts/*.sh`, `gofmt -l scripts/release-fixture-proxy.go`, `python3 scripts/gen_docs_reference.py`, and `pnpm --dir site build`.
- **iOS Verification (once bootstrapped):** `xcodebuild test -scheme OwlyMobile -destination 'platform=iOS Simulator,name=iPhone 16'`.

## Development Workflow

All feature work, contract refreshes, documentation rollouts, and bug fixes MUST follow the 6-step `AGENTS.md` workflow:
1. **Plan & Ticket:** Slice work into dependency-ordered vertical slices in `specs/<NNN>-<slug>/tasks.md` (`### Task N:` blocks) with matching GitHub Issues.
2. **Isolate:** Create a dedicated git worktree and feature branch (`git worktree add .worktrees/feat-<slug> -b feat/<slug>`) before editing code.
3. **Execute:** Run the task queue step-by-step inside the worktree via `task_queue.py`, verifying each slice and making atomic conventional commits referencing its issue (`Refs #<N>`).
4. **Merge & Clean Up:** Fast-forward merge the verified branch into `main` and remove the temporary worktree and branch.
5. **Release Tagging:** Tag releases on `main` using annotated conventional semver (`vMAJOR.MINOR.PATCH`) and push `main` with tags.
6. **Close Audit Trail:** Close all tracked GitHub Issues referencing the merged commit SHA and release tag.

## Governance

This constitution supersedes ad-hoc conventions within `owly-mobile`. Amendments require a documented rationale, version bump following semantic versioning (`MAJOR` for incompatible principle removals/redefinitions, `MINOR` for new principles or material expansions, `PATCH` for clarifications), and synchronization with `AGENTS.md` and `HANDOFF.md`.

**Version**: 1.0.0 | **Ratified**: 2027-01-02 | **Last Amended**: 2027-01-02
