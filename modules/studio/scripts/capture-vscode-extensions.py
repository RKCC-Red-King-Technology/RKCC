#!/usr/bin/env python3
"""RKCC Studio — VS Code Extension Capture Script.

Safely discovers locally installed VS Code extensions across standard VS Code,
VS Code Insiders, VS Code CLI, and explicitly supplied extension directories,
extracts read-only manifest metadata, analyzes preliminary compatibility, and
emits a versioned JSON or CSV inventory without executing third-party code.
"""

from __future__ import annotations

import argparse
import csv
import fnmatch
import json
import os
import platform
import re
import shutil
import subprocess
import sys
import tempfile
from dataclasses import dataclass, field
from datetime import datetime, timezone
from pathlib import Path
from typing import Any
from urllib.parse import urlparse

SCHEMA_VERSION = "1.0.0"
MAX_MANIFEST_BYTES = 2 * 1024 * 1024
MAX_NLS_BYTES = 1024 * 1024
CLI_TIMEOUT_SECONDS = 15


@dataclass(frozen=True)
class DiscoverySourceInfo:
    source_id: str
    source_type: str
    location: str
    available: bool
    discovered_count: int = 0
    notes: str = ""

    def to_dict(self) -> dict[str, Any]:
        return {
            "sourceId": self.source_id,
            "sourceType": self.source_type,
            "location": self.location,
            "available": self.available,
            "discoveredCount": self.discovered_count,
            "notes": self.notes,
        }


@dataclass
class DiscoveredLocation:
    extension_dir: Path | None
    source_type: str
    cli_identifier: str | None = None
    cli_version: str | None = None
    extra_cli_versions: list[str] = field(default_factory=list)


def current_platform_name() -> str:
    system = platform.system().lower()
    if system == "windows":
        return "windows"
    if system == "darwin":
        return "macos"
    return system or "linux"


def default_vscode_extensions_dir() -> Path:
    return Path.home() / ".vscode" / "extensions"


def default_insiders_extensions_dir() -> Path:
    return Path.home() / ".vscode-insiders" / "extensions"


def default_inventory_output_path() -> Path:
    system = current_platform_name()
    if system == "windows":
        base = os.environ.get("LOCALAPPDATA")
        root = Path(base) if base else (Path.home() / "AppData" / "Local")
        return root / "RKCCStudio" / "extensions" / "inventories" / "extensions-inventory.json"
    if system == "macos":
        return (
            Path.home()
            / "Library"
            / "Application Support"
            / "RKCCStudio"
            / "extensions"
            / "inventories"
            / "extensions-inventory.json"
        )
    xdg_data = os.environ.get("XDG_DATA_HOME")
    root = Path(xdg_data) if xdg_data else (Path.home() / ".local" / "share")
    return root / "rkcc-studio" / "extensions" / "inventories" / "extensions-inventory.json"


def resolve_vscode_cli_executable() -> str | None:
    for candidate in ("code.cmd", "code") if os.name == "nt" else ("code",):
        resolved = shutil.which(candidate)
        if resolved:
            return resolved
    return None


def discover_via_vscode_cli(
    warnings: list[str],
    cli_executable: str | None = None,
) -> tuple[DiscoverySourceInfo, dict[str, list[str]]]:
    """Query `code --list-extensions --show-versions` without invoking a shell."""
    exe = cli_executable or resolve_vscode_cli_executable()
    command_label = "code --list-extensions --show-versions"
    if not exe:
        warnings.append("VS Code CLI (`code`) was not found on PATH; falling back to directory scan.")
        return (
            DiscoverySourceInfo(
                source_id="vscode-cli",
                source_type="VSCODE_CLI",
                location=command_label,
                available=False,
                discovered_count=0,
                notes="VS Code CLI executable not found on PATH.",
            ),
            {},
        )

    try:
        completed = subprocess.run(
            [exe, "--list-extensions", "--show-versions"],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=CLI_TIMEOUT_SECONDS,
            shell=False,
            check=False,
        )
    except OSError as exc:
        msg = f"Failed to execute VS Code CLI: {exc}"
        warnings.append(msg)
        return (
            DiscoverySourceInfo(
                source_id="vscode-cli",
                source_type="VSCODE_CLI",
                location=command_label,
                available=False,
                discovered_count=0,
                notes=msg,
            ),
            {},
        )
    except subprocess.TimeoutExpired:
        msg = f"VS Code CLI timed out after {CLI_TIMEOUT_SECONDS}s."
        warnings.append(msg)
        return (
            DiscoverySourceInfo(
                source_id="vscode-cli",
                source_type="VSCODE_CLI",
                location=command_label,
                available=False,
                discovered_count=0,
                notes=msg,
            ),
            {},
        )

    if completed.returncode != 0:
        stderr_preview = (completed.stderr or "").strip()
        msg = f"VS Code CLI exited with code {completed.returncode}"
        if stderr_preview:
            msg += f": {stderr_preview}"
        warnings.append(msg)
        return (
            DiscoverySourceInfo(
                source_id="vscode-cli",
                source_type="VSCODE_CLI",
                location=command_label,
                available=False,
                discovered_count=0,
                notes=msg,
            ),
            {},
        )

    cli_versions: dict[str, list[str]] = {}
    count = 0
    for raw_line in completed.stdout.splitlines():
        line = raw_line.strip()
        if not line or "@" not in line:
            continue
        ext_id, version = line.rsplit("@", 1)
        ext_id_norm = ext_id.strip().lower()
        ver_norm = version.strip()
        if not ext_id_norm or not ver_norm:
            continue
        cli_versions.setdefault(ext_id_norm, [])
        if ver_norm not in cli_versions[ext_id_norm]:
            cli_versions[ext_id_norm].append(ver_norm)
        count += 1

    return (
        DiscoverySourceInfo(
            source_id="vscode-cli",
            source_type="VSCODE_CLI",
            location=command_label,
            available=True,
            discovered_count=count,
            notes=f"Listed {count} extension entries via VS Code CLI.",
        ),
        cli_versions,
    )


