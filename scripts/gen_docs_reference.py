#!/usr/bin/env python3
"""Generate deterministic Kotlin KDoc and OpenAPI parity reference pages for Starlight.

Reads Android Kotlin sources under ``android/app/src/main/java/com/owly/mobile/``
and the pinned OpenAPI 3.1 contract under ``contracts/`` and ``docs/`` using
only the Python 3 standard library, writing Markdown pages under
``site/src/content/docs/reference/``.
"""

from __future__ import annotations

from dataclasses import dataclass, field
import json
from pathlib import Path
import re
import sys
from typing import Any


ROOT = Path(__file__).resolve().parents[1]
KOTLIN_DIR = ROOT / "android" / "app" / "src" / "main" / "java" / "com" / "owly" / "mobile"
CONTRACT_LOCK = ROOT / "contracts" / "contract.lock.json"
CONTRACT_SPEC = ROOT / "contracts" / "openapi.json"
DOCS_SPEC = ROOT / "docs" / "openapi.json"
LOCAL_FIXTURE = ROOT / "contracts" / "fixtures" / "v0.6.0" / "http" / "openapi-local.json"
SHARED_FIXTURE = ROOT / "contracts" / "fixtures" / "v0.6.0" / "http" / "openapi-shared.json"
OUT_DIR = ROOT / "site" / "src" / "content" / "docs" / "reference"

KDOC_BLOCK_RE = re.compile(r"/\*\*(.*?)\*/", re.DOTALL)
DECL_RE = re.compile(
    r"^(?:(?:public|internal|protected|private|open|abstract|sealed|data|enum|value|inline|suspend|const|override)\s+)*"
    r"(?P<kind>class|interface|object|fun|val|var)\s+"
    r"(?:<[^>]+>\s+)?"
    r"(?P<name>[A-Za-z_][A-Za-z0-9_]*)"
)
HTTP_METHODS = ("get", "post", "put", "delete", "patch")


@dataclass
class KDocEntry:
    """Parsed KDoc comment attached to a Kotlin declaration."""

    file_name: str
    kind: str
    name: str
    signature: str
    annotations: list[str] = field(default_factory=list)
    summary: list[str] = field(default_factory=list)
    params: list[tuple[str, str]] = field(default_factory=list)
    properties: list[tuple[str, str]] = field(default_factory=list)
    returns: list[str] = field(default_factory=list)
    throws: list[tuple[str, str]] = field(default_factory=list)


def clean_kdoc_lines(raw_block: str) -> list[str]:
    """Strip leading KDoc asterisks and surrounding whitespace from a comment body."""
    lines: list[str] = []
    for raw_line in raw_block.splitlines():
        stripped = raw_line.strip()
        if stripped.startswith("*"):
            stripped = stripped[1:].lstrip()
        lines.append(stripped)
    while lines and not lines[0]:
        lines.pop(0)
    while lines and not lines[-1]:
        lines.pop()
    return lines


def parse_kdoc_body(lines: list[str]) -> tuple[list[str], list[tuple[str, str]], list[tuple[str, str]], list[str], list[tuple[str, str]]]:
    """Split cleaned KDoc lines into summary paragraphs and structured tag entries."""
    summary: list[str] = []
    params: list[tuple[str, str]] = []
    properties: list[tuple[str, str]] = []
    returns: list[str] = []
    throws: list[tuple[str, str]] = []

    current_tag: str | None = None
    for line in lines:
        if line.startswith("@param "):
            parts = line[len("@param ") :].strip().split(None, 1)
            params.append((parts[0], parts[1] if len(parts) > 1 else ""))
            current_tag = "param"
        elif line.startswith("@property "):
            parts = line[len("@property ") :].strip().split(None, 1)
            properties.append((parts[0], parts[1] if len(parts) > 1 else ""))
            current_tag = "property"
        elif line.startswith("@return "):
            returns.append(line[len("@return ") :].strip())
            current_tag = "return"
        elif line.startswith("@throws "):
            parts = line[len("@throws ") :].strip().split(None, 1)
            throws.append((parts[0], parts[1] if len(parts) > 1 else ""))
            current_tag = "throws"
        elif current_tag is None:
            summary.append(line)
        elif line:
            if current_tag == "param" and params:
                k, v = params[-1]
                params[-1] = (k, f"{v} {line}".strip())
            elif current_tag == "property" and properties:
                k, v = properties[-1]
                properties[-1] = (k, f"{v} {line}".strip())
            elif current_tag == "return" and returns:
                returns[-1] = f"{returns[-1]} {line}".strip()
            elif current_tag == "throws" and throws:
                k, v = throws[-1]
                throws[-1] = (k, f"{v} {line}".strip())
    return summary, params, properties, returns, throws


