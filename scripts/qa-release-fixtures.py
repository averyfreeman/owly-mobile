#!/usr/bin/env python3
"""Run pinned local/shared daemon smoke tests in ephemeral, loopback-only fixtures."""

from __future__ import annotations

import contextlib
import http.server
import json
import os
from pathlib import Path
import runpy
import socket
import ssl
import subprocess
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.request

SCRIPTS = Path(__file__).resolve().parent
REPLY = "Owly release fixture reply."


class TestProvider(http.server.BaseHTTPRequestHandler):
    """Loopback OpenAI-compatible mock provider returning deterministic fixture replies."""

    def log_message(self, *_args):
        pass

    def do_POST(self):
        if self.path != "/v1/chat/completions" or self.headers.get("Authorization") != "Bearer qa-fixture":
            self.send_error(404)
            return
        request = json.loads(self.rfile.read(int(self.headers.get("Content-Length", "0"))))
        if request.get("stream") is True:
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream")
            self.end_headers()
            for content, finish in (("Owly release ", None), ("fixture reply.", None), ("", "stop")):
                event = {"choices": [{"index": 0, "delta": {"content": content}, "finish_reason": finish}]}
                self.wfile.write(("data: " + json.dumps(event) + "\n\n").encode())
                self.wfile.flush()
                if finish is None:
                    time.sleep(0.25)
            self.wfile.write(b"data: [DONE]\n\n")
            return
        body = json.dumps({
            "id": "qa-reply", "object": "chat.completion", "created": 0, "model": "qa-model",
            "choices": [{"index": 0, "message": {"role": "assistant", "content": REPLY}, "finish_reason": "stop"}],
            "usage": {"prompt_tokens": 1, "completion_tokens": 1, "total_tokens": 2},
        }).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


def quiet(*args, **kwargs):
    return subprocess.run(args, check=True, capture_output=True, timeout=30, **kwargs)


def check_ready(url, process, tls_context=None):
    """Poll a fixture process's /health endpoint until it responds 200 or exits."""
    for _ in range(60):
        if process.poll() is not None:
            raise RuntimeError("Fixture exited before becoming ready")
        try:
            with urllib.request.urlopen(url + "/health", context=tls_context, timeout=1) as response:
                if response.status == 200:
                    return
        except urllib.error.URLError as error:
            if isinstance(error.reason, ssl.SSLCertVerificationError):
                raise RuntimeError("Fixture certificate verification failed: " + error.reason.verify_message) from error
            time.sleep(0.5)
        except OSError:
            time.sleep(0.5)
    raise RuntimeError("Fixture did not become ready")


def tls_files(root):
    """Generate an ephemeral self-signed CA and leaf certificate for 127.0.0.1 and 10.0.2.2."""
    ca = root / "ca.crt"
    ca_key = root / "ca.key"
    key = root / "leaf.key"
    csr = root / "leaf.csr"
    cert = root / "leaf.crt"
    extensions = root / "leaf.conf"
    extensions.write_text(
        "basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\n"
        "subjectAltName=IP:127.0.0.1,IP:10.0.2.2\nextendedKeyUsage=serverAuth\n"
        "subjectKeyIdentifier=hash\nauthorityKeyIdentifier=keyid:always\n"
    )
    quiet("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-sha256", "-days", "1",
          "-subj", "/CN=Owly Android ephemeral QA CA", "-keyout", ca_key, "-out", ca,
          "-addext", "basicConstraints=critical,CA:TRUE", "-addext", "keyUsage=critical,keyCertSign,cRLSign",
          "-addext", "subjectKeyIdentifier=hash")
    quiet("openssl", "req", "-new", "-newkey", "rsa:2048", "-nodes", "-subj", "/CN=Owly Android QA",
          "-keyout", key, "-out", csr)
    quiet("openssl", "x509", "-req", "-in", csr, "-CA", ca, "-CAkey", ca_key, "-CAcreateserial",
          "-days", "1", "-sha256", "-extfile", extensions, "-out", cert)
    return ca, cert, key


def local_code(root):
    with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as control:
        control.settimeout(5)
        control.connect(str(root / f"owly-{os.getuid()}" / "control.sock"))
        control.sendall(b'{"op":"request_pairing_code"}\n')
        with control.makefile() as response:
            return json.loads(response.readline())["code"]


