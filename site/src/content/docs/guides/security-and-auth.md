---
title: Security & Authentication
description: Transport security (TLS/WSS), Android Keystore / iOS Keychain session storage, and volatile M6 host-owner token isolation.
---

Owly Mobile acts as a remote client to an `owlyd` gateway—never running a local daemon socket on the phone. Its security model enforces strict transport encryption, hardware-backed credential storage, and complete separation between employee sessions and host-owner privileges.

## 1. TLS & Origin Validation

- **Release Builds (HTTPS / WSS Only):** Android `network_security_config.xml` blocks cleartext traffic globally, and `gatewayOrigin()` rejects any non-HTTPS URL, embedded credentials (`user:pass@`), non-root paths, query strings, or fragments.
- **Debug Builds:** Allow cleartext loopback (`127.0.0.1`) and Android emulator host alias (`10.0.2.2`) exclusively for local fixture and instrumentation testing.
- **No Redirects or Auto-Replay:** The shared `OkHttpClient` disables HTTP/SSL redirects (`followRedirects(false)`, `followSslRedirects(false)`) and disables automatic connection failure retries (`retryOnConnectionFailure(false)`), preventing bearer token leakage across origins and preventing silent duplicate chat turns.
- **Contract Compatibility Gate:** Before authenticated calls, the client checks `GET /api/openapi.json` for OpenAPI `3.1.x` and gateway minor line `0.6.x`. Incompatible or unreachable gateways leave saved credentials intact rather than wiping the device.

## 2. 30-Day Employee Session & Hardware-Backed Storage

1. **Pairing (`POST /api/auth/login`):** Submits the 6-digit local pairing code or shared invitation code via `X-Pairing-Code` with `{"client": "mobile-android", "ttl_secs": 2592000}`.
2. **Encrypted Storage:**
   - **Android (`KeystoreSessionStore`):** Generates an AES-256-GCM key inside `AndroidKeyStore` (alias `owly.gateway.session`) and writes the 12-byte IV plus ciphertext atomically via `AtomicFile` into `context.noBackupFilesDir`, excluding it from cloud and ADB backups.
   - **iOS (Planned Parity):** Stores the identical session fields (`origin`, `token`, `expiresAt`) in the iOS Keychain with device-only accessibility.
3. **Foreground Validation & Sign-Out:**
   - On launch and `MainActivity.onStart()`, `OwlyViewModel.foreground()` validates the token via `GET /api/auth/session`.
   - On Sign Out, the app attempts best-effort `POST /api/auth/logout` (4-second timeout), atomically overwrites the session file with empty bytes, deletes the Keystore alias, and removes the file.

## 3. Volatile Host-Owner Token (Milestone M6)

Remote provider administration (OpenAI API keys and ChatGPT Codex OAuth) requires elevated host-owner authorization:

1. The host operator runs `owlyd owner-code` on the gateway server and enters the single-use code into **Settings → OpenAI** over HTTPS.
2. The client exchanges the code via `POST /api/auth/owner/exchange` and holds the returned `OwnerSession` **exclusively in process memory**—never writing it to Keystore, Keychain, or disk.
3. **Automatic & Manual Revocation:**
   - Leaving the OpenAI screen (`DisposableEffect` -> `OwnerCleanup.revoke()`) cancels any pending OAuth flow and calls `POST /api/auth/owner/logout`.
   - A countdown timer automatically revokes and locks the session upon expiry (capped at 15 minutes / `900_000 ms`).
   - Any HTTP `401` response, manual lock tap, or app process restart immediately drops the owner token.
4. **Key Material Protection:** API keys submitted via `PUT /api/providers/openai-api/credential` are never echoed back; `GET` returns only non-secret metadata (`configured`, `source`, `selected`, `stored`). Keys supplied through the host daemon's environment cannot be removed from mobile.

## 4. Zero Secret Logging

Access tokens, pairing codes, invitation codes, API keys, host-owner tokens, message bodies, and credentialed URLs are never logged. `errorText()` maps all HTTP, TLS, and IO exceptions to redacted user-facing messages, and `scripts/qa-android.sh` scrubs captured `logcat` artifacts automatically.