def extract_declaration(tail: str) -> tuple[list[str], str, str, str] | None:
    """Extract annotations, kind, symbol name, and compact signature following a KDoc block."""
    annotations: list[str] = []
    decl_lines: list[str] = []
    for raw_line in tail.splitlines():
        line = raw_line.strip()
        if not line:
            if decl_lines:
                break
            continue
        if line.startswith("@") and not decl_lines:
            annotations.append(line)
            continue
        if not decl_lines:
            if not DECL_RE.match(line):
                return None
            decl_lines.append(line)
            if "{" in line or " = " in line or (")" in line and not line.endswith(",")):
                break
        else:
            decl_lines.append(line)
            if "{" in line or ") :" in line or line.endswith(")") or " = " in line:
                break
    if not decl_lines:
        return None
    joined = " ".join(decl_lines)
    match = DECL_RE.match(joined)
    if not match:
        return None
    signature = joined.split("{", 1)[0].strip()
    if " = " in signature and match.group("kind") != "val":
        signature = signature.split(" = ", 1)[0].strip()
    elif match.group("kind") == "val" and " = " in signature:
        signature = signature.split(" = ", 1)[0].strip()
    signature = re.sub(r"\s+", " ", signature)
    return annotations, match.group("kind"), match.group("name"), signature


def parse_kotlin_file(path: Path) -> list[KDocEntry]:
    """Parse all KDoc-annotated declarations in a single Kotlin source file."""
    source = path.read_text(encoding="utf-8")
    entries: list[KDocEntry] = []
    for match in KDOC_BLOCK_RE.finditer(source):
        tail = source[match.end() :]
        extracted = extract_declaration(tail)
        if extracted is None:
            continue
        annotations, kind, name, signature = extracted
        lines = clean_kdoc_lines(match.group(1))
        summary, params, properties, returns, throws = parse_kdoc_body(lines)
        entries.append(
            KDocEntry(
                file_name=path.name,
                kind=kind,
                name=name,
                signature=signature,
                annotations=annotations,
                summary=summary,
                params=params,
                properties=properties,
                returns=returns,
                throws=throws,
            )
        )
    return entries


def format_kdoc_prose(lines: list[str]) -> str:
    """Convert KDoc inline ``[Symbol]`` references to Markdown inline code."""
    paragraphs: list[str] = []
    current: list[str] = []
    for line in lines:
        if not line:
            if current:
                paragraphs.append(" ".join(current))
                current = []
        else:
            current.append(line)
    if current:
        paragraphs.append(" ".join(current))
    rendered = "\n\n".join(paragraphs)
    return re.sub(r"(?<!`)\[([A-Za-z0-9_.]+)\](?!\()", r"`\1`", rendered)


