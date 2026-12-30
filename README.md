<h1 align="center">a13n Go</h1>

<p align="center">
  Run <a href="https://github.com/converge-ai-labs/agent-foundation/tree/main/packages/a13n-harness-ui">Harness UI</a> on your Android phone or connect to your own server.<br>
  With <b>Live Mobile</b>, talk to your agent while it works across Android apps.
</p>

<p align="center">
  <a href="https://developer.android.com/about/versions/11"><img alt="Android 11+" src="https://img.shields.io/badge/Android-11%2B-5546B8?style=flat-square&amp;logo=android&amp;logoColor=white"></a>
  <img alt="ARM64" src="https://img.shields.io/badge/ARM64-5546B8?style=flat-square">
</p>

<p align="center">
  <a href="#getting-started">Get started</a> ·
  <a href="#live-mobile">Live Mobile</a> ·
  <a href="#harness-ui-on-android">Harness UI on Android</a> ·
  <a href="#android-development">Build the APK</a>
</p>

| Choose a workspace | Pause Live Mobile | Review a session |
| :---: | :---: | :---: |
| <img src="docs/images/workspaces.png" width="260" alt="Choose between running Harness on the phone and connecting to a remote server"> | <img src="spec/images/live-mobile-controls.png" width="260" alt="Paused Live Mobile notification over Clock with Resume and End controls"> | <img src="docs/images/live-history.png" width="260" alt="Saved conversation with an expanded screenshot tool call and two completed batches of actions"> |

## Live Mobile

Ask **“Open Clock and switch to Stopwatch.”** Watch the agent navigate, then
say **“Start it.”** The microphone stays active as you switch apps. The agent
can read visible controls, inspect screenshots, type, tap, drag and use Android
navigation. You can follow replies on screen or listen to them aloud.

> **Cross-app access** lets the agent send messages, delete data or make
> payments without another prompt. Go asks the model to confirm sensitive
> actions but does not enforce confirmation. End sharing before opening
> sensitive content.

