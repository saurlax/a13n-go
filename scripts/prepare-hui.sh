#!/bin/sh
set -eu

cd "$(dirname "$0")/.."
mkdir -p .runtime/hui-assets
work=$(mktemp -d "$PWD/.runtime/hui-build.XXXXXX")
trap 'rm -rf "$work"' EXIT
site_packages=python/lib/python3.13/site-packages

# The guest uses Debian trixie and the CPython 3.13 runtime in prepare-runtime.sh.
uv --no-config pip install --default-index https://pypi.org/simple \
    --python-version 3.13.15 --python-platform aarch64-manylinux_2_40 \
    --only-binary :all: --link-mode copy --requirement scripts/hui-requirements.txt \
    --target "$work/$site_packages"
# Suppress macOS archive metadata, which the Android tar extractor does not need.
COPYFILE_DISABLE=1 tar -czf "$work/hui.tar.gz" -C "$work" "$site_packages"
shasum -a 256 "$work/hui.tar.gz" | cut -d' ' -f1 > "$work/hui-id"
mv "$work/hui.tar.gz" "$work/hui-id" .runtime/hui-assets/
