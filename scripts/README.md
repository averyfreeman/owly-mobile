# Android build and QA entry points

All Android commands run from the repository root and use the pinned wrapper in
`android/gradle/wrapper/gradle-wrapper.properties` (Gradle 8.13). The scripts
select a local JDK 17 installation and never print authentication headers.

```sh
scripts/bootstrap-android.sh
scripts/ci-android.sh
scripts/qa-android.sh --serial emulator-5570 --no-build
scripts/release-apk.sh
scripts/verify-release-apk.sh --apk artifacts/android-release/app-release.apk --require-signed
```

`release-apk.sh` leaves local releases unsigned unless all four protected
variables are present: `OWLY_RELEASE_KEYSTORE`,
`OWLY_RELEASE_KEYSTORE_PASSWORD`, `OWLY_RELEASE_KEY_ALIAS`, and
`OWLY_RELEASE_KEY_PASSWORD`. The protected workflow provides these, verifies
the public `OWLY_RELEASE_CERT_SHA256` fingerprint, and uses the workflow run
number as the APK version code. The scripts do not publish directly.

The protected workflow runs `qa-release-fixtures.py` with the checksum-verified
backend release binary. It starts disposable local and shared daemons and a
deterministic provider on loopback. The signed APK must reject the test CA
before it is added to the API 36 emulator's system trust store. Then both
profiles must pass chat, restart, and sign-out before the installed APK is
compared with the release asset. Use a disposable emulator for this check.

The fixture server is intentionally synthetic and local-only:

```sh
python3 scripts/fixture-server.py
```

It accepts pairing code `246810`, uses the non-secret token
`owly_fixture_token_v1`, and reads the committed OpenAPI snapshot. It never logs
request bodies or headers. Use `OWLY_FIXTURE_CONTRACT` to select a local/shared
snapshot without copying credentials into fixtures.

`backend-tls-gate.sh` is opt-in and requires an `https://` URL. It compares
`GET /api/openapi.json` with the pinned snapshot; set `OWLY_RUN_AUTH_GATE=1` and
`OWLY_PAIRING_CODE` only for an explicitly authorized test account. It logs only
pass/fail evidence.
