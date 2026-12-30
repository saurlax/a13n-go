#!/bin/sh
set -eu

root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
venv="$root/.runtime/desktop-venv"
python="$venv/bin/python"

if [ ! -x "$python" ]; then
    rm -rf "$venv"
    uv venv "$venv" --python 3.13
fi

uv pip install --python "$python" 'a13n-harness-ui>=0.63,<0.65'
printf '%s\n' "$python"
