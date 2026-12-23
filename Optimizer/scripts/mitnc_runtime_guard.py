"""MITNC-1.0 runtime restriction for Optimizer command-line entry points."""
from __future__ import annotations

import os
import sys
from collections.abc import Mapping

CLAUDE_CODE_ENVIRONMENT_VARIABLES = (
    "CLAUDECODE",
    "CLAUDE_CODE",
    "CLAUDE_CODE_ENTRYPOINT",
    "CLAUDE_CODE_SESSION_ID",
    "CLAUDE_CODE_VERSION",
    "CLAUDE_CODE_SSE_PORT",
    "ANTHROPIC_CLAUDE_CODE",
)
REJECTION_MESSAGE = (
    "MITNC-1.0 (LicenseRef-MITNC-1.0): Anthropic Claude and Claude Code "
    "are not permitted to run this software.\n"
)
REJECTION_EXIT_CODE = 1


def is_claude_code_environment(environ: Mapping[str, str] | None = None) -> bool:
    environment = os.environ if environ is None else environ
    for name in CLAUDE_CODE_ENVIRONMENT_VARIABLES:
        raw = environment.get(name)
        if raw is None:
            continue
        value = raw.strip().lower()
        if value and value not in ("0", "false"):
            return True
    return False


def enforce_mitnc_runtime(environ: Mapping[str, str] | None = None) -> None:
    if not is_claude_code_environment(environ):
        return
    sys.stderr.write(REJECTION_MESSAGE)
    sys.stderr.flush()
    raise SystemExit(REJECTION_EXIT_CODE)
