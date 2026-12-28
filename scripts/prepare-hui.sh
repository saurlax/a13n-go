#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
mkdir -p .runtime/wheel-index
work=$(mktemp -d "$PWD/.runtime/hui-build.XXXXXX")
trap 'rm -rf "$work"' EXIT

# Resolve on the build host; the phone only installs verified wheels offline.
uv --no-config pip compile --default-index https://pypi.org/simple \
    --python-version 3.13.15 --python-platform aarch64-manylinux_2_40 \
    --only-binary :all: --format pylock.toml --quiet scripts/hui-requirements.txt \
    --output-file "$work/pylock.toml"
uv --no-config run --no-project --python 3.13 scripts/wheel-index.py "$work/pylock.toml" > "$work/wheels.txt"
mv "$work/wheels.txt" .runtime/wheel-index/wheels.txt