def render_kotlin_reference() -> str:
    """Render ``site/src/content/docs/reference/kotlin-client.md`` from KDoc blocks."""
    kt_files = sorted(KOTLIN_DIR.glob("*.kt"))
    by_file: list[tuple[Path, list[KDocEntry]]] = [(f, parse_kotlin_file(f)) for f in kt_files]
    total_entries = sum(len(items) for _, items in by_file)

    out: list[str] = [
        "---",
        "title: Kotlin Client Reference",
        "description: Generated KDoc API reference for the Owly Android Kotlin/Compose client.",
        "---",
        "",
        "<!-- Generated by scripts/gen_docs_reference.py. Do not edit by hand. -->",
        "",
        f"Extracted **{total_entries} documented Kotlin declarations** across **{len(by_file)} source files** under `android/app/src/main/java/com/owly/mobile/`.",
        "",
        "## Module Index",
        "",
        "| Source File | Documented Symbols |",
        "| :--- | ---: |",
    ]
    for kt_file, items in by_file:
        anchor = kt_file.name.lower().replace(".", "")
        out.append(f"| [`{kt_file.name}`](#{anchor}) | {len(items)} |")
    out.append("")

    for kt_file, items in by_file:
        out.append(f"## `{kt_file.name}`")
        out.append("")
        out.append(f"Source: `android/app/src/main/java/com/owly/mobile/{kt_file.name}`")
        out.append("")
        for entry in items:
            badge = f" (`{' '.join(entry.annotations)}`)" if entry.annotations else ""
            out.append(f"### `{entry.name}`{badge}")
            out.append("")
            out.append("```kotlin")
            for ann in entry.annotations:
                out.append(ann)
            out.append(entry.signature)
            out.append("```")
            out.append("")
            if entry.summary:
                out.append(format_kdoc_prose(entry.summary))
                out.append("")
            if entry.properties:
                out.append("**Properties:**")
                for prop_name, prop_desc in entry.properties:
                    out.append(f"- `{prop_name}` — {format_kdoc_prose([prop_desc])}")
                out.append("")
            if entry.params:
                out.append("**Parameters:**")
                for param_name, param_desc in entry.params:
                    out.append(f"- `{param_name}` — {format_kdoc_prose([param_desc])}")
                out.append("")
            if entry.returns:
                out.append(f"**Returns:** {format_kdoc_prose(entry.returns)}")
                out.append("")
            if entry.throws:
                out.append("**Throws:**")
                for exc_name, exc_desc in entry.throws:
                    out.append(f"- `{exc_name}` — {format_kdoc_prose([exc_desc])}")
                out.append("")

    return "\n".join(out).rstrip() + "\n"


def classify_milestone(path: str) -> str:
    """Assign an OpenAPI path to its Owly Mobile parity milestone bucket."""
    if path in {"/health", "/api/health", "/api/auth/login", "/api/auth/session", "/api/auth/logout"}:
        return "M1: Auth & Health"
    if path in {"/api/chat", "/ws/chat"}:
        return "M2: Chat"
    if path in {"/api/history", "/api/session/{thread_id}"}:
        return "M3: History & Threads"
    if path == "/api/status" or path.startswith("/api/cost") or path.startswith("/api/memory"):
        return "M4: Status, Cost & Memory"
    if path.startswith("/api/cron") or path == "/api/config":
        return "M5: Cron & Config"
    if (
        path.startswith("/api/auth/owner")
        or path == "/api/providers"
        or path.startswith("/api/providers/openai-api")
        or path.startswith("/api/providers/openai-codex")
    ):
        return "M6: Host-Owner OpenAI Settings"
    if path in {"/api/openapi.json", "/api/events"}:
        return "Contract Tooling & Diagnostics"
    return "Other Backend Routes (Out of Mobile Scope)"


def extract_operations(spec: dict[str, Any]) -> dict[tuple[str, str], dict[str, Any]]:
    """Return a map of ``(METHOD, path)`` to OpenAPI operation objects."""
    ops: dict[tuple[str, str], dict[str, Any]] = {}
    for path, path_item in spec.get("paths", {}).items():
        if not isinstance(path_item, dict):
            continue
        for method in HTTP_METHODS:
            op = path_item.get(method)
            if isinstance(op, dict):
                ops[(method.upper(), path)] = op
    return ops


def format_security(op: dict[str, Any]) -> str:
    """Render concise auth scheme labels from an OpenAPI operation's security list."""
    sec = op.get("security")
    if sec == []:
        return "None"
    if not sec:
        return "Bearer (default)"
    names: list[str] = []
    for entry in sec:
        if isinstance(entry, dict):
            names.extend(entry.keys())
    return ", ".join(f"`{name}`" for name in names) if names else "None"