def scan_extensions_directory(
    directory: Path,
    source_id: str,
    source_type: str,
    warnings: list[str],
    errors: list[str],
) -> tuple[DiscoverySourceInfo, list[DiscoveredLocation]]:
    """Read-only scan of an extensions directory for candidate extension folders."""
    resolved_label = str(directory)
    if not directory.exists():
        warnings.append(f"Extensions directory does not exist: {resolved_label}")
        return (
            DiscoverySourceInfo(
                source_id=source_id,
                source_type=source_type,
                location=resolved_label,
                available=False,
                discovered_count=0,
                notes="Directory does not exist.",
            ),
            [],
        )
    if not directory.is_dir():
        msg = f"Extensions path is not a directory: {resolved_label}"
        errors.append(msg)
        return (
            DiscoverySourceInfo(
                source_id=source_id,
                source_type=source_type,
                location=resolved_label,
                available=False,
                discovered_count=0,
                notes="Path is not a directory.",
            ),
            [],
        )

    locations: list[DiscoveredLocation] = []
    try:
        entries = sorted(directory.iterdir(), key=lambda p: p.name.lower())
    except PermissionError as exc:
        msg = f"Permission denied reading extensions directory {resolved_label}: {exc}"
        errors.append(msg)
        return (
            DiscoverySourceInfo(
                source_id=source_id,
                source_type=source_type,
                location=resolved_label,
                available=False,
                discovered_count=0,
                notes="Permission denied.",
            ),
            [],
        )
    except OSError as exc:
        msg = f"Error reading extensions directory {resolved_label}: {exc}"
        errors.append(msg)
        return (
            DiscoverySourceInfo(
                source_id=source_id,
                source_type=source_type,
                location=resolved_label,
                available=False,
                discovered_count=0,
                notes=str(exc),
            ),
            [],
        )

    for entry in entries:
        try:
            if not entry.is_dir():
                continue
        except OSError as exc:
            warnings.append(f"Skipping unreadable entry {entry}: {exc}")
            continue
        # VS Code keeps transient UUID staging directories prefixed with '.' without package.json.
        if entry.name.startswith(".") and not (entry / "package.json").is_file():
            continue
        locations.append(DiscoveredLocation(extension_dir=entry, source_type=source_type))

    note = (
        "Directory is empty."
        if not locations
        else f"Discovered {len(locations)} candidate extension directories."
    )
    if not locations:
        warnings.append(f"No extension folders found in directory: {resolved_label}")
    return (
        DiscoverySourceInfo(
            source_id=source_id,
            source_type=source_type,
            location=resolved_label,
            available=True,
            discovered_count=len(locations),
            notes=note,
        ),
        locations,
    )


_NLS_PLACEHOLDER_RE = re.compile(r"^%([^%]+)%$")
_SAFE_SEGMENT_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]*$")
_KNOWN_TOP_LEVEL_FIELDS = {
    "name",
    "displayName",
    "publisher",
    "version",
    "description",
    "license",
    "categories",
    "keywords",
    "repository",
    "homepage",
    "icon",
    "engines",
    "activationEvents",
    "main",
    "browser",
    "extensionDependencies",
    "extensionPack",
    "contributes",
}


