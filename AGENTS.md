# Agent Directives (`owly-mobile`)

Project-wide conventions for coding agents working in [`owly-mobile`](https://github.com/averyfreeman/owly-mobile) (parallel native Android Kotlin/Compose and iOS Swift/SwiftUI monorepo).

## Core Architecture & Vocabulary
- Canonical architecture, milestone parity matrix (M1–M6), and API contract details live in [HANDOFF.md](HANDOFF.md) and [docs/OPENAPI.md](docs/OPENAPI.md).
- Project governance and formal feature specifications live in [.specify/memory/constitution.md](.specify/memory/constitution.md) and `specs/` (once initialized).
- Pinned backend OpenAPI 3.1 contract lives in `contracts/openapi.json` (synced from `owly-backend`'s `GET /api/openapi.json`); mobile parity roadmap spec lives in `docs/openapi.json`.
- **Strict Parallel Parity:** Every feature, state machine, and error path MUST be implemented in lockstep across `android/` (Kotlin + Jetpack Compose) and `ios/` (Swift + SwiftUI) with zero contract drift.
- **Unified Streaming & Transport:** Use `/ws/chat` WebSocket as the single primary real-time chat/tool stream; enforce HTTPS/WSS in production (debug loopback override only) and store credentials in Android Keystore / iOS Keychain (keep host-owner tokens in volatile process memory only).

## Toolchain & Verification Gates
- Keep `contracts/openapi.json`, `docs/openapi.json`, and `docs/OPENAPI.md` synchronized with `owly-backend` and verify zero unmapped DTO fields.
- Never log secrets, raw tokens, pairing codes, or owner codes.
- Before claiming any milestone or task complete, run and confirm zero errors for all touched platforms:
  ```bash
  ./gradlew testDebugUnitTest lintDebug assembleDebug
  xcodebuild test -scheme OwlyMobile -destination 'platform=iOS Simulator,name=iPhone 16'
  ```

## Mandatory Task, Worktree, Merge & Semver Release Workflow
All feature work, contract syncs, platform parity updates, and bug fixes in this repository MUST follow this workflow:
1. **Plan & Ticket (`/task-runner:to-tickets`):** Slice approved work into dependency-ordered vertical-slice tasks in `specs/<NNN>-<slug>/tasks.md` (`### Task N:` blocks) and publish matching GitHub issues (`gh issue create`) in dependency order for a complete public audit trail.
2. **Isolate (Git Worktree):** Create a dedicated git worktree and branch before editing code:
   ```bash
   git worktree add .worktrees/feat-<slug> -b feat/<slug>
   ```
3. **Execute (`/task-runner:run-tasks`):** Initialize and execute the queue task-by-task inside the worktree using `task_queue.py` with TDD verification and atomic conventional commits per task.
4. **Merge & Clean Up:** Once all tasks and verification gates pass, fast-forward merge the feature branch back into `main` and remove the temporary worktree and feature branch.
5. **Release Tagging (Conventional Semver):** Tag releases on `main` using annotated conventional semver (`vMAJOR.MINOR.PATCH` — `PATCH` for bugfixes/small polish, `MINOR` for new features):
   ```bash
   git tag -a vX.Y.Z -m "Release vX.Y.Z: <concise summary>"
   git push origin main --tags
   ```
6. **Close Audit Trail:** Close all corresponding GitHub issues referencing the merged commit and release tag.
