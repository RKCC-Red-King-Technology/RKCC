"""Unit tests for VS Code discovery, manifest extraction, and duplicate handling."""

from __future__ import annotations

import importlib.util
import json
import sys
import tempfile
import unittest
from pathlib import Path

_SCRIPT_PATH = Path(__file__).resolve().parent / "capture-vscode-extensions.py"
_SPEC = importlib.util.spec_from_file_location("capture_vscode_extensions", _SCRIPT_PATH)
assert _SPEC and _SPEC.loader
capture = importlib.util.module_from_spec(_SPEC)
sys.modules["capture_vscode_extensions"] = capture
_SPEC.loader.exec_module(capture)


def _write_extension(
    base_dir: Path,
    folder_name: str,
    manifest: dict | str,
    nls: dict | None = None,
) -> Path:
    ext_dir = base_dir / folder_name
    ext_dir.mkdir(parents=True, exist_ok=True)
    if isinstance(manifest, dict):
        (ext_dir / "package.json").write_text(json.dumps(manifest), encoding="utf-8")
    else:
        (ext_dir / "package.json").write_text(manifest, encoding="utf-8")
    if nls is not None:
        (ext_dir / "package.nls.json").write_text(json.dumps(nls), encoding="utf-8")
    return ext_dir


class CaptureDiscoveryAndManifestTests(unittest.TestCase):
    def test_missing_and_empty_directories_and_missing_cli(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            missing_dir = root / "does-not-exist"
            empty_dir = root / "empty-ext"
            empty_dir.mkdir()

            inv = capture.run_capture(
                sources_requested={"cli", "dir"},
                custom_dirs=[missing_dir, empty_dir],
                includes=[],
                excludes=[],
                cli_executable="definitely-nonexistent-vscode-binary-rkcc",
            )
            self.assertEqual(inv["schemaVersion"], "1.0.0")
            self.assertEqual(inv["summary"]["totalDiscovered"], 0)
            self.assertEqual(len(inv["discoverySources"]), 3)
            self.assertFalse(inv["discoverySources"][0]["available"])  # cli missing
            self.assertFalse(inv["discoverySources"][1]["available"])  # missing dir
            self.assertTrue(inv["discoverySources"][2]["available"])   # empty dir
            self.assertEqual(inv["discoverySources"][2]["discoveredCount"], 0)

    def test_valid_manifest_nls_and_security_sanitization(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            ext_root = Path(tmp) / "extensions"
            _write_extension(
                ext_root,
                "rkcc-synth.violet-theme-1.0.0",
                {
                    "name": "violet-theme",
                    "publisher": "rkcc-synth",
                    "version": "1.0.0",
                    "displayName": "%theme.title%",
                    "description": "%theme.desc%",
                    "license": "MIT",
                    "icon": "../../secret.png",
                    "repository": {"type": "git", "url": "git+https://example.invalid/repo.git"},
                    "homepage": "javascript:alert(1)",
                    "engines": {"vscode": "^1.85.0"},
                    "contributes": {
                        "themes": [{"label": "Synthetic Violet", "uiTheme": "vs-dark", "path": "./theme.json"}]
                    },
                },
                nls={"theme.title": "Synthetic Violet Theme", "theme.desc": "Clean test theme"},
            )

            inv = capture.run_capture(
                sources_requested={"dir"},
                custom_dirs=[ext_root],
                includes=[],
                excludes=[],
            )
            self.assertEqual(inv["summary"]["totalDiscovered"], 1)
            self.assertEqual(inv["summary"]["validManifests"], 1)
            rec = inv["extensions"][0]
            self.assertEqual(rec["extensionId"], "rkcc-synth.violet-theme")
            self.assertEqual(rec["displayName"], "Synthetic Violet Theme")
            self.assertEqual(rec["description"], "Clean test theme")
            self.assertIsNone(rec["iconRelativePath"])
            self.assertEqual(rec["repositoryUrl"], "https://example.invalid/repo")
            self.assertIsNone(rec["homepageUrl"])
            self.assertTrue(any("traversal" in w.lower() for w in rec["validationWarnings"]))
            self.assertEqual(rec["compatibility"]["state"], "IMPORT_CANDIDATE")
            self.assertEqual(rec["compatibility"]["primaryCategory"], "THEME_CANDIDATE")

    def test_missing_package_and_invalid_json_handled_gracefully(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            ext_root = Path(tmp) / "extensions"
            (ext_root / "acme.missing-pkg-1.0.0").mkdir(parents=True)
            _write_extension(ext_root, "acme.broken-json-1.0.0", "{ not valid json")
            _write_extension(ext_root, "acme.missing-fields-1.0.0", {"name": "only-name"})

            inv = capture.run_capture(
                sources_requested={"dir"},
                custom_dirs=[ext_root],
                includes=[],
                excludes=[],
            )
            self.assertEqual(inv["summary"]["totalDiscovered"], 3)
            self.assertEqual(inv["summary"]["validManifests"], 0)
            self.assertEqual(inv["summary"]["invalidManifests"], 3)
            for rec in inv["extensions"]:
                self.assertFalse(rec["manifestValid"])
                self.assertEqual(rec["compatibility"]["state"], "INVALID")
                self.assertEqual(rec["compatibility"]["primaryCategory"], "INVALID")
                self.assertTrue(len(rec["validationErrors"]) >= 1)

    def test_duplicate_and_multiple_versions_preserved(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            ext_root = Path(tmp) / "extensions"
            _write_extension(
                ext_root,
                "synth.multi-1.0.0",
                {
                    "name": "multi",
                    "publisher": "synth",
                    "version": "1.0.0",
                    "contributes": {"snippets": [{"language": "python", "path": "./s.json"}]},
                },
            )
            _write_extension(
                ext_root,
                "synth.multi-1.2.0",
                {
                    "name": "multi",
                    "publisher": "synth",
                    "version": "1.2.0",
                    "main": "./extension.js",
                    "activationEvents": ["onCommand:synth.run"],
                },
            )

            inv = capture.run_capture(
                sources_requested={"dir"},
                custom_dirs=[ext_root],
                includes=[],
                excludes=[],
            )
            self.assertEqual(inv["summary"]["totalDiscovered"], 2)
            self.assertEqual(inv["summary"]["uniqueExtensionIds"], 1)
            self.assertEqual(inv["summary"]["duplicateRecords"], 1)
            versions = [r["version"] for r in inv["extensions"]]
            self.assertEqual(versions, ["1.0.0", "1.2.0"])
            self.assertTrue(all(r["isDuplicateVersion"] for r in inv["extensions"]))
            self.assertEqual(inv["extensions"][0]["duplicateVersions"], ["1.0.0", "1.2.0"])
            self.assertEqual(inv["extensions"][0]["compatibility"]["state"], "IMPORT_CANDIDATE")
            self.assertEqual(inv["extensions"][1]["compatibility"]["state"], "REQUIRES_HOST")


if __name__ == "__main__":
    unittest.main()