def load_nls_bundle(extension_dir: Path, warnings: list[str]) -> dict[str, str]:
    nls_path = extension_dir / "package.nls.json"
    if not nls_path.is_file():
        return {}
    try:
        if nls_path.stat().st_size > MAX_NLS_BYTES:
            warnings.append(f"Skipping oversized NLS bundle (>1MB): {nls_path}")
            return {}
        raw = json.loads(nls_path.read_text(encoding="utf-8", errors="strict"))
    except (OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
        warnings.append(f"Ignoring invalid package.nls.json in {extension_dir.name}: {exc}")
        return {}
    if not isinstance(raw, dict):
        return {}
    result: dict[str, str] = {}
    for k, v in raw.items():
        if isinstance(k, str) and isinstance(v, str):
            result[k] = v
    return result


def resolve_nls_text(value: Any, nls: dict[str, str]) -> str | None:
    if not isinstance(value, str):
        return None
    stripped = value.strip()
    if not stripped:
        return None
    match = _NLS_PLACEHOLDER_RE.match(stripped)
    if match:
        key = match.group(1)
        resolved = nls.get(key)
        if resolved and resolved.strip():
            return resolved.strip()
    return stripped


def normalize_string_list(value: Any) -> list[str]:
    if not isinstance(value, list):
        return []
    items: list[str] = []
    for entry in value:
        if isinstance(entry, str) and entry.strip():
            items.append(entry.strip())
    return items


def sanitize_external_url(value: Any) -> str | None:
    raw: str | None = None
    if isinstance(value, str):
        raw = value.strip()
    elif isinstance(value, dict):
        url_candidate = value.get("url")
        if isinstance(url_candidate, str):
            raw = url_candidate.strip()
    if not raw:
        return None
    if raw.startswith("git+"):
        raw = raw[4:]
    if raw.endswith(".git") and (raw.startswith("https://") or raw.startswith("http://")):
        raw = raw[:-4]
    parsed = urlparse(raw)
    if parsed.scheme.lower() in ("https", "http") and parsed.netloc:
        return raw
    return None


def validate_relative_resource_path(value: Any, package_dir: Path | None) -> tuple[str | None, str | None]:
    if not isinstance(value, str) or not value.strip():
        return None, None
    candidate = value.strip().replace("\\", "/")
    if candidate.startswith("/") or Path(candidate).is_absolute():
        return None, f"Rejected absolute resource path in manifest: {candidate}"
    parts = [p for p in candidate.split("/") if p and p != "."]
    if any(p == ".." for p in parts):
        return None, f"Rejected traversal resource path in manifest: {candidate}"
    normalized = "/".join(parts)
    if package_dir is not None and normalized:
        try:
            root = package_dir.resolve()
            target = (root / normalized).resolve()
            target.relative_to(root)
        except (OSError, ValueError):
            return None, f"Rejected resource escaping extension directory: {candidate}"
    return normalized or None, None


def sanitize_unknown_value(value: Any, depth: int = 0) -> Any:
    if depth >= 3:
        return "<truncated>"
    if value is None or isinstance(value, (bool, int, float)):
        return value
    if isinstance(value, str):
        return value[:512]
    if isinstance(value, list):
        return [sanitize_unknown_value(item, depth + 1) for item in value[:25]]
    if isinstance(value, dict):
        out: dict[str, Any] = {}
        for idx, (k, v) in enumerate(value.items()):
            if idx >= 25 or not isinstance(k, str):
                break
            out[k] = sanitize_unknown_value(v, depth + 1)
        return out
    return str(value)[:256]


def infer_fallback_identity_from_dirname(dir_name: str) -> tuple[str, str, str]:
    """Best-effort parser for `publisher.name-version` folders when manifest is invalid."""
    if "." in dir_name:
        pub, rest = dir_name.split(".", 1)
        return pub.lower(), rest, "0.0.0-invalid"
    return "unknown", dir_name, "0.0.0-invalid"


def extract_manifest_record(location: DiscoveredLocation) -> dict[str, Any]:
    """Read and validate one discovered extension package.json read-only."""
    validation_errors: list[str] = []
    validation_warnings: list[str] = []

    if location.extension_dir is None:
        ext_id = location.cli_identifier or "unknown.extension"
        publisher, _, name = ext_id.partition(".")
        version = location.cli_version or "unknown"
        return {
            "extensionId": ext_id,
            "name": name or ext_id,
            "displayName": name or ext_id,
            "publisher": publisher or "unknown",
            "version": version,
            "description": "Discovered via VS Code CLI only; local directory was not mapped.",
            "license": None,
            "categories": [],
            "keywords": [],
            "repositoryUrl": None,
            "homepageUrl": None,
            "iconRelativePath": None,
            "engines": {},
            "activationEvents": [],
            "mainEntryPoint": None,
            "browserEntryPoint": None,
            "extensionDependencies": [],
            "extensionPack": [],
            "contributes": {},
            "detectedContributionPoints": [],
            "unknownFields": {},
            "installationSource": location.source_type,
            "localPath": None,
            "cliListedVersions": [version] if location.cli_version else [],
            "duplicateVersions": [],
            "isDuplicateVersion": False,
            "manifestValid": False,
            "validationErrors": ["No local extension directory found for CLI entry."],
            "validationWarnings": [],
            "compatibility": None,
            "_hasNativeBinary": False,
        }

    ext_dir = location.extension_dir
    pkg_path = ext_dir / "package.json"
    if not pkg_path.is_file():
        pub, name, ver = infer_fallback_identity_from_dirname(ext_dir.name)
        validation_errors.append(f"Missing package.json in {ext_dir.name}")
        return _invalid_record(
            extension_id=f"{pub}.{name}",
            name=name,
            publisher=pub,
            version=ver,
            source_type=location.source_type,
            local_path=str(ext_dir),
            validation_errors=validation_errors,
            validation_warnings=validation_warnings,
        )

    try:
        pkg_size = pkg_path.stat().st_size
        if pkg_size > MAX_MANIFEST_BYTES:
            pub, name, ver = infer_fallback_identity_from_dirname(ext_dir.name)
            validation_errors.append(f"package.json exceeds 2MB limit ({pkg_size} bytes)")
            return _invalid_record(
                extension_id=f"{pub}.{name}",
                name=name,
                publisher=pub,
                version=ver,
                source_type=location.source_type,
                local_path=str(ext_dir),
                validation_errors=validation_errors,
                validation_warnings=validation_warnings,
            )
        raw_text = pkg_path.read_text(encoding="utf-8-sig", errors="strict")
        data = json.loads(raw_text)
    except (OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
        pub, name, ver = infer_fallback_identity_from_dirname(ext_dir.name)
        validation_errors.append(f"Failed to parse package.json: {exc}")
        return _invalid_record(
            extension_id=f"{pub}.{name}",
            name=name,
            publisher=pub,
            version=ver,
            source_type=location.source_type,
            local_path=str(ext_dir),
            validation_errors=validation_errors,
            validation_warnings=validation_warnings,
        )

    if not isinstance(data, dict):
        pub, name, ver = infer_fallback_identity_from_dirname(ext_dir.name)
        validation_errors.append("package.json root must be a JSON object")
        return _invalid_record(
            extension_id=f"{pub}.{name}",
            name=name,
            publisher=pub,
            version=ver,
            source_type=location.source_type,
            local_path=str(ext_dir),
            validation_errors=validation_errors,
            validation_warnings=validation_warnings,
        )

    nls = load_nls_bundle(ext_dir, validation_warnings)

    raw_name = data.get("name")
    raw_publisher = data.get("publisher")
    raw_version = data.get("version")

    name = raw_name.strip() if isinstance(raw_name, str) else ""
    publisher = raw_publisher.strip() if isinstance(raw_publisher, str) else ""
    version = raw_version.strip() if isinstance(raw_version, str) else ""

    if not name:
        validation_errors.append("Missing required manifest field: name")
    elif not _SAFE_SEGMENT_RE.match(name):
        validation_errors.append(f"Invalid manifest field name: {name}")

    if not publisher:
        validation_errors.append("Missing required manifest field: publisher")
    elif not _SAFE_SEGMENT_RE.match(publisher):
        validation_errors.append(f"Invalid manifest field publisher: {publisher}")

    if not version:
        validation_errors.append("Missing required manifest field: version")

    fallback_pub, fallback_name, fallback_ver = infer_fallback_identity_from_dirname(ext_dir.name)
    safe_pub = (publisher or fallback_pub).lower()
    safe_name = (name or fallback_name).lower()
    extension_id = f"{safe_pub}.{safe_name}"

    display_name = resolve_nls_text(data.get("displayName"), nls) or (name or fallback_name)
    description = resolve_nls_text(data.get("description"), nls) or ""
    license_val = data.get("license")
    license_str = license_val.strip() if isinstance(license_val, str) and license_val.strip() else None
    categories = normalize_string_list(data.get("categories"))
    keywords = normalize_string_list(data.get("keywords"))
    repository_url = sanitize_external_url(data.get("repository"))
    homepage_url = sanitize_external_url(data.get("homepage"))

    icon_rel, icon_warn = validate_relative_resource_path(data.get("icon"), ext_dir)
    if icon_warn:
        validation_warnings.append(icon_warn)

    engines: dict[str, str] = {}
    if isinstance(data.get("engines"), dict):
        for ek, ev in data["engines"].items():
            if isinstance(ek, str) and isinstance(ev, str):
                engines[ek] = ev

    activation_events = normalize_string_list(data.get("activationEvents"))
    main_entry, main_warn = validate_relative_resource_path(data.get("main"), ext_dir)
    if main_warn:
        validation_warnings.append(main_warn)
    browser_entry, browser_warn = validate_relative_resource_path(data.get("browser"), ext_dir)
    if browser_warn:
        validation_warnings.append(browser_warn)

    dependencies = [d.lower() for d in normalize_string_list(data.get("extensionDependencies"))]
    packs = [p.lower() for p in normalize_string_list(data.get("extensionPack"))]

    raw_contributes = data.get("contributes")
    contributes: dict[str, Any] = {}
    detected_points: list[str] = []
    if isinstance(raw_contributes, dict):
        for ck, cv in raw_contributes.items():
            if isinstance(ck, str):
                detected_points.append(ck)
                contributes[ck] = sanitize_unknown_value(cv)
        detected_points.sort()
    elif raw_contributes is not None:
        validation_warnings.append("Manifest 'contributes' field is not an object and was ignored.")

    unknown_fields: dict[str, Any] = {}
    for key, val in data.items():
        if key not in _KNOWN_TOP_LEVEL_FIELDS and isinstance(key, str) and not key.startswith("//"):
            unknown_fields[key] = sanitize_unknown_value(val)

    has_native_binary = detect_native_binary_hints(ext_dir)

    return {
        "extensionId": extension_id,
        "name": name or fallback_name,
        "displayName": display_name,
        "publisher": publisher or fallback_pub,
        "version": version or fallback_ver,
        "description": description,
        "license": license_str,
        "categories": categories,
        "keywords": keywords,
        "repositoryUrl": repository_url,
        "homepageUrl": homepage_url,
        "iconRelativePath": icon_rel,
        "engines": engines,
        "activationEvents": activation_events,
        "mainEntryPoint": main_entry,
        "browserEntryPoint": browser_entry,
        "extensionDependencies": dependencies,
        "extensionPack": packs,
        "contributes": contributes,
        "detectedContributionPoints": detected_points,
        "unknownFields": unknown_fields,
        "installationSource": location.source_type,
        "localPath": str(ext_dir),
        "cliListedVersions": list(location.extra_cli_versions),
        "duplicateVersions": [],
        "isDuplicateVersion": False,
        "manifestValid": len(validation_errors) == 0,
        "validationErrors": validation_errors,
        "validationWarnings": validation_warnings,
        "compatibility": None,
        "_hasNativeBinary": has_native_binary,
    }


def detect_native_binary_hints(ext_dir: Path) -> bool:
    """Shallow read-only inspection for native binaries (.node/.dll/.so/.dylib/.exe)."""
    native_suffixes = {".node", ".dll", ".so", ".dylib", ".exe"}
    checked = 0
    try:
        for root, dirs, files in os.walk(ext_dir):
            rel_depth = Path(root).relative_to(ext_dir).parts
            if len(rel_depth) > 3:
                dirs[:] = []
                continue
            dirs[:] = [d for d in dirs if d != "node_modules"][:20]
            for fn in files:
                checked += 1
                if checked > 400:
                    return False
                if Path(fn).suffix.lower() in native_suffixes:
                    return True
    except OSError:
        return False
    return False


def reconcile_cli_and_duplicates(
    records: list[dict[str, Any]],
    cli_versions: dict[str, list[str]],
    warnings: list[str],
) -> int:
    """Reconcile CLI version listings and preserve duplicate/conflicting versions."""
    by_id: dict[str, list[dict[str, Any]]] = {}
    for rec in records:
        ext_id = rec["extensionId"]
        by_id.setdefault(ext_id, []).append(rec)

        versions_from_cli = cli_versions.get(ext_id, [])
        if versions_from_cli:
            existing = rec.get("cliListedVersions") or []
            merged = list(dict.fromkeys([*existing, *versions_from_cli]))
            rec["cliListedVersions"] = merged

    # Add CLI-listed extensions that were not discovered in scanned directories.
    if cli_versions:
        for ext_id, versions in sorted(cli_versions.items()):
            existing_recs = by_id.get(ext_id, [])
            existing_vers = {r.get("version") for r in existing_recs}
            for ver in versions:
                if ver not in existing_vers:
                    loc = DiscoveredLocation(
                        extension_dir=None,
                        source_type="VSCODE_CLI",
                        cli_identifier=ext_id,
                        cli_version=ver,
                        extra_cli_versions=list(versions),
                    )
                    cli_only = extract_manifest_record(loc)
                    cli_only["cliListedVersions"] = list(versions)
                    records.append(cli_only)
                    by_id.setdefault(ext_id, []).append(cli_only)

    duplicate_extra_count = 0
    for ext_id, group in sorted(by_id.items()):
        distinct_versions = list(dict.fromkeys(str(r.get("version") or "") for r in group if r.get("version")))
        if len(group) > 1:
            duplicate_extra_count += len(group) - 1
            ver_summary = ", ".join(distinct_versions) if distinct_versions else "multiple directories"
            warnings.append(
                f"Duplicate extension records preserved for {ext_id} ({len(group)} entries: {ver_summary})."
            )
            for rec in group:
                rec["isDuplicateVersion"] = True
                rec["duplicateVersions"] = distinct_versions
                if "Multiple installed records detected for this extension ID." not in rec["validationWarnings"]:
                    rec["validationWarnings"].append(
                        f"Multiple installed records preserved ({ver_summary})."
                    )
    return duplicate_extra_count


_DECLARATIVE_CONTRIB_MAP = {
    "themes": ("THEME_CANDIDATE", "Color theme definitions (contributes.themes)"),
    "iconThemes": ("ICON_THEME_CANDIDATE", "File icon theme definitions (contributes.iconThemes)"),
    "productIconThemes": ("ICON_THEME_CANDIDATE", "Product icon theme definitions (contributes.productIconThemes)"),
    "snippets": ("SNIPPET_CANDIDATE", "Declarative snippet tables (contributes.snippets)"),
    "languages": ("LANGUAGE_CONFIG_CANDIDATE", "Language definitions and configurations (contributes.languages)"),
    "grammars": ("SYNTAX_GRAMMAR_CANDIDATE", "TextMate syntax grammars (contributes.grammars)"),
}

_HOST_CONTRIB_KEYS = (
    "commands",
    "configuration",
    "keybindings",
    "views",
    "viewsContainers",
    "menus",
    "taskDefinitions",
)


def classify_extension_record(record: dict[str, Any]) -> dict[str, Any]:
    """Classify an extension's manifest and contribution requirements honestly."""
    detected: list[str] = []
    inferred: list[str] = []
    categories: list[str] = []

    def add_category(cat: str) -> None:
        if cat not in categories:
            categories.append(cat)

    if record.get("installationSource") == "VSCODE_CLI" and not record.get("localPath"):
        return {
            "state": "DISCOVERED",
            "primaryCategory": "UNKNOWN",
            "categories": ["UNKNOWN"],
            "detectedRequirements": ["Discovered via VS Code CLI identifier listing only"],
            "inferredRequirements": ["Locate or supply the local extension directory to inspect package.json"],
            "explanation": "Extension ID was discovered from VS Code CLI output without a mapped local manifest directory.",
        }

    if not record.get("manifestValid", False):
        errs = record.get("validationErrors") or ["Invalid or missing package.json"]
        return {
            "state": "INVALID",
            "primaryCategory": "INVALID",
            "categories": ["INVALID"],
            "detectedRequirements": [f"Manifest validation failed: {errs[0]}"],
            "inferredRequirements": ["Valid package.json required before any import or analysis"],
            "explanation": f"Manifest cannot be validated ({'; '.join(errs)}).",
        }

    contributes: dict[str, Any] = record.get("contributes") or {}
    present_points = set(record.get("detectedContributionPoints") or [])
    main_entry = record.get("mainEntryPoint")
    browser_entry = record.get("browserEntryPoint")
    activation_events: list[str] = record.get("activationEvents") or []
    dependencies: list[str] = record.get("extensionDependencies") or []
    packs: list[str] = record.get("extensionPack") or []
    has_native = bool(record.get("_hasNativeBinary", False))
    manifest_categories = [c.lower() for c in (record.get("categories") or [])]
    keywords = [k.lower() for k in (record.get("keywords") or [])]
    description_l = (record.get("description") or "").lower()

    declarative_cats: list[str] = []
    for key, (cat, label) in _DECLARATIVE_CONTRIB_MAP.items():
        if key in present_points and contributes.get(key):
            detected.append(label)
            add_category(cat)
            if cat not in declarative_cats:
                declarative_cats.append(cat)
            inferred.append(f"Requires RKCC Milestone 06 declarative importer for {key} (not yet active)")

    has_debuggers = "debuggers" in present_points and bool(contributes.get("debuggers"))
    if has_debuggers:
        detected.append("Debug adapter contributions (contributes.debuggers)")
        add_category("REQUIRES_DEBUG_ADAPTER")
        inferred.append("Requires Debug Adapter Protocol (DAP) host client and debugger binary")

    host_contribs_present = [k for k in _HOST_CONTRIB_KEYS if k in present_points and contributes.get(k) is not None]
    for hk in host_contribs_present:
        detected.append(f"Host-wired contribution point (contributes.{hk})")

    requires_js_host = bool(main_entry or browser_entry or activation_events or host_contribs_present)
    if main_entry:
        detected.append(f"Node.js Extension Host entry point (main={main_entry})")
    if browser_entry:
        detected.append(f"Web Extension Host entry point (browser={browser_entry})")
    if activation_events:
        detected.append(f"Activation events declared ({len(activation_events)})")
    if requires_js_host:
        add_category("REQUIRES_JS_EXTENSION_HOST")
        inferred.append("JavaScript extension logic cannot execute natively inside JavaFX; requires isolated Extension Host runtime")

    lsp_signal = any(
        token in kw
        for kw in (*manifest_categories, *keywords, description_l)
        for token in ("language server", "lsp", "intellisense", "languageclient")
    ) or any("language" in d for d in dependencies)
    if lsp_signal and (requires_js_host or "languages" in present_points):
        add_category("REQUIRES_LANGUAGE_SERVER")
        inferred.append("Likely orchestrates an external Language Server Protocol (LSP) backend")

    if has_native:
        detected.append("Platform native binary files detected inside extension package")
        add_category("REQUIRES_NATIVE_DEPENDENCY")
        inferred.append("Native OS binaries cannot load inside RKCC Studio safely without explicit sandboxing")

    if dependencies:
        detected.append(f"Extension dependencies: {', '.join(dependencies)}")
    if packs:
        detected.append(f"Extension pack members: {', '.join(packs)}")

    if "vscode" in (record.get("engines") or {}):
        detected.append(f"VS Code engine constraint: {record['engines']['vscode']}")

    # Determine state and primary category cleanly.
    if has_debuggers or has_native or requires_js_host or ("REQUIRES_LANGUAGE_SERVER" in categories):
        state = "REQUIRES_HOST"
        if len(categories) > 1 and ("REQUIRES_JS_EXTENSION_HOST" in categories and (declarative_cats or has_debuggers or has_native)):
            primary = "MIXED_CONTRIBUTIONS"
            add_category("MIXED_CONTRIBUTIONS")
        elif "REQUIRES_DEBUG_ADAPTER" in categories:
            primary = "REQUIRES_DEBUG_ADAPTER"
        elif "REQUIRES_LANGUAGE_SERVER" in categories:
            primary = "REQUIRES_LANGUAGE_SERVER"
        elif "REQUIRES_NATIVE_DEPENDENCY" in categories:
            primary = "REQUIRES_NATIVE_DEPENDENCY"
        else:
            primary = "REQUIRES_JS_EXTENSION_HOST"
        explanation = (
            "Extension declares executable JS entry points, protocol adapters, or host-bound contributions "
            "requiring an external Extension Host / protocol runtime."
        )
        if declarative_cats:
            explanation += " Some declarative resources may be inspected separately as candidates."
    elif declarative_cats:
        state = "IMPORT_CANDIDATE"
        if len(declarative_cats) > 1:
            primary = "MIXED_CONTRIBUTIONS"
            add_category("MIXED_CONTRIBUTIONS")
            explanation = (
                "Extension declares multiple declarative resource contributions ("
                + ", ".join(k for k in _DECLARATIVE_CONTRIB_MAP if k in present_points)
                + ") without an executable JS entry point; candidate for future Milestone 06 import."
            )
        else:
            primary = declarative_cats[0]
            explanation = (
                f"Extension declares pure declarative {primary.lower().replace('_candidate', '').replace('_', ' ')} "
                "resources without a JS host entry point; marked as a candidate for Milestone 06 import (not yet imported)."
            )
    elif packs and not present_points and not main_entry and not browser_entry:
        state = "MANIFEST_VALID"
        primary = "UNKNOWN"
        add_category("UNKNOWN")
        explanation = "Valid extension pack manifest referencing sibling extensions with no standalone runtime payload."
    elif present_points:
        state = "UNSUPPORTED"
        primary = "UNSUPPORTED"
        add_category("UNSUPPORTED")
        inferred.append("Declared contribution points have no RKCC Studio adapter planned in Milestone 05")
        explanation = f"Valid manifest with unsupported contribution points ({', '.join(sorted(present_points))})."
    else:
        state = "UNKNOWN"
        primary = "UNKNOWN"
        add_category("UNKNOWN")
        explanation = "Valid manifest without recognized contribution points or executable entry points."

    return {
        "state": state,
        "primaryCategory": primary,
        "categories": categories,
        "detectedRequirements": detected,
        "inferredRequirements": inferred,
        "explanation": explanation,
    }


def finalize_inventory(
    records: list[dict[str, Any]],
    sources: list[DiscoverySourceInfo],
    cli_versions: dict[str, list[str]],
    warnings: list[str],
    errors: list[str],
) -> dict[str, Any]:
    """Reconcile duplicates, classify all records, and assemble versioned JSON inventory."""
    duplicate_count = reconcile_cli_and_duplicates(records, cli_versions, warnings)

    for rec in records:
        rec["compatibility"] = classify_extension_record(rec)
        rec.pop("_hasNativeBinary", None)

    records.sort(
        key=lambda r: (
            str(r.get("extensionId") or "").lower(),
            str(r.get("version") or "").lower(),
            str(r.get("localPath") or "").lower(),
        )
    )

    valid_count = sum(1 for r in records if r.get("manifestValid"))
    invalid_count = len(records) - valid_count
    requires_host_count = sum(
        1 for r in records if (r.get("compatibility") or {}).get("state") == "REQUIRES_HOST"
    )
    import_candidate_count = sum(
        1 for r in records if (r.get("compatibility") or {}).get("state") == "IMPORT_CANDIDATE"
    )
    unsupported_count = sum(
        1 for r in records if (r.get("compatibility") or {}).get("state") == "UNSUPPORTED"
    )
    unknown_count = sum(
        1 for r in records if (r.get("compatibility") or {}).get("state") in ("UNKNOWN", "DISCOVERED", "MANIFEST_VALID")
    )
    unique_ids = len({r.get("extensionId") for r in records if r.get("extensionId")})

    return {
        "schemaVersion": SCHEMA_VERSION,
        "captureTimestamp": datetime.now(timezone.utc).astimezone().isoformat(timespec="seconds"),
        "platform": current_platform_name(),
        "discoverySources": [s.to_dict() for s in sources],
        "summary": {
            "totalDiscovered": len(records),
            "uniqueExtensionIds": unique_ids,
            "validManifests": valid_count,
            "invalidManifests": invalid_count,
            "duplicateRecords": duplicate_count,
            "importCandidates": import_candidate_count,
            "requiresHostCount": requires_host_count,
            "unsupportedCount": unsupported_count,
            "unknownCount": unknown_count,
        },
        "warnings": list(dict.fromkeys(warnings)),
        "errors": list(dict.fromkeys(errors)),
        "extensions": records,
    }


def write_text_atomically(output_path: Path, content: str) -> None:
    """Write output via sibling temp file and os.replace to prevent truncated inventories."""
    output_path.parent.mkdir(parents=True, exist_ok=True)
    fd, tmp_name = tempfile.mkstemp(
        prefix=".rkcc-inventory-",
        suffix=".tmp",
        dir=str(output_path.parent),
    )
    try:
        with os.fdopen(fd, "w", encoding="utf-8", newline="") as handle:
            handle.write(content)
            handle.flush()
            os.fsync(handle.fileno())
        os.replace(tmp_name, output_path)
    except Exception:
        try:
            os.unlink(tmp_name)
        except OSError:
            pass
        raise


def render_json_inventory(inventory: dict[str, Any]) -> str:
    return json.dumps(inventory, indent=2, ensure_ascii=False) + "\n"


def render_csv_inventory(inventory: dict[str, Any]) -> str:
    import io

    buf = io.StringIO()
    writer = csv.writer(buf)
    writer.writerow(
        [
            "extensionId",
            "displayName",
            "publisher",
            "version",
            "license",
            "installationSource",
            "manifestValid",
            "isDuplicateVersion",
            "compatibilityState",
            "primaryCategory",
            "detectedContributionPoints",
            "mainEntryPoint",
            "browserEntryPoint",
            "localPath",
            "explanation",
        ]
    )
    for ext in inventory.get("extensions", []):
        compat = ext.get("compatibility") or {}
        writer.writerow(
            [
                ext.get("extensionId", ""),
                ext.get("displayName", ""),
                ext.get("publisher", ""),
                ext.get("version", ""),
                ext.get("license") or "",
                ext.get("installationSource", ""),
                str(bool(ext.get("manifestValid"))).lower(),
                str(bool(ext.get("isDuplicateVersion"))).lower(),
                compat.get("state", ""),
                compat.get("primaryCategory", ""),
                ";".join(ext.get("detectedContributionPoints") or []),
                ext.get("mainEntryPoint") or "",
                ext.get("browserEntryPoint") or "",
                ext.get("localPath") or "",
                compat.get("explanation", ""),
            ]
        )
    return buf.getvalue()


def write_inventory_file(inventory: dict[str, Any], output_path: Path, fmt: str) -> None:
    rendered = render_csv_inventory(inventory) if fmt == "csv" else render_json_inventory(inventory)
    write_text_atomically(output_path, rendered)


def _invalid_record(
    extension_id: str,
    name: str,
    publisher: str,
    version: str,
    source_type: str,
    local_path: str,
    validation_errors: list[str],
    validation_warnings: list[str],
) -> dict[str, Any]:
    return {
        "extensionId": extension_id,
        "name": name,
        "displayName": name,
        "publisher": publisher,
        "version": version,
        "description": "",
        "license": None,
        "categories": [],
        "keywords": [],
        "repositoryUrl": None,
        "homepageUrl": None,
        "iconRelativePath": None,
        "engines": {},
        "activationEvents": [],
        "mainEntryPoint": None,
        "browserEntryPoint": None,
        "extensionDependencies": [],
        "extensionPack": [],
        "contributes": {},
        "detectedContributionPoints": [],
        "unknownFields": {},
        "installationSource": source_type,
        "localPath": local_path,
        "cliListedVersions": [],
        "duplicateVersions": [],
        "isDuplicateVersion": False,
        "manifestValid": False,
        "validationErrors": validation_errors,
        "validationWarnings": validation_warnings,
        "compatibility": None,
        "_hasNativeBinary": False,
    }


def _matches_pattern(record: dict[str, Any], pattern: str) -> bool:
    pat = pattern.strip().lower()
    if not pat:
        return False
    haystacks = [
        str(record.get("extensionId") or "").lower(),
        str(record.get("displayName") or "").lower(),
        str(record.get("publisher") or "").lower(),
        str(record.get("name") or "").lower(),
    ]
    has_wildcard = any(ch in pat for ch in ("*", "?", "["))
    for text in haystacks:
        if has_wildcard and fnmatch.fnmatchcase(text, pat):
            return True
        if not has_wildcard and pat in text:
            return True
    return False


def apply_include_exclude(
    records: list[dict[str, Any]],
    includes: list[str],
    excludes: list[str],
) -> list[dict[str, Any]]:
    filtered = records
    if includes:
        filtered = [r for r in filtered if any(_matches_pattern(r, p) for p in includes)]
    if excludes:
        filtered = [r for r in filtered if not any(_matches_pattern(r, p) for p in excludes)]
    return filtered


def parse_sources(raw_sources: list[str] | None, custom_dirs: list[str]) -> set[str]:
    if not raw_sources:
        tokens = {"dir", "vscode", "cli"} if custom_dirs else {"auto"}
    else:
        tokens = set()
        for item in raw_sources:
            for part in item.split(","):
                cleaned = part.strip().lower()
                if cleaned:
                    tokens.add(cleaned)
    valid = {"auto", "all", "cli", "vscode", "insiders", "dir", "custom"}
    invalid = tokens - valid
    if invalid:
        raise ValueError(
            f"Unsupported --source value(s): {', '.join(sorted(invalid))}. "
            f"Choose from: {', '.join(sorted(valid))}."
        )
    if "custom" in tokens:
        tokens.add("dir")
    return tokens


def run_capture(
    sources_requested: set[str],
    custom_dirs: list[Path],
    includes: list[str],
    excludes: list[str],
    cli_executable: str | None = None,
) -> dict[str, Any]:
    warnings: list[str] = []
    errors: list[str] = []
    sources: list[DiscoverySourceInfo] = []
    locations: list[DiscoveredLocation] = []
    cli_versions: dict[str, list[str]] = {}

    include_cli = bool(sources_requested & {"auto", "all", "cli"})
    include_vscode = bool(sources_requested & {"auto", "all", "vscode"})
    include_insiders = bool(sources_requested & {"all", "insiders"})
    include_custom = bool(sources_requested & {"auto", "all", "dir"})

    if include_cli:
        cli_source, cli_versions = discover_via_vscode_cli(warnings, cli_executable=cli_executable)
        sources.append(cli_source)

    seen_dirs: set[Path] = set()

    def scan_target(path_obj: Path, source_id: str, source_type: str) -> None:
        try:
            key = path_obj.resolve()
        except OSError:
            key = path_obj
        if key in seen_dirs:
            return
        seen_dirs.add(key)
        src_info, found = scan_extensions_directory(
            path_obj, source_id=source_id, source_type=source_type, warnings=warnings, errors=errors
        )
        sources.append(src_info)
        locations.extend(found)

    if include_vscode:
        scan_target(default_vscode_extensions_dir(), "vscode-default-dir", "VSCODE_DEFAULT_DIR")

    if include_insiders:
        scan_target(default_insiders_extensions_dir(), "vscode-insiders-dir", "VSCODE_INSIDERS_DIR")

    if include_custom:
        for idx, custom_dir in enumerate(custom_dirs, start=1):
            scan_target(custom_dir, f"user-dir-{idx}", "USER_EXTENSIONS_DIR")

    records = [extract_manifest_record(loc) for loc in locations]
    inventory = finalize_inventory(
        records=records,
        sources=sources,
        cli_versions=cli_versions,
        warnings=warnings,
        errors=errors,
    )

    if includes or excludes:
        filtered = apply_include_exclude(inventory["extensions"], includes, excludes)
        inventory["extensions"] = filtered
        id_counts: dict[str, int] = {}
        for rec in filtered:
            eid = rec.get("extensionId") or ""
            id_counts[eid] = id_counts.get(eid, 0) + 1
        inventory["summary"]["totalDiscovered"] = len(filtered)
        inventory["summary"]["uniqueExtensionIds"] = len({eid for eid in id_counts if eid})
        inventory["summary"]["duplicateRecords"] = sum(c - 1 for c in id_counts.values() if c > 1)
        inventory["summary"]["validManifests"] = sum(1 for r in filtered if r.get("manifestValid"))
        inventory["summary"]["invalidManifests"] = len(filtered) - inventory["summary"]["validManifests"]
        inventory["summary"]["importCandidates"] = sum(
            1 for r in filtered if (r.get("compatibility") or {}).get("state") == "IMPORT_CANDIDATE"
        )
        inventory["summary"]["requiresHostCount"] = sum(
            1 for r in filtered if (r.get("compatibility") or {}).get("state") == "REQUIRES_HOST"
        )
        inventory["summary"]["unsupportedCount"] = sum(
            1 for r in filtered if (r.get("compatibility") or {}).get("state") == "UNSUPPORTED"
        )
        inventory["summary"]["unknownCount"] = sum(
            1
            for r in filtered
            if (r.get("compatibility") or {}).get("state") in ("UNKNOWN", "DISCOVERED", "MANIFEST_VALID")
        )

    return inventory


def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="capture-vscode-extensions.py",
        description=(
            "Read-only VS Code extension discovery and metadata capture tool for RKCC Studio. "
            "Never executes extension JavaScript or installs third-party packages."
        ),
        epilog=(
            "Examples:\n"
            "  python capture-vscode-extensions.py --dry-run --verbose\n"
            "  python capture-vscode-extensions.py --source auto --output C:\\temp\\inventory.json\n"
            "  python capture-vscode-extensions.py --source dir --extensions-dir D:\\ext --format csv --output D:\\ext.csv\n"
        ),
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument(
        "--source",
        action="append",
        help="Discovery sources (comma-separated or repeatable): auto, all, cli, vscode, insiders, dir.",
    )
    parser.add_argument(
        "--extensions-dir",
        action="append",
        default=[],
        help="Explicit VS Code or compatible extension directory to inspect read-only.",
    )
    parser.add_argument(
        "--output",
        default=None,
        help="Output inventory file path, or '-' to write raw payload to stdout.",
    )
    parser.add_argument(
        "--format",
        choices=("json", "csv"),
        default="json",
        help="Output serialization format (default: json).",
    )
    parser.add_argument(
        "--include",
        action="append",
        default=[],
        help="Include only extensions matching ID/name/publisher glob or substring.",
    )
    parser.add_argument(
        "--exclude",
        action="append",
        default=[],
        help="Exclude extensions matching ID/name/publisher glob or substring.",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Run discovery and classification without writing an inventory file.",
    )
    parser.add_argument(
        "--verbose",
        action="store_true",
        help="Print per-source details, warnings, and per-extension classification summary.",
    )
    return parser


def print_console_report(
    inventory: dict[str, Any],
    output_location: str,
    dry_run: bool,
    verbose: bool,
    stream: Any = sys.stdout,
) -> None:
    summary = inventory["summary"]
    sources = inventory["discoverySources"]
    scanned_dirs = [s["location"] for s in sources if s["sourceType"] != "VSCODE_CLI" and s["available"]]
    source_labels = [f"{s['sourceType']}({'ok' if s['available'] else 'unavailable'}:{s['discoveredCount']})" for s in sources]

    print("RKCC Studio VS Code Extension Capture", file=stream)
    print(f"  Discovery sources      : {', '.join(source_labels) if source_labels else 'none'}", file=stream)
    print(f"  Scanned directories    : {', '.join(scanned_dirs) if scanned_dirs else 'none'}", file=stream)
    print(f"  Extensions discovered  : {summary['totalDiscovered']}", file=stream)
    print(f"  Valid manifests        : {summary['validManifests']}", file=stream)
    print(f"  Invalid manifests      : {summary['invalidManifests']}", file=stream)
    print(f"  Duplicate records      : {summary['duplicateRecords']}", file=stream)
    print(f"  Requires host runtime  : {summary['requiresHostCount']}", file=stream)
    print(f"  Declarative candidates : {summary['importCandidates']}", file=stream)
    print(
        f"  Inventory output       : {'DRY-RUN (not written)' if dry_run else output_location}",
        file=stream,
    )

    if verbose:
        for warn in inventory.get("warnings", []):
            print(f"  [WARN] {warn}", file=stream)
        for err in inventory.get("errors", []):
            print(f"  [ERROR] {err}", file=stream)
        for ext in inventory.get("extensions", []):
            compat = ext.get("compatibility") or {}
            contribs = ",".join(ext.get("detectedContributionPoints") or []) or "none"
            print(
                f"    - {ext['extensionId']}@{ext['version']} "
                f"[{compat.get('state', 'UNKNOWN')} / {compat.get('primaryCategory', 'UNKNOWN')}] "
                f"contributes={contribs}",
                file=stream,
            )


def main(argv: list[str] | None = None) -> int:
    parser = build_arg_parser()
    try:
        args = parser.parse_args(argv)
        sources_requested = parse_sources(args.source, args.extensions_dir)
    except SystemExit as exc:
        return int(exc.code) if isinstance(exc.code, int) else 2
    except ValueError as exc:
        print(f"Argument error: {exc}", file=sys.stderr)
        return 2

    custom_dirs = [Path(p).expanduser() for p in args.extensions_dir]
    inventory = run_capture(
        sources_requested=sources_requested,
        custom_dirs=custom_dirs,
        includes=args.include,
        excludes=args.exclude,
    )

    if args.output == "-":
        rendered = (
            render_csv_inventory(inventory) if args.format == "csv" else render_json_inventory(inventory)
        )
        print_console_report(inventory, "-", args.dry_run, args.verbose, stream=sys.stderr)
        sys.stdout.write(rendered)
        return 0

    if args.output:
        output_path = Path(args.output).expanduser()
    else:
        output_path = default_inventory_output_path()
        if args.format == "csv":
            output_path = output_path.with_suffix(".csv")

    if not args.dry_run:
        try:
            write_inventory_file(inventory, output_path, args.format)
        except OSError as exc:
            print(f"Failed to write inventory output {output_path}: {exc}", file=sys.stderr)
            return 3

    print_console_report(inventory, str(output_path), args.dry_run, args.verbose, stream=sys.stdout)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
