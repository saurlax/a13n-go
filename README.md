# a13n Go

[![Android](https://img.shields.io/badge/Android-11%2B-3DDC84)](https://developer.android.com/about/versions/11)

a13n Go runs [Harness UI](https://github.com/converge-ai-labs/agent-foundation/tree/main/packages/a13n-harness-ui)
directly on your Android phone. Your agent can run shell commands, use Python,
and work with files in a local Linux workspace. When you use a cloud model,
the app sends model requests to your chosen provider.

## Getting started

1. Install the APK on an ARM64 device running Android 11 or later. To build
   the APK yourself, see [Development](#development).
2. Open **a13n Go** and stay online while the app downloads and installs
   Harness UI and its dependencies. If installation fails, tap **Retry startup**.
3. In **Set up Harness**, choose **API Key**, select your provider, and save
   your key. Choose a model and finish workspace setup.
4. Start a conversation and ask the agent to run `uname -sm`, `pwd`, and
   `python --version` to check your workspace.

## Running locally

The app starts Harness UI on a private loopback port and opens it in Android
WebView. You can disconnect your phone from the computer after installation.

Shell commands run with the app's permissions. Use trusted projects and tools.
Keep the app open during long tasks because Android may stop background
processes. Clearing app storage deletes your local profile, conversations,
workspace files, and installed packages.

## Development

On macOS, install JDK 21, Android SDK Platform 37.0, Build Tools 36.0.0, and
Platform Tools. Set `JAVA_HOME` and `ANDROID_HOME`, add `adb` to your PATH,
and connect a device with USB or wireless debugging enabled.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n com.saurlax.a13ngo/.MainActivity
```

Run `./gradlew :app:lintDebug` to check the Android project.

Gradle runs [prepare-runtime.sh](scripts/prepare-runtime.sh) to download and
verify the bundled runtime. [LocalRuntime](app/src/main/java/com/saurlax/a13ngo/LocalRuntime.kt)
unpacks it into private app storage and mounts a persistent home at `/root`.
The [launcher](app/src/main/assets/start.py) installs Harness UI on the device
and starts the server with a fresh key on each launch.
