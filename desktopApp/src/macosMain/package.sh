#!/bin/sh
set -eu

app=$1
jdk=$2
source=$3
contents="$app/Contents"
launcher="$contents/MacOS/$(basename "$app" .app)"
server="$contents/runtime/Contents/Home/lib/server"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# Only modify the local app image produced by jpackage. Distribution signing
# must be done on the finished bundle.
codesign -dv "$app" 2>&1 | grep -q '^Signature=adhoc$' || {
    echo "Expected an ad-hoc signed app image before macOS launcher installation." >&2
    exit 1
}
codesign -d --entitlements - --xml "$app" >"$work/entitlements.plist"

xcrun --sdk macosx clang -fobjc-arc -Wall -mmacosx-version-min=11.0 \
    -arch "$(xcrun lipo -archs "$server/libjvm.dylib")" \
    -I"$jdk/include" -I"$jdk/include/darwin" -framework AppKit \
    -L"$server" -ljvm -Wl,-rpath,@executable_path/../runtime/Contents/Home/lib/server \
    "$source" -o "$work/launcher"

cp "$work/launcher" "$launcher"
/usr/libexec/PlistBuddy -c 'Set :LSMinimumSystemVersion 11.0' "$contents/Info.plist"
codesign --force --sign - --options runtime --entitlements "$work/entitlements.plist" "$app"
codesign --verify --strict "$app"
