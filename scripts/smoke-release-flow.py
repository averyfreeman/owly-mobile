#!/usr/bin/env python3
"""Exercise the installed release APK against a deterministic TLS gateway."""

from __future__ import annotations

import os
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path
from urllib.parse import urlsplit
from xml.etree import ElementTree


PACKAGE = "com.owly.mobile"
ACTIVITY = f"{PACKAGE}/.MainActivity"
PROMPT = "Owly release smoke"
BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")


class SmokeFailure(Exception):
    """Raised when an ADB UI smoke assertion or prerequisite check fails."""

    pass


class Device:
    """Minimal ADB and uiautomator wrapper for driving the installed Android APK."""

    def __init__(self, adb_path: str, serial: str) -> None:
        self.adb = [adb_path, "-s", serial]

    def run(self, *arguments: str) -> str:
        try:
            return subprocess.run(
                [*self.adb, *arguments],
                capture_output=True,
                text=True,
                check=True,
                timeout=20,
            ).stdout
        except (OSError, subprocess.SubprocessError) as error:
            raise SmokeFailure("ADB command failed or timed out.") from error

    def find(self, text: str, timeout: int = 25) -> tuple[int, int]:
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            try:
                output = self.run("exec-out", "uiautomator", "dump", "/dev/tty")
                start = output.index("<hierarchy")
                end = output.index("</hierarchy>", start) + len("</hierarchy>")
                tree = ElementTree.fromstring(output[start:end])
            except (ValueError, ElementTree.ParseError, SmokeFailure):
                time.sleep(0.6)
                continue
            for node in tree.iter("node"):
                if node.get("package") != PACKAGE or text not in (node.get("text"), node.get("content-desc")):
                    continue
                match = BOUNDS.fullmatch(node.get("bounds", ""))
                if match:
                    left, top, right, bottom = (int(value) for value in match.groups())
                    if right > left and bottom > top:
                        return (left + right) // 2, (top + bottom) // 2
            time.sleep(0.6)
        raise SmokeFailure("The current screen did not show the expected control or result.")

    def tap(self, label: str) -> None:
        x, y = self.find(label)
        self.run("shell", "input", "tap", str(x), str(y))

    def enter(self, label: str, value: str) -> None:
        # ADB forwards input through a device shell. Limit the argument to the
        # fixture URL/code alphabet and never echo command output.
        if not re.fullmatch(r"[A-Za-z0-9:/._ -]+", value):
            raise SmokeFailure("Unsupported fixture input.")
        self.tap(label)
        self.run("shell", "input", "text", value.replace(" ", "%s"))


def smoke() -> None:
    """Pair, send a chat prompt, verify restart persistence, and sign out on the device."""
    serial = os.environ.get("ANDROID_SERIAL", "")
    origin = os.environ.get("OWLY_SMOKE_GATEWAY_URL", "")
    pairing = os.environ.get("OWLY_SMOKE_PAIRING_CODE", "")
    expected = os.environ.get("OWLY_SMOKE_EXPECTED_REPLY", "")
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    adb = str(Path(sdk) / "platform-tools" / "adb") if sdk else shutil.which("adb")
    uri = urlsplit(origin)
    if not serial or not adb:
        raise SmokeFailure("Set ANDROID_SERIAL and configure the Android SDK.")
    if not (uri.scheme == "https" and uri.hostname and uri.username is None and not uri.query
            and not uri.fragment and uri.path in ("", "/")):
        raise SmokeFailure("An HTTPS smoke gateway origin is required.")
    if not re.fullmatch(r"[A-Za-z0-9_-]{6,256}", pairing) or not expected:
        raise SmokeFailure("A fixture pairing code and expected fixture reply are required.")

    device = Device(adb, serial)
    device.run("shell", "am", "force-stop", PACKAGE)
    device.run("shell", "am", "start", "-W", "-n", ACTIVITY)
    device.enter("Gateway URL", origin)
    device.enter("Pairing code or invitation", pairing)
    device.tap("Pair")
    device.enter("Message", PROMPT)
    device.tap("Send")
    device.find(expected, timeout=45)
    print("PASS Release APK paired and received the expected chat reply over TLS")

    device.run("shell", "am", "force-stop", PACKAGE)
    device.run("shell", "am", "start", "-W", "-n", ACTIVITY)
    device.find("Message")
    print("PASS Release APK restored its session after process restart")

    device.tap("Settings")
    device.tap("Sign out")
    device.find("Pair")
    print("PASS Release APK signed out")


if __name__ == "__main__":
    try:
        smoke()
    except (ValueError, SmokeFailure) as error:
        print(f"Release UI smoke failed: {error}", file=sys.stderr)
        sys.exit(1)