def render_openapi_reference() -> str:
    """Render ``site/src/content/docs/reference/openapi.md`` from pinned OpenAPI JSON."""
    lock = json.loads(CONTRACT_LOCK.read_text(encoding="utf-8"))
    contract_bytes = CONTRACT_SPEC.read_bytes()
    if DOCS_SPEC.exists() and DOCS_SPEC.read_bytes() != contract_bytes:
        raise RuntimeError("contracts/openapi.json and docs/openapi.json are out of sync")

    spec = json.loads(contract_bytes.decode("utf-8"))
    local_spec = json.loads(LOCAL_FIXTURE.read_text(encoding="utf-8")) if LOCAL_FIXTURE.exists() else spec
    shared_spec = json.loads(SHARED_FIXTURE.read_text(encoding="utf-8")) if SHARED_FIXTURE.exists() else {"paths": {}}

    all_ops = extract_operations(spec)
    local_ops = extract_operations(local_spec)
    shared_ops = extract_operations(shared_spec)

    milestone_order = [
        "M1: Auth & Health",
        "M2: Chat",
        "M3: History & Threads",
        "M4: Status, Cost & Memory",
        "M5: Cron & Config",
        "M6: Host-Owner OpenAI Settings",
        "Contract Tooling & Diagnostics",
        "Other Backend Routes (Out of Mobile Scope)",
    ]
    grouped: dict[str, list[tuple[str, str, dict[str, Any]]]] = {m: [] for m in milestone_order}
    for (method, path), op in sorted(all_ops.items(), key=lambda item: (item[0][1], item[0][0])):
        grouped[classify_milestone(path)].append((method, path, op))

    backend_meta = lock["backend"]
    mobile_meta = lock["mobile"]

    out: list[str] = [
        "---",
        "title: OpenAPI Parity Reference",
        "description: Generated OpenAPI 3.1 endpoint matrix and local/shared profile coverage for Owly Mobile.",
        "---",
        "",
        "<!-- Generated by scripts/gen_docs_reference.py. Do not edit by hand. -->",
        "",
        "This page is generated directly from `contracts/contract.lock.json`, `contracts/openapi.json` (mirrored in `docs/openapi.json`), and the versioned local/shared OpenAPI profile fixtures.",
        "",
        "## Pinned Contract Metadata",
        "",
        "| Field | Value |",
        "| :--- | :--- |",
        f"| Backend Repository | `{backend_meta['repository']}` |",
        f"| Backend Contract Version | `{backend_meta['version']}` (client accepts `0.6.x`) |",
        f"| Pinned Release Commit | `{backend_meta['commit']}` |",
        f"| OpenAPI Version | `{mobile_meta['openapi']}` |",
        f"| Local Profile Paths | {len(local_spec.get('paths', {}))} paths ({len(local_ops)} operations) |",
        f"| Shared Profile Paths | {len(shared_spec.get('paths', {}))} paths ({len(shared_ops)} operations) |",
        f"| Snapshot SHA-256 | `{mobile_meta['snapshot_sha256']}` |",
        "",
        "Verify or refresh the pinned snapshot deterministically via:",
        "",
        "```bash",
        "python3 scripts/contracts.py check --backend ../owly-backend",
        "```",
        "",
        "## Milestone Endpoint Matrix",
        "",
    ]

    for milestone in milestone_order:
        rows = grouped[milestone]
        if not rows:
            continue
        out.append(f"### {milestone}")
        out.append("")
        out.append("| Method | Path | Local | Shared | Security | Summary |")
        out.append("| :--- | :--- | :---: | :---: | :--- | :--- |")
        for method, path, op in rows:
            in_local = "Yes" if (method, path) in local_ops else "No"
            in_shared = "Yes" if (method, path) in shared_ops else "No"
            shared_op = shared_ops.get((method, path))
            summary = str(op.get("summary") or op.get("description") or "").replace("|", "\\|").strip()
            if shared_op and shared_op.get("security") != op.get("security"):
                sec_text = f"Local: {format_security(op)}; Shared: {format_security(shared_op)}"
            else:
                sec_text = format_security(op)
            out.append(f"| `{method}` | `{path}` | {in_local} | {in_shared} | {sec_text} | {summary} |")
        out.append("")

    return "\n".join(out).rstrip() + "\n"


def main() -> int:
    """Generate Kotlin KDoc and OpenAPI parity Markdown reference pages."""
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    kotlin_md = render_kotlin_reference()
    openapi_md = render_openapi_reference()
    (OUT_DIR / "kotlin-client.md").write_text(kotlin_md, encoding="utf-8")
    (OUT_DIR / "openapi.md").write_text(openapi_md, encoding="utf-8")
    print(f"gen_docs_reference: wrote {OUT_DIR / 'kotlin-client.md'} and {OUT_DIR / 'openapi.md'}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
