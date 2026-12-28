#!/bin/sh
set -eu
ndk=${1:?Usage: prepare-runtime.sh /path/to/android-ndk-r28c}
case $(uname -s) in
    Darwin) host=darwin-x86_64 ;;
    Linux) host=linux-x86_64 ;;
    *) echo 'The Android runtime build requires macOS or Linux.' >&2; exit 1 ;;
esac
tools=$ndk/toolchains/llvm/prebuilt/$host/bin
if ! grep -Eq '^Pkg.Revision[[:space:]]*=[[:space:]]*28\.2\.13676358[[:space:]]*$' "$ndk/source.properties" ||
    [ ! -x "$tools/clang" ] || [ ! -x "$tools/llvm-strip" ]; then
    echo "Install Android NDK 28.2.13676358 or point ANDROID_NDK_HOME to it: $ndk" >&2
    exit 1
fi
cd "$(dirname "$0")/.."
mkdir -p .runtime
cd .runtime

download() {
    name=${3:-${1##*/}}
    if [ ! -f "$name" ]; then
        curl -fSL --retry 3 "$1" -o "$name.part"
        echo "$2  $name.part" | shasum -a 256 -c -
        mv "$name.part" "$name"
    else
        echo "$2  $name" | shasum -a 256 -c -
    fi
}

tawc=a49a4075228f4801dadc1eee584aed33fe8ea4ce
download "https://github.com/wmww/tawc/archive/$tawc.zip" \
    74487243bde86c303e786e79cd4a13e98c3279cae4ab7725dcf5fa51c0b530c1 "tawc-$tawc.zip"
download https://raw.githubusercontent.com/debuerreotype/docker-debian-artifacts/657d5664bd8e7d6833fa48225b8110774cc17666/trixie/slim/oci/blobs/rootfs.tar.gz \
    48fb00926fe468d83ca04ee6775f36350d17e0f328dfcb03aadb5de0c52ae3f6
download https://releases.astral.sh/github/python-build-standalone/releases/download/20260807/cpython-3.13.15%2B20260807-aarch64-unknown-linux-gnu-install_only_stripped.tar.gz \
    1dfc9565c26f8892a33202b5966bdf9ff45c56a57b06e8fa65fecf05030afe5b python.tar.gz

work=$(mktemp -d "$PWD/tawc-build.XXXXXX")
trap 'rm -rf "$work"' EXIT
unzip -q "tawc-$tawc.zip" "tawc-$tawc/LICENSE.MIT" "tawc-$tawc/tawcroot/src/*" \
    "tawc-$tawc/tawcroot/include/*" -d "$work"
src=$work/tawc-$tawc
(
    cd "$src/tawcroot"
    # Fixed image base keeps the syscall trampoline address stable across guest execs.
    "$tools/clang" --target=aarch64-linux-android29 -fuse-ld=lld -O2 \
        -fno-strict-aliasing -fno-stack-protector -fvisibility=hidden -fno-exceptions \
        -fno-asynchronous-unwind-tables -ffreestanding -mno-outline-atomics \
        -Wall -Wextra -Werror -Wframe-larger-than=1024 -Iinclude \
        -static -nostdlib -nostartfiles -Wl,--build-id=none,-z,noexecstack,-z,relro \
        -Wl,-z,max-page-size=16384,--image-base=0x2000000000,-soname,libtawcroot.so \
        src/*.c src/arch/aarch64_stub.S src/arch/aarch64_loader_jump.S -o "$work/libtawcroot.so"
)
"$tools/llvm-strip" "$work/libtawcroot.so"
lib=tawcroot-jniLibs/arm64-v8a
mkdir -p "$lib" base/licenses
mv "$work/libtawcroot.so" "$lib/libtawcroot.so"
cp "$src/LICENSE.MIT" base/licenses/tawcroot.txt
cp rootfs.tar.gz python.tar.gz base/
shasum -a 256 rootfs.tar.gz python.tar.gz | shasum -a 256 | cut -d' ' -f1 > base/base-id
