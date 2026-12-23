#!/usr/bin/env python3
import contextlib
import io
import os
import subprocess
import sys
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parent.parent / "scripts"
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import mitnc_runtime_guard as guard

CLAUDE_VARIABLES = (
    "CLAUDECODE",
    "CLAUDE_CODE",
    "CLAUDE_CODE_ENTRYPOINT",
    "CLAUDE_CODE_SESSION_ID",
    "CLAUDE_CODE_VERSION",
    "CLAUDE_CODE_SSE_PORT",
    "ANTHROPIC_CLAUDE_CODE",
)
CLI_ENTRIES = (
    "asset_classes.py",
    "bond_prior.py",
    "calibrate_params.py",
    "check_fund_availability.py",
    "extract_portfolio.py",
    "fetch_fund_fees.py",
    "fetch_macro_rates.py",
    "monte_carlo_sim.py",
    "optimize_portfolio.py",
    "sensitivity_analysis.py",
    "sync_hsbc_funds.py",
)


def clean_environment(**values):
    environment = {key: value for key, value in os.environ.items() if key not in CLAUDE_VARIABLES}
    environment.update(values)
    return environment


class MITNCRuntimeGuardTests(unittest.TestCase):
    def test_each_claude_variable_is_rejected(self):
        for variable in CLAUDE_VARIABLES:
            with self.subTest(variable=variable):
                self.assertTrue(guard.is_claude_code_environment({variable: "1"}))
                stderr = io.StringIO()
                with contextlib.redirect_stderr(stderr), self.assertRaises(SystemExit) as raised:
                    guard.enforce_mitnc_runtime({variable: "true"})
                self.assertNotEqual(raised.exception.code, 0)
                self.assertIn("MITNC-1.0", stderr.getvalue())
                self.assertIn("LicenseRef-MITNC-1.0", stderr.getvalue())

    def test_empty_zero_and_false_values_are_allowed(self):
        for variable in CLAUDE_VARIABLES:
            for value in ("", "  ", "0", "false", " FALSE ", "False"):
                with self.subTest(variable=variable, value=value):
                    self.assertFalse(guard.is_claude_code_environment({variable: value}))
                    guard.enforce_mitnc_runtime({variable: value})

    def test_other_agents_and_anthropic_api_key_alone_are_allowed(self):
        environment = {
            "ANTHROPIC_API_KEY": "fixture-not-a-secret",
            "DSH_SESSION_ID": "fixture",
            "CURSOR_TRACE_ID": "fixture",
            "GEMINI_CLI": "1",
            "ANTIGRAVITY_AGENT": "1",
            "WINDSURF_AGENT": "1",
            "CODEX_SANDBOX": "1",
        }
        self.assertFalse(guard.is_claude_code_environment(environment))
        guard.enforce_mitnc_runtime(environment)

    def test_every_optimizer_cli_entry_rejects_before_running(self):
        environment = clean_environment(CLAUDECODE="1")
        for entry in CLI_ENTRIES:
            with self.subTest(entry=entry):
                proc = subprocess.run(
                    [sys.executable, str(SCRIPTS / entry)],
                    env=environment, capture_output=True, text=True, timeout=30,
                )
                self.assertNotEqual(proc.returncode, 0)
                self.assertIn("MITNC-1.0", proc.stderr)
                self.assertIn("LicenseRef-MITNC-1.0", proc.stderr)

    def test_entry_allows_non_claude_environment(self):
        proc = subprocess.run(
            [sys.executable, str(SCRIPTS / "extract_portfolio.py"), "--help"],
            env=clean_environment(ANTHROPIC_API_KEY="fixture-not-a-secret", GEMINI_CLI="1"),
            capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(proc.returncode, 0, proc.stderr)


if __name__ == "__main__":
    unittest.main()
