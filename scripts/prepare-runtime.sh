#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
mkdir -p .runtime
cd .runtime

fetch() {
    name=${1##*/}
    if [ ! -f "$name" ]; then
        curl -fSL --retry 3 "$1" -o "$name.part"
        mv "$name.part" "$name"
    fi
    echo "$2  $name" | shasum -a 256 -c -
    tar -xOf "$name" data.tar.xz > "$3.tar.xz"
}

termux=https://packages.termux.dev/apt/termux-main/pool/main
fetch "$termux/p/proot/proot_5.1.107.105_aarch64.deb" \
    da329490a50b9708d3be17357013cb3cd1c20b84c1849b51d437cb19ea2b1439 proot
fetch "$termux/libt/libtalloc/libtalloc_2.5.0_aarch64.deb" \
    556591f43bb773ad8777e1a29522640866a55f95dab71914418b94a8c58ad5a7 talloc
fetch "$termux/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb" \
    0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6 shmem
fetch https://deb.debian.org/debian/pool/main/b/busybox/busybox-static_1.37.0-6+b9_arm64.deb \
    c833be48abfa16bc19c4966ec93e289ff1ce5d2f1476cad3a57bd105378cd15c busybox

lib=jniLibs/arm64-v8a
prefix=./data/data/com.termux/files/usr
mkdir -p "$lib" assets
tar -xOf proot.tar.xz "$prefix/bin/proot" > "$lib/libproot.so"
tar -xOf proot.tar.xz "$prefix/libexec/proot/loader" > "$lib/libproot-loader.so"
tar -xOf talloc.tar.xz "$prefix/lib/libtalloc.so.2.5.0" > "$lib/libtalloc.so"
tar -xOf shmem.tar.xz "$prefix/lib/libandroid-shmem.so" > "$lib/libandroid-shmem.so"
tar -xOf busybox.tar.xz ./usr/bin/busybox > assets/busybox
