"""Unit tests for inventory JSON/CSV generation, classification, and CLI behavior."""

from __future__ import annotations

import csv
import importlib.util
import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

_SCRIPT_PATH = Path(__file__).resolve().parent / "capture-vscode-extensions.py"
_SPEC = importlib.util.spec_from_file_location("capture_vscode_extensions", _SCRIPT_PATH)
assert _SPEC and _SPEC.loader
capture = importlib.util.module_from_spec(_SPEC)
sys.modules["capture_vscode_extensions"] = capture
_SPEC.loader.exec_module(capture)


def _create_pkg(root: Path, folder: str, manifest: dict, extra_binary: bool = False) -> Path:
    d = root / folder
    d.mkdir(parents=True, exist_ok=True)
    (d / "package.json").write_text(json.dumps(manifest), encoding="utf-8")
    if extra_binary:
        (d / "native.node").write_bytes(b"\x00\x01")
    return d


class CaptureInventoryAndCliTests(unittest.TestCase):
    def test_json_and_csv_inventory_generation_and_cli_filters(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            ext_root = tmp_path / "ext"
            _create_pkg(
                ext_root,
                "synth.lang-1.0.0",
                {
                    "name": "lang",
                    "publisher": "synth",
                    "version": "1.0.0",
                    "contributes": {
                        "languages": [{"id": "minilang", "extensions": [".ml"]}],
                        "grammars": [{"language": "minilang", "scopeName": "source.minilang", "path": "./g.json"}],
                    },
                },
            )
            _create_pkg(
                ext_root,
                "synth.debugger-2.0.0",
                {
                    "name": "debugger",
                    "publisher": "synth",
                    "version": "2.0.0",
                    "main": "./debug.js",
                    "categories": ["Debuggers", "Language Server"],
                    "contributes": {"debuggers": [{"type": "synthdbg"}]},
                },
                extra_binary=True,
            )
            _create_pkg(
                ext_root,
                "synth.empty-0.1.0",
                {"name": "empty", "publisher": "synth", "version": "0.1.0"},
            )

            out_json = tmp_path / "out" / "inv.json"
            stdout_buf = io.StringIO()
            with redirect_stdout(stdout_buf):
                rc = capture.main(
                    [
                        "--source",
                        "dir",
                        "--extensions-dir",
                        str(ext_root),
                        "--output",
                        str(out_json),
                        "--exclude",
                        "synth.empty",
                        "--verbose",
                    ]
                )
            self.assertEqual(rc, 0)
            self.assertTrue(out_json.is_file())
            parsed = json.loads(out_json.read_text(encoding="utf-8"))
            self.assertEqual(parsed["schemaVersion"], "1.0.0")
            self.assertEqual(parsed["summary"]["totalDiscovered"], 2)
            self.assertEqual(parsed["summary"]["importCandidates"], 1)
            self.assertEqual(parsed["summary"]["requiresHostCount"], 1)
            cats_by_id = {e["extensionId"]: e["compatibility"] for e in parsed["extensions"]}
            self.assertEqual(cats_by_id["synth.lang"]["primaryCategory"], "MIXED_CONTRIBUTIONS")
            self.assertIn("REQUIRES_DEBUG_ADAPTER", cats_by_id["synth.debugger"]["categories"])
            self.assertIn("REQUIRES_NATIVE_DEPENDENCY", cats_by_id["synth.debugger"]["categories"])
            self.assertIn("Extensions discovered  : 2", stdout_buf.getvalue())

            out_csv = tmp_path / "out" / "inv.csv"
            with redirect_stdout(io.StringIO()):
                rc_csv = capture.main(
                    [
                        "--source",
                        "dir",
                        "--extensions-dir",
                        str(ext_root),
                        "--format",
                        "csv",
                        "--output",
                        str(out_csv),
                        "--include",
                        "synth.lang",
                    ]
                )
            self.assertEqual(rc_csv, 0)
            rows = list(csv.reader(out_csv.read_text(encoding="utf-8").splitlines()))
            self.assertEqual(len(rows), 2)
            self.assertEqual(rows[1][0], "synth.lang")

    def test_dry_run_does_not_create_file_and_invalid_args_return_2(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            out_file = tmp_path / "should-not-exist.json"
            with redirect_stdout(io.StringIO()):
                rc = capture.main(
                    [
                        "--source",
                        "dir",
                        "--extensions-dir",
                        str(tmp_path),
                        "--output",
                        str(out_file),
                        "--dry-run",
                    ]
                )
            self.assertEqual(rc, 0)
            self.assertFalse(out_file.exists())

            with redirect_stderr(io.StringIO()):
                rc_bad = capture.main(["--source", "not-a-valid-source"])
            self.assertEqual(rc_bad, 2)


if __name__ == "__main__":
    unittest.main()
