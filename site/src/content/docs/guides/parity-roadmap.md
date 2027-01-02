---
title: Parity Roadmap (M1–M6)
description: Milestone-by-milestone feature parity matrix for Owly Android and planned iOS clients against the v0.6.0 gateway contract.
---

Owly Mobile organizes capabilities into six vertical milestones (**M1–M6**). Android delivers and releases independently, while every protocol contract, DTO schema, and state transition remains platform-neutral so a Swift/SwiftUI iOS client can implement lockstep parity with zero contract drift.

## Milestone Matrix

| Milestone | Scope & Endpoints | Android Status | Planned iOS Parity |
| :--- | :--- | :--- | :--- |
| **M1: Auth & Health** | Origin validation, OpenAPI `0.6.x` compatibility check, `POST /api/auth/login` (30-day TTL), `GET /api/auth/session`, `POST /api/auth/logout`, `/health` | Implemented (`ConnectScreen`, `KeystoreSessionStore`, `Gateway`) | `LoginView`, `KeychainSessionStore`, `URLSession` |
| **M2: Chat** | Local complete-only `/ws/chat` WebSocket; shared complete HTTP `POST /api/chat` with optional `session_id`; 32 KB message limit; no silent replay on disconnect | Working complete-turn chat implemented; incremental true streaming gated on `owly-backend#21` | Matching chat reducer & transport selection |
| **M3: History & Threads** | Employee-scoped `GET /api/history` and `GET /api/session/{thread_id}` resume flow; clear labeling of unsaved local WebSocket turns | Implemented (`HistoryScreen`, `OwlyViewModel.openThread`) | `HistoryView` + thread resume |
| **M4: Status, Cost & Memory** | Capability-gated `GET /api/status`, `GET /api/cost`, `GET /api/cost/timeline`, `GET /api/memory`, `POST /api/memory`, `DELETE /api/memory/{key}` | Implemented (`StatusScreen`, `MemoryScreen`) | `StatusView`, `MemoryView` |
| **M5: Cron & Config** | Capability-gated `GET /api/cron`, `POST /api/cron` (with host-execution confirmation), `DELETE /api/cron/{id}`, read-only `GET /api/config` | Implemented (`ScheduleScreen`, `ConfigScreen`) | `CronView`, `SettingsView` |
| **M6: Host-Owner OpenAI Settings** | Volatile owner session (`/api/auth/owner/*`), OpenAI API-key status/set/verify/clear (`/api/providers/openai-api/credential*`), browser-based ChatGPT device OAuth & model selection (`/api/providers/openai-codex/*`) | Implemented (`OwnerScreen` with in-memory `OwnerSession` & `OwnerCleanup`) | Matching `OpenAISettingsView` and volatile owner lifecycle |

## Local vs. Shared Transport Profiles

On connect and foreground resume, the client fetches `GET /api/openapi.json` and builds a `GatewayProfile` from the advertised operations:

| Gateway Mode | OpenAPI Surface | Chat Transport | Persistence & Operations |
| :--- | :--- | :--- | :--- |
| **Local Daemon** | 52 paths (`GET /ws/chat` advertised) | WebSocket `/ws/chat` (`done` / `error` complete-only in `v0.6.x`) | Single-turn replies unless history routes are advertised; full M4/M5 operational routes |
| **Shared Gateway** | 19 paths (filtered shared projection) | Complete HTTP `POST /api/chat` | Durable employee-scoped threads via `/api/history` & `/api/session/{thread_id}`; M6 host-owner OpenAI settings |

## Backend True-Streaming Gate

The Android `ChatTurn.accept` reducer is already structured for ordered `chunk`, `tool_call`, `tool_result`, `done`, and `error` frames. However, the pinned `v0.6.0` local backend emits only a single terminal `done` frame per turn. True token and tool streaming remains intentionally behind a separate `backend_true_streaming` capability gate (tracked in `owly-backend#21` and `owly-mobile#6`/`#7`).