**Start a session.** In a [local workspace](#getting-started), open **Mobile**
from the sidebar. Pick a realtime model or tap **Add realtime model**.
Choose OpenAI Realtime or Gemini Live and enter an API key or select a saved
one. Saving selects the new model for Mobile without changing your chat model.
Turn on **Play spoken replies** if you want audio. It defaults to off each time
you open the page. Tap **Start Live Mobile**, enable accessibility for a13n Go
if prompted, then return to Go and continue setup. Confirm cross-app control
and allow microphone access, notifications and screen sharing. Go takes you
to the Home screen.

**Take over.** Use the notification or **Mobile** page to pause, resume or
end the session. Pause mutes the mic and suspends screen access and control.
Touching the screen leaves control active. Locking the phone ends the session.

**Review the result.** Open the saved conversation to see the transcript,
replies, tool results and screenshots. Opening the conversation does not restart sharing.
Provider usage charges and session limits may apply.

<details>
<summary><b>Cross-app permissions, screenshots and reply notifications</b></summary>

Live Mobile can inspect Home, Settings and Go itself. It captures screenshots
after action batches and on request. Go does not record video or upload frames
on a timer. Screenshots may include notifications and other private information
and can be sent to the model provider and saved in conversation history.

Live replies stream into the ongoing control notification. Previews are public
and can appear on shared screens and in notification history. They clear after
eight seconds without an update, when a tool starts or when you pause. Android
decides how much text to show. The latest reply remains on the **Mobile** page
during the session. If you disabled the separate **Live Mobile replies** channel
in an earlier version, Go keeps previews hidden.

Regular owner chats can also operate apps. Go asks for cross-app access on
the first app launch of each run. Use the notification to pause, resume or
end access. Both modes require control notifications to stay enabled.

See the [Live Mobile specification](spec/live-mobile.md) for supported actions
and session behavior.

</details>

## Harness UI on Android

Native chat and the [Harness Web UI](https://github.com/converge-ai-labs/agent-foundation/blob/main/docs/a13n-harness-ui/webui.md)
share conversations in the same workspace. Double-tap the chat title to open
Web UI. Double-tap the title area in the top row to return to native chat.

| Task | What you can do |
| --- | --- |
| Choose an agent and model | Configure providers, API keys and agents in **Settings**. Use the model picker in the chat composer to switch models. |
| Start with a project | Use the sliders next to **New conversation** to choose an agent, project and environment. Open **Files and changes** to preview text and inspect Git diffs. Use Web UI for the terminal on a supported host. |
| Send attachments | Pick images or files, take a photo or paste from the clipboard. Sharing from another Android app asks you to confirm the destination. Review the draft before tapping Send. |
| Follow a run | Expand a tool call to inspect its input and output. Answer pending questions and review individual approvals in chat. |
| Find a conversation | Search the sidebar or group conversations by project or status. Check which runs are in progress, need attention or have finished. |
| Manage follow-ups | Open **Inbox** to read updates and mark items done. Use **Schedules** to manage schedules and inspect previous runs. |
| Check activity | In **Settings**, open **Usage** or turn on **Notifications** for the connected session. Notifications hide message content by default and stop when you leave the workspace or Android stops Go. |
| Extend an agent | Give an agent reusable instructions with Skills or connect tools through MCP servers. See the [Harness UI tools guide](https://github.com/converge-ai-labs/agent-foundation/blob/main/docs/a13n-harness-ui/extensions-and-mcp.md) for setup. |

**Settings** also includes workspace defaults, subscription sign-in, saved
keys, shared links and read-only memory files. Review configuration changes
before saving: a form edit can reformat YAML and remove comments. Use the
source editor to keep specific formatting. Choose **Open Web UI** under
**Advanced** for browser-only features.

Android and desktop share the Compose screens in `a13n-go-ui`. At 760 dp or
less, swipe right or tap the sidebar button to see your conversations.
Wider windows show a resizable sidebar. Pull down to refresh a conversation,
a workspace list, settings or the current Web UI page.

## Getting started

[Build and install the APK](#android-development) on an **ARM64 device running Android 11 or later**.
Open **a13n Go** and choose where Harness runs.

### Run on this phone

1. Tap **Run on this phone**. Debian and Python are included in the APK.
   Choose a PyPI mirror and tap **Download and install**. Keep Go open while
   it downloads uv, Harness and the Python libraries (about 168 MiB). Allow
   extra space for unpacking. Go verifies each file before installation.
   Subsequent launches reuse a matching installation offline.
2. Under **Connect a model**, choose a provider and model, sign in or enter
   an API key, then tap **Review setup**. Check which agent and files will
   change. On a new workspace, **Allow Full Control** lets the agent run
   commands and access files and the network as the host account without a
   sandbox. When repairing an existing workspace, Go keeps its environment
   and subagent settings.
3. Ask the agent to run `uname -sm`, `pwd` and `python --version` to check
   the workspace. For voice control, open [Live Mobile](#live-mobile).

Under **PyPI mirror** on the local download screen, choose PyPI, Tsinghua TUNA,
Alibaba Cloud, Tencent Cloud, Huawei Cloud or a custom HTTPS Simple index
that serves HTML links to the required wheels. Pause to switch mirrors.
Go checks completed files again and resumes partial downloads if the server
supports byte ranges. The mirror applies only to local setup and updates,
not to package managers you run later inside Debian.

### Connect to remote

1. Tap **Connect to remote** and enter your Harness UI server’s HTTPS address
   or paste an HTTPS sign-in link.
2. Enter the instance API key if required, then tap **Connect**. Leave the key
   blank for passwordless servers. See the [server guide](https://github.com/converge-ai-labs/agent-foundation/blob/main/docs/a13n-harness-ui/running-webui.md)
   for HTTPS setup.

Remote connections do not download a local runtime. Commands run on the
remote host. Choose **Run on this phone** to use Live
Mobile on this device.

## Running locally

Go starts Harness UI on a private loopback port. You can disconnect your
computer after installation. Shell commands run with the app’s permissions,
so use trusted projects and tools. Keep Go open during long tasks because
Android may stop background processes.

Workspace files and installed packages persist between launches. **Clearing
app storage deletes them along with your local profile and conversations.**

## Android development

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
[prepare-hui.sh](scripts/prepare-hui.sh) uses uv to resolve the pinned
Linux ARM64 wheels and writes their file names, sizes and SHA-256 digests
to `assets/wheels.txt`. The phone extracts uv from its verified wheel and
installs the other wheels offline in a staging directory. The
[launcher](app/src/main/assets/start.py) starts the installed server with a
fresh key on each launch.

See the [a13n-go plugin specification](spec/README.md) for native modules and permissions.

## Desktop development

The desktop host starts a local Harness UI runtime automatically. Each checkout
uses a profile derived from its absolute checkout path, so multiple worktrees
can run independently without sharing HUI state or ports. The runtime is
created in the checkout's ignored `.runtime/desktop-venv` directory and is
installed on demand with `uv`.

From the repository root, run either command:

```sh
# Start the desktop app on the development JVM
./gradlew :desktopApp:run

# Build the desktop release app for the current OS
./gradlew :desktopApp:createReleaseDistributable
```

On macOS, development uses the JDK's window controls and Dock icon. The release
build requires Xcode Command Line Tools and produces
`desktopApp/build/compose/binaries/main-release/app/a13n Go.app` with the
native AppKit launcher and app icon. Build with the macOS 26 SDK or newer
for the macOS 26 window controls. The app is signed locally and still needs
a Python environment for Harness UI.

Use `A13N_GO_PROFILE=/path/to/profile` to select an explicit profile. Use
`A13N_HUI_PYTHON=/path/to/python` to provide an existing Python environment;
otherwise the Gradle task provisions Python 3.13 and
`a13n-harness-ui>=0.63,<0.65`. `A13N_HUI_COMMAND` can override the executable
prefix when the local runtime is provided by a packaged launcher.

## Releases

Publish a GitHub Release with a tag such as `v0.1.0` or `v0.2.0-rc.1`.
The Android workflow signs and attaches the ARM64 APK. Gradle strips the
lowercase `v` for the version name and orders version codes by major, minor,
patch, then stage (alpha, beta, rc, final).

Use major 0–209, minor and patch 0–99, and optional suffixes `-alpha.N`,
`-beta.N` or `-rc.N` with N from 1 to 99. Omit leading zeros.
To reproduce the version locally, run `RELEASE_TAG=v0.1.0 ./gradlew :app:assembleRelease`.
Builds without `RELEASE_TAG` use version name `dev` and code 1.
