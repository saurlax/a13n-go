# a13n Go App Plugin

The Android package installs one [Harness UI App Plugin](https://github.com/converge-ai-labs/agent-foundation/blob/main/spec/a13n-harness-ui/15-app-plugins.md)
with ID `a13n-go`. The plugin provides Android capabilities and owns module registration and local transport.
Each module owns its tools, attachment rules, native permissions and session
lifetime. Adding a module does not extend another module's authority.

| Module | Contract | Owner of user authorization |
| --- | --- | --- |
| `live_mobile` | [Live Mobile](live-mobile.md) | Android accessibility service and per-session microphone and screen sharing consent |

The APK supplies the manifest and Python modules to the local HUI process.
Changes take effect on runtime restart. Disabling the App or its Harness
contribution removes its tools from new runs. The host owns attachment capture
and continuation compatibility.

The plugin also exposes an owner-only Mobile page through HUI.
Its WebSocket carries model input and session events. The Python backend uses the native bridge for tool calls and a dedicated
voice connection.

## Local transport

The HUI plugin connects directly to the native host using an abstract Unix
socket. Each request carries the module, operation, run identity and arguments.
The bridge accepts only the app UID and the HUI process launched for this
runtime. It exposes no HTTP listener or JavaScript interface. The bridge and
pending requests expire with their runtime.

tawcroot runs under the Android app UID. Process checks narrow direct access, but trusted
code inside HUI and other same-UID code are not isolated security principals.
Native consent remains necessary. Tool results can enter HUI history and be
sent to the selected model provider. Modules must define what they disclose.
