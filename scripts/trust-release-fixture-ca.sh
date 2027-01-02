#!/usr/bin/env bash
# @file trust-release-fixture-ca.sh
# @brief Provision an ephemeral test CA certificate in an API 36 Android emulator.
# @description
#   Binds a temporary Conscrypt APEX CA overlay across zygote and usap mount
#   namespaces for release TLS fixture testing. The overlay disappears at shutdown.
# @arg $1 string Emulator ADB serial number.
# @arg $2 path Path to the PEM-encoded test CA certificate.
set -euo pipefail
serial="${1:?emulator serial required}"
ca="${2:?CA path required}"
[ "$(adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r')" = 1 ]
[ "$(adb -s "$serial" shell getprop ro.build.version.sdk | tr -d '\r')" = 36 ]
name="$(openssl x509 -in "$ca" -subject_hash_old -noout).0"
[[ "$name" =~ ^[0-9a-f]{8}\.0$ ]]

adb -s "$serial" root >/dev/null
adb -s "$serial" wait-for-device
[ "$(adb -s "$serial" shell id -u | tr -d '\r')" = 0 ]
remote="$(adb -s "$serial" shell mktemp -d /data/local/tmp/owly-ca.XXXXXX | tr -d '\r')"
[[ "$remote" =~ ^/data/local/tmp/owly-ca\.[[:alnum:]]+$ ]]
adb -s "$serial" push "$ca" "$remote/anchor.pem" >/dev/null
adb -s "$serial" shell sh -s "$remote" "$name" <<'ANDROID'
set -eu
overlay="$1"
anchor="$2"
store=/apex/com.android.conscrypt/cacerts
# Android 14+ uses the Conscrypt APEX. Bind in zygote namespaces so newly
# launched apps see the store, preserving the normal system CA certificates.
cp -p "$store"/* "$overlay/"
mv "$overlay/anchor.pem" "$overlay/$anchor"
chmod 755 "$overlay"
chmod 644 "$overlay/$anchor"
chown root:root "$overlay" "$overlay/$anchor"
chcon u:object_r:system_file:s0 "$overlay" "$overlay"/*
zygotes="$(pidof zygote64 zygote || true)"
[ -n "$zygotes" ]
mounted=" "
for pid in $zygotes $(pidof usap64 usap32 || true); do
    # The emulator may have pre-forked app processes before fixture setup.
    namespace="$(readlink "/proc/$pid/ns/mnt")" || continue
    case "$mounted" in *" $namespace "*) continue ;; esac
    if nsenter -t "$pid" -m -- mount -o bind "$overlay" "$store"; then
        mounted="$mounted$namespace "
    elif [ -d "/proc/$pid" ]; then
        exit 1
    fi
done
[ "$mounted" != " " ]
ANDROID