def isolated_gateway(root, stack, binary, provider_port, shared):
    name = "shared" if shared else "local"
    config = root / name
    config.mkdir()
    (config / "config.toml").write_text(
        f'api_url = "http://127.0.0.1:{provider_port}/v1"\n'
        'default_provider = "openai"\nopenai_api_key = "qa-fixture"\n'
        'default_model = "gpt-4o-mini"\ndefault_temperature = 0.0\n'
    )
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        port = listener.getsockname()[1]
    env = {"PATH": os.environ["PATH"], "TMPDIR": str(root)}
    # Do not give the fixture caller credentials such as API keys or signing environment variables.
    args = [binary, "daemon", "--config-dir", config, "--host", "127.0.0.1", "--port", str(port)]
    if shared:
        args.append("--shared")
    process = launch(stack, *args, env=env)
    check_ready(f"http://127.0.0.1:{port}", process)
    return config, port, env


def launch(stack, *args, **kwargs):
    process = subprocess.Popen(args, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
                               stderr=subprocess.DEVNULL, **kwargs)

    def stop():
        if process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()

    stack.callback(stop)
    return process


def main():
    """Run untrusted-CA rejection and trusted local/shared TLS smoke tests on an emulator."""
    binary = Path(sys.argv[1]).resolve(strict=True)
    serial = os.environ.get("ANDROID_SERIAL", "emulator-5554")
    apk = Path(os.environ["OWLY_RELEASE_APK"]).resolve(strict=True)
    with tempfile.TemporaryDirectory(prefix="owlyqa-", dir="/tmp") as directory, contextlib.ExitStack() as stack:
        root = Path(directory)
        ca, cert, key = tls_files(root)
        proxy = root / "proxy"
        quiet("go", "build", "-o", proxy, SCRIPTS / "release-fixture-proxy.go")
        provider = stack.enter_context(http.server.ThreadingHTTPServer(("127.0.0.1", 0), TestProvider))
        threading.Thread(target=provider.serve_forever, daemon=True).start()
        stack.callback(provider.shutdown)
        ports = {}
        configs = {}
        for profile in ("local", "shared"):
            config, target_port, fixture_env = isolated_gateway(root, stack, binary, provider.server_port, profile == "shared")
            configs[profile] = (config, fixture_env)
            address = root / f"{profile}-address"
            relay = launch(stack, proxy, str(target_port), cert, key, address)
            for _ in range(50):
                if address.is_file():
                    break
                if relay.poll() is not None:
                    raise RuntimeError("TLS fixture proxy exited")
                time.sleep(0.1)
            ports[profile] = address.read_text().rsplit(":", 1)[1]
            check_ready(f"https://127.0.0.1:{ports[profile]}", relay, ssl.create_default_context(cafile=str(ca)))

        subprocess.run(["adb", "-s", serial, "install", "-r", apk], check=True, capture_output=True)
        smoke = runpy.run_path(str(SCRIPTS / "smoke-release-flow.py"))
        device = smoke["Device"]("adb", serial)
        # TLS must fail before installing trust. The placeholder never reaches the gateway.
        device.run("shell", "pm", "clear", smoke["PACKAGE"])
        device.run("shell", "am", "start", "-W", "-n", smoke["ACTIVITY"])
        device.enter("Gateway URL", f"https://10.0.2.2:{ports['local']}")
        device.enter("Pairing code or invitation", "123456")
        device.tap("Pair")
        device.find("The gateway certificate could not be verified.")
        device.run("shell", "pm", "clear", smoke["PACKAGE"])
        print("PASS release APK rejected the untrusted fixture CA", flush=True)
        quiet("bash", SCRIPTS / "trust-release-fixture-ca.sh", serial, ca)

        env = dict(os.environ, OWLY_BACKEND_CA_CERT=str(ca), ANDROID_SERIAL=serial)
        for profile in ("local", "shared"):
            port = ports[profile]
            config, fixture_env = configs[profile]
            pairing = local_code(root) if profile == "local" else json.loads(
                quiet(binary, "invite", "--config-dir", config, env=fixture_env).stdout
            )["code"]
            env.update({
                f"OWLY_SMOKE_{profile.upper()}_GATEWAY_URL": f"https://10.0.2.2:{port}",
                f"OWLY_SMOKE_{profile.upper()}_HOST_URL": f"https://127.0.0.1:{port}",
                f"OWLY_SMOKE_{profile.upper()}_PAIRING_CODE": pairing,
                f"OWLY_SMOKE_{profile.upper()}_EXPECTED_REPLY": REPLY,
            })
        subprocess.run(["bash", SCRIPTS / "qa-android-release.sh"], env=env, check=True)


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError, KeyError, ValueError, subprocess.SubprocessError) as error:
        # No child process output or environment is included in shared logs.
        message = str(error) if isinstance(error, RuntimeError) else type(error).__name__
        sys.exit(f"Signed fixture QA failed: {message}")
