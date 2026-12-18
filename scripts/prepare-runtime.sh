#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
mkdir -p .runtime
cd .runtime

download() {
    name=${3:-${1##*/}}
    if [ ! -f "$name" ]; then
        curl -fSL --retry 3 "$1" -o "$name.part"
        mv "$name.part" "$name"
    fi
    echo "$2  $name" | shasum -a 256 -c -
}

fetch() {
    download "$1" "$2"
    tar -xOf "$name" data.tar.xz > "$3.tar.xz"
}

termux=https://packages.termux.dev/apt/termux-main/pool/main
fetch "$termux/p/proot/proot_5.1.107.105_aarch64.deb" \
    da329490a50b9708d3be17357013cb3cd1c20b84c1849b51d437cb19ea2b1439 proot
fetch "$termux/libt/libtalloc/libtalloc_2.5.0_aarch64.deb" \
    556591f43bb773ad8777e1a29522640866a55f95dab71914418b94a8c58ad5a7 talloc
fetch "$termux/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb" \
    0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6 shmem
download https://raw.githubusercontent.com/debuerreotype/docker-debian-artifacts/657d5664bd8e7d6833fa48225b8110774cc17666/trixie/slim/oci/blobs/rootfs.tar.gz \
    48fb00926fe468d83ca04ee6775f36350d17e0f328dfcb03aadb5de0c52ae3f6
download https://releases.astral.sh/github/python-build-standalone/releases/download/20260807/cpython-3.13.15%2B20260807-aarch64-unknown-linux-gnu-install_only_stripped.tar.gz \
    1dfc9565c26f8892a33202b5966bdf9ff45c56a57b06e8fa65fecf05030afe5b python.tar.gz
download https://files.pythonhosted.org/packages/c4/46/ab0906c8c3b6eeaf2412ab5af6077a38930db90e2c99c1b82e066f240a81/uv-0.12.3-py3-none-manylinux_2_28_aarch64.whl \
    248b6b282f96f98d79dddecd1b2acd1893efd84667321f26703feffff6433211 uv.whl

lib=jniLibs/arm64-v8a
prefix=./data/data/com.termux/files/usr
mkdir -p "$lib" assets
tar -xOf proot.tar.xz "$prefix/bin/proot" > "$lib/libproot.so"
tar -xOf proot.tar.xz "$prefix/libexec/proot/loader" > "$lib/libproot-loader.so"
tar -xOf talloc.tar.xz "$prefix/lib/libtalloc.so.2.5.0" > "$lib/libtalloc.so"
tar -xOf shmem.tar.xz "$prefix/lib/libandroid-shmem.so" > "$lib/libandroid-shmem.so"
rm -f assets/busybox
cp rootfs.tar.gz python.tar.gz assets/
tar -xOf uv.whl uv-0.12.3.data/scripts/uv > assets/uv
shasum -a 256 assets/*.tar.gz assets/uv | shasum -a 256 | cut -d' ' -f1 > assets/runtime-id
