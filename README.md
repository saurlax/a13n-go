# a13n Go

[![Android](https://img.shields.io/badge/Android-11%2B-3DDC84)](https://developer.android.com/about/versions/11)

a13n Go runs [Harness UI](https://github.com/converge-ai-labs/agent-foundation/tree/main/packages/a13n-harness-ui)
on Android. Local and remote workspaces open in native chat by default.
Double-tap the native chat title to open Web UI. In Web UI, double-tap the
title area in the top row to return to native chat. Swipe right on a new conversation to open the sidebar. Pull down to refresh a conversation, a
workspace list, settings, or the current Web UI page.

## Getting started

1. Install the APK on an ARM64 device running Android 11 or later. To build
   the APK yourself, see [Development](#development).
2. Open **a13n Go** and select **Run on this phone** or **Connect to remote**.
   For a remote workspace, enter your Harness UI server’s HTTPS address.
   Leave the instance API key blank when the server allows passwordless access.
   You can also paste a Harness UI HTTPS sign-in link.
   See the [Harness UI server guide](https://github.com/converge-ai-labs/agent-foundation/blob/main/docs/a13n-harness-ui/running-webui.md)
   for HTTPS setup. The rest of these steps apply to the local workspace.
3. Wait for the app to unpack the local workspace from the APK. Local setup
   can run offline.
4. Tap **Open Harness setup**. In **Set up Harness**, choose **API Key**,
   select your provider and model, and finish setup. Double-tap the title
   area in the top row to return to native chat.
5. Start a conversation and ask the agent to run `uname -sm`, `pwd`, and
   `python --version` to check your workspace.

## Live Mobile

Choose **Mobile** in the native sidebar. Select a realtime model and turn on
**Play spoken replies** for audio output. Playback defaults to off each time
the page opens. Add a realtime model in HUI settings if the list is empty.

Tap **Start Live Mobile**. If prompted, enable **a13n Go** in Android
accessibility settings, return to Go, and tap **Start Live Mobile** again.
Confirm cross-app control and allow microphone access, notifications and
screen sharing. Go returns to Home and posts a Live Mobile notification. Try “Open Clock and switch to Stopwatch.”

The microphone stays active across apps. The selected model can read
visible controls and request individual screenshots for visual details.
Live access follows the foreground, including Home, Settings and Go itself.
If an app fails to appear, the assistant can inspect the current screen
and request a tap on a visible launcher icon.
Ask to go Home to return to the launcher while keeping Live active.
Live can use system navigation, open notifications and quick settings,
and use gestures such as double tap, long press, drag and pinch on a fresh
screenshot. Available system actions depend on your device and Android version.

Go does not record video or upload frames on a timer. Screenshots can
include notifications and private information. Stop before opening
sensitive content.

Use the notification or the native **Mobile** page to pause, resume or end
sharing. Android may show the a13n icon beside its screen sharing indicator.
Tap it or open the notification shade for controls. Pause before taking over
manually. Touching another app leaves control active. Locking the screen
ends sharing. Providers may limit session duration or charge for usage.

While Go is in the background, each completed Live reply replaces the last
public reply notification and expires after ten seconds. Reply text can appear
in shared screens, on the lock screen and in notification history. To disable
these alerts, turn off **Live Mobile replies** in Android notification settings.
The latest reply is also available on the **Mobile** page during the session.

In ordinary owner chats, Go requests cross-app access on the first app launch
of each run. Use the notification to pause, resume or end that access.
Both ordinary chat and Live Mobile require control notifications to be enabled.
Once granted, access applies across apps. Go can send, delete or pay without
another prompt. The model is instructed to confirm sensitive actions in
conversation. Go does not enforce that confirmation.

## Running locally

The app starts Harness UI on a private loopback port. Native chat and Web UI
use the same conversations. Native chat displays tool progress, Markdown, and
image attachments. Use Web UI for advanced settings and actions that need your
input. You can disconnect your phone from the
computer after installation.

Shell commands run with the app's permissions. Use trusted projects and tools.
Keep the app open during long tasks because Android may stop background
processes. Clearing app storage deletes your local profile, conversations,
workspace files, and installed packages.

## Development

On macOS, install [uv](https://docs.astral.sh/uv/), JDK 21, Android SDK Platform 37.0, Build Tools 36.0.0,
Platform Tools, and NDK `28.2.13676358`. Set `JAVA_HOME` and `ANDROID_HOME`,
add `adb` to your PATH, and connect a device with USB or wireless debugging
enabled. Set `ANDROID_NDK_HOME` if the NDK is installed outside the SDK.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n com.saurlax.a13ngo/.MainActivity
```

Run `./gradlew :app:lintDebug` to check the Android project.

Gradle runs [prepare-runtime.sh](scripts/prepare-runtime.sh) to verify the
runtime downloads and build [tawcroot](https://github.com/wmww/tawc/tree/a49a4075228f4801dadc1eee584aed33fe8ea4ce/tawcroot)
from pinned source. [LocalRuntime](app/src/main/java/com/saurlax/a13ngo/LocalRuntime.kt)
unpacks Debian into private app storage and uses tawcroot to bind the persistent
home at `/root`.
Gradle also packages Harness UI and its pinned Linux ARM64 Python dependencies
using [prepare-hui.sh](scripts/prepare-hui.sh). The
[launcher](app/src/main/assets/start.py) starts the bundled server with a
fresh key on each launch.

See the [a13n-go plugin specification](spec/README.md) for native modules and permissions.
