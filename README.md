# a13n Go

[![Android](https://img.shields.io/badge/Android-11%2B-3DDC84)](https://developer.android.com/about/versions/11)

a13n Go is a native Kotlin prototype for running a13n on ARM64 Android devices.
The first milestone tests whether a Linux shell can launch a child process under
PRoot with target SDK 37. Python, Harness UI, OCI import and remote connections
are planned.

## Getting started

Use macOS with JDK 21, Android SDK Platform 37.0, Build Tools 36.0.0,
Platform Tools, and an ARM64 Android 11 or newer device with USB debugging
enabled. Set `JAVA_HOME` and `ANDROID_HOME` and put `adb` on your PATH.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n io.github.saurlax.a13ngo/.MainActivity
```

The app automatically runs the probe. A successful run displays `PASS`,
`aarch64` and `child-ok`. Tap **Run Linux probe** to repeat it. The output
is also available through `adb logcat -d -s A13nProbe:I`.

## Runtime

Gradle runs [prepare-runtime.sh](scripts/prepare-runtime.sh) to download and
verify pinned Termux and Debian packages using curl, shasum and macOS tar.
The build caches them under `.runtime/`. The APK contains PRoot, its matching
loader and support libraries in the native library directory. The app copies
Debian's static BusyBox into a private root filesystem and runs a fixed shell
command. PRoot shares the app's Android permissions. Use only trusted code.

## Development

| Command | Purpose |
| --- | --- |
| `./gradlew :app:assembleDebug` | Build the debug APK |
| `./gradlew :app:lintDebug` | Run Android lint |

## Technical references

- [Runtime probe](app/src/main/java/io/github/saurlax/a13ngo/RuntimeProbe.kt)
- [Termux PRoot](https://github.com/termux/proot)
- [Termux Play Store loader packaging](https://github.com/termux-play-store/termux-apps/blob/dd9cbcd6a10d0d84906067f9fd16cf9872503b08/termux-app/build.gradle.kts#L184-L189)
- [Debian BusyBox](https://packages.debian.org/trixie/busybox-static)
