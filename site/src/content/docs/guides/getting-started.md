---
title: Getting Started
description: Bootstrap the Android toolchain, verify the pinned OpenAPI contract, and run local tests or fixtures for Owly Mobile.
---

Owly Mobile ships a standalone Android client built with **Kotlin 2.3.0**, **Jetpack Compose Material 3**, **AGP 8.13.2**, **Gradle 8.13**, **JDK 17**, and **Android SDK 36 (`minSdk 26`)**.

## Prerequisites

- **JDK 17** (resolved automatically by `scripts/android-env.sh`)
- **Android SDK 36** (`platforms;android-36`, `build-tools;36.0.0`, `platform-tools`)
- **Python 3** (stdlib only for contract checks, fixtures, and doc generation)
- **Node.js 24 & pnpm 12** (only if building the Starlight documentation site locally)

## 1. Bootstrap & Verify Toolchain

Run the reproducible bootstrap script from the repository root:

```bash
scripts/bootstrap-android.sh
```

Set `OWLY_BOOTSTRAP_INSTALL_SDK=1` if you want the script to install the pinned SDK platform and build tools automatically via `sdkmanager`.

## 2. Check the Pinned Backend Contract

Owly Mobile pins `owly-backend` `v0.6.0` (commit `abcca445788ba23de1f7980aa407d35c53625fba`) in `contracts/contract.lock.json`. Verify byte-level alignment against a sibling `../owly-backend` checkout:

```bash
python3 scripts/contracts.py check --backend ../owly-backend
```

## 3. Run Unit Tests, Lint & Build

Use the pinned Gradle wrapper (`android/gradlew`) or the all-in-one CI script:

```bash
scripts/ci-android.sh
```

Or run targeted Gradle tasks directly (with JDK 17 active):

```bash
./android/gradlew -p android :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

## 4. Pair Against the Synthetic Local Fixture

For rapid UI verification without a live daemon, start the local-only synthetic fixture server:

```bash
python3 scripts/fixture-server.py
```

The fixture prints `FIXTURE_BASE_URL`, accepts synthetic pairing code `246810`, issues the non-secret token `owly_fixture_token_v1`, and never logs request headers or bodies. Debug builds permit `http://127.0.0.1:*` and `http://10.0.2.2:*` (Android emulator host alias); release builds strictly require HTTPS/WSS.

## 5. Build the Documentation Site Locally

```bash
python3 scripts/gen_docs_reference.py
pnpm --dir site install
pnpm --dir site dev
```
