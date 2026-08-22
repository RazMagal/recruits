#!/usr/bin/env bash
# Wrapper for scripts/game.py — bootstraps the tiny venv it needs (python-xlib,
# for XTEST input injection) on first use, then forwards every argument.
#   scripts/game.sh cmd "/summon recruits:recruit ~ ~ ~3"
set -euo pipefail

REPO_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
VENV="$REPO_ROOT/.dev/venv"

if [ ! -x "$VENV/bin/python" ]; then
    printf '==> creating %s\n' "${VENV#"$REPO_ROOT"/}" >&2
    python3 -m venv "$VENV"
fi
if ! "$VENV/bin/python" -c 'import Xlib' 2>/dev/null; then
    printf '==> installing python-xlib\n' >&2
    "$VENV/bin/pip" install -q --disable-pip-version-check python-xlib
fi

exec "$VENV/bin/python" "$REPO_ROOT/scripts/game.py" "$@"
