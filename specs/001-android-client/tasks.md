# Android client ticket backlog

The marker in each ticket body is stable. `scripts/sync-issues.py` uses it to preview or update matching GitHub Issues without duplicating tickets. The script is dry-run by default. Pass `--apply` only after reviewing the preview.

## Ticket 01 — Contract refresh and independent Android delivery

<!-- owly-mobile-ticket: 01 -->

**What to build:** Refresh the mobile contract against gateway v0.6.0 release commit `abcca445788ba23de1f7980aa407d35c53625fba`, preserve separate local/shared snapshots, and record that Android can merge and release independently from iOS.

**Blocked by:** None

**Produces:** Deterministic contract refresh/check tooling, updated handoff and roadmap, route and WebSocket limitations documented.

- [x] Snapshot `/api/openapi.json` for local and shared gateway profiles.
- [x] Report path/method differences and use released `/api/providers/...` owner routes.
- [x] Verify snapshots contain no credentials or machine-local paths.
- [x] Run the committed contract check.
- [x] Preview the issue mirror, then use `--apply` only when approved. Preserve stable markers, update existing issues, and add REST `blocked_by` links by issue database ID.

## Ticket 02 — Android build and emulator harness

<!-- owly-mobile-ticket: 02 -->

**What to build:** Create the Kotlin/Compose app shell, pinned Gradle toolchain, deterministic fixtures, CI checks, emulator QA entry point, and release artifact verification.

**Blocked by:** None

**Produces:** Debug/release APKs, unit and instrumentation test tasks, sanitized QA artifacts.

- [x] Build with JDK 17, AGP 8.13.2, Gradle 8.13, Kotlin 2.3, SDK 36, and `minSdk 26`.
- [x] Run unit tests, lint, assemble, and connected tests when a device is available.
- [x] Keep signing inputs in CI secrets and verify APK checksum.

## Ticket 03 — M1 pairing and session restore

<!-- owly-mobile-ticket: 03 -->

**What to build:** Connect screen, contract compatibility check, 30-day mobile login, Keystore-backed session storage, foreground validation, and sign out.

**Blocked by:** 01, 02

- [x] Pair local and shared fixtures with `X-Pairing-Code` and `client=mobile-android`.
- [x] Restore after process death and clear on confirmed logout or authentication loss.
- [x] Preserve credentials through offline and contract mismatch states.
- [x] Cover invalid code, expiry, revocation, throttling, and redacted diagnostics.

## Ticket 04 — Working chat over local WebSocket and shared HTTP

<!-- owly-mobile-ticket: 04 -->

**What to build:** One chat reducer and UI supporting completed local WebSocket replies and shared HTTP thread turns.

**Blocked by:** 03

- [x] Render completed replies and preserve HTTP thread IDs.
- [x] Mark local completed-only turns as unsaved when history is unavailable.
- [x] Handle malformed frames, unavailable transport, active-turn conflicts, and ambiguous disconnect without automatic replay.

## Ticket 05 — First Android prerelease pipeline

<!-- owly-mobile-ticket: 05 -->

**What to build:** Release checks that install and smoke-test the exact signed APK, then attach it with checksum and sanitized evidence to a GitHub prerelease.

**Blocked by:** 04

- [ ] Run contract, unit, lint, build, emulator, and TLS smoke checks.
- [ ] Verify the installed artifact is byte-identical to the published APK.
- [ ] Publish only from a protected signing environment after all checks pass.

## Ticket 06 — Backend true-streaming contract

<!-- owly-mobile-ticket: 06 -->

**What to build:** A linked backend change and frame fixtures for incremental text and tool events in both local and shared gateway modes.

**Current gateway baseline:** v0.6.0 release commit `abcca445788ba23de1f7980aa407d35c53625fba`; true streaming requires a subsequent backend release.

**Blocked by:** 01

- [ ] Emit ordered `chunk`, `tool_call`, `tool_result`, `done`, and `error` frames.
- [ ] Define persistence, reconnect, cancellation, and employee/thread isolation guarantees.
- [ ] Release and pin a gateway revision before mobile streaming work starts.
- [x] Link backend streaming issue [owly-backend#21](https://github.com/averyfreeman/owly-backend/issues/21) as a GitHub blocker for ticket 06.

## Ticket 07 — Complete M2 streaming chat

<!-- owly-mobile-ticket: 07 -->

**What to build:** Streaming-aware reducer and tool-progress UI using the released backend frame contract.

**Blocked by:** 04, 06

- [ ] Show text before terminal completion and reconcile the final response.
- [ ] Render tool progress and results in order.
- [ ] Safely reject malformed or out-of-order terminal frames.

## Ticket 08 — M3 history and threads

<!-- owly-mobile-ticket: 08 -->

**What to build:** History list, thread detail, and HTTP resume flow.

**Blocked by:** 04

- [x] List/open history and resume supported threads.
- [x] Verify shared employee isolation and deleted-thread behavior.
- [x] Explain unsupported history routes rather than showing stale data.

## Ticket 09 — M4 status, cost, and memory

<!-- owly-mobile-ticket: 09 -->

**What to build:** Capability-gated status, cost, optional timeline, and memory screens.

**Blocked by:** 03

- [x] Show status and cost data with loading, empty, retry, and offline states.
- [x] Implement memory list/add/delete where the gateway advertises the operations.

## Ticket 10 — M5 cron and read-only config

<!-- owly-mobile-ticket: 10 -->

**What to build:** Schedule list/create/delete and sanitized runtime configuration display.

**Blocked by:** 03

- [x] Validate schedule input and handle deletion errors.
- [x] Keep config read-only and redact secrets.
- [x] Gate operations missing from shared mode.

## Ticket 11 — M6 host-owner OpenAI settings

<!-- owly-mobile-ticket: 11 -->

**What to build:** Volatile owner session and provider settings using `/api/auth/owner/*` and `/api/providers/*`.

**Blocked by:** 03

- [x] Exchange, validate, expire, and revoke the owner token in process memory only.
- [x] Show API-key source, selected state, verification outcome, set, and clear behavior without exposing key material.
- [x] Start, poll, cancel browser OAuth and select a model.
- [x] Verify employee sessions cannot access owner routes and environment keys cannot be removed.
