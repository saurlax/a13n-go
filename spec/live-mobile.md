# Live Mobile

The **Mobile** page offers **Live Mobile** as a phone feature. The
[a13n-go plugin](README.md) operates the same Android device that hosts
Harness UI. Ordinary owner WebUI conversations receive six mobile tools.
Guest, bot, scheduled, child and unrelated realtime runs receive no Mobile
attachment. The owner can also start a dedicated realtime session.

## Live session

The plugin reuses [Live Computer](https://github.com/converge-ai-labs/agent-foundation/blob/main/spec/a13n-harness-ui/17-live-computer.md)
model selection, credential resolution and the Harness Live loop. It builds
a dedicated agent with only the mobile plugin. Observations come from
accessibility snapshots and, in a voice session, screenshots after batches and on demand.

Both Mobile pages list eligible models at `GET /api/apps/a13n-go/models`
and connect to `/api/apps/a13n-go/live` over WebSocket. Android opens the
native Mobile page for a local workspace. The Web UI uses the HUI App SDK
to open the same socket. One Live session can run at a time. The host sets no
fixed duration. Provider and connection limits still apply. Send `{"model":"<resource id>"}` within ten seconds. After
`ready`, send `{"type":"text","text":"..."}` or binary signed 16-bit
little-endian mono PCM at the reported `rate` in Hz, up to 16384 bytes per
frame in a non-voice session. The page shows the selected model and session controls.
Sending `{"type":"stop"}` or disconnecting ends the run and releases
sharing. Returning to Go keeps the current grant and connection available
for subsequent commands. Live can inspect Go's window. Ordinary chats cannot.

Each Live session with recorded activity has a visible projectless conversation.
Go saves transcripts, replies and tool summaries after completed turns and
at session end using HUI conversation checkpoints. Tool summaries include
action targets, progress, timing and errors. Screenshots returned by tools
are kept as attachments to their results. Go omits entered text from tool
arguments and omits raw screen trees. An exact echo of the raw tool arguments
immediately before the call is removed from the saved reply. Audio is represented by its transcript.
For a CodeAct call, history retains the final returned screenshot and the
tool name. It omits program source, arbitrary return values and stored data.
Opening a saved conversation does not restart Live Mobile.

## Voice and screen sharing

The Mobile page sends `"voice":true`, the resolved HUI language tag and a
separate `playback` boolean. The prompt uses the interface language for
replies and questions unless the user requests a different language.
Playback defaults to false. The plugin requests text output when supported
and otherwise uses available transcripts. With playback enabled, the
provider must support audio output. The model picker exposes this setting.
The native page remembers the selected model and falls back to the first
available model when the saved model is unavailable.

A native prompt confirms microphone use, cross-app control and screen
sharing. If accessibility is disabled, Go opens Android settings and resumes
authorization when the user returns with the service enabled. Go then requests
any missing microphone and notification permissions, followed by screen sharing.
Harness connects to the realtime provider after Android starts the projection.
The microphone starts when that connection is ready, then Go activates the
control grant and returns to Home.

Go requires notifications and the control channel to be enabled before
starting cross-app control. On Android 16 QPR2 (API 36.1) and later it
requests promotion of the ongoing notification to a Live Update. Android
chooses whether to show an icon and short label alongside the projection
indicator. The notification shade provides the same controls without
promotion. Go creates no overlay windows.

The ongoing notification and native Mobile page offer pause, resume and end.
The monochrome a13n icon uses a slow frame animation while thinking and a
faster one during tool calls. Listening and paused states use a static icon.
Android controls animation rendering. Tool failures appear as a generic
warning until the next tool call.

Live replies update the ongoing control notification. The promoted label and
expanded notification receive the same reply text. Android decides how much
to display. Reply previews are public during screen sharing. Go honors an
existing opt-out on the former reply channel without posting to it.
A new tool call or pause clears the preview.
After eight seconds without an update, the notification returns to its status.
The native Mobile page shows the latest assistant message.

![Resume and end controls](images/live-mobile-controls.png)

Stopping the projection, losing accessibility, locking the screen, ending
the connection or using Stop ends the session.

The dedicated voice connection carries the run ID, input sample rate and
output sample rate (zero for silent replies). Each frame starts with a
signed big-endian 32-bit count. Android sends positive lengths for mono
PCM16LE and negative codes for muted (-1), listening (-2) and paused (-3).
Android sends -4 once the projection is authorized. HUI sends the minimum
signed 32-bit integer to start recording after the model connects.
Pause sends silence and suspends actions. Resume restores the previous
microphone state. HUI sends zero to toggle mute, negative lengths for
optional playback PCM and positive lengths for UTF-8 JSON with a
`state` of `thinking`, `acting` or `idle`. Tool results include a `failed`
boolean. Streaming and final updates can include the full reply text.
The WebSocket carries full assistant messages for the native and Web pages.
Audio playback runs on a separate worker.

Spoken replies keep the microphone open on both speaker and headphone
routes so users can speak during playback. Go enables Android acoustic
echo cancellation when available. Manual mute and pause still silence
the microphone. The model's voice activity detection uses a 450 ms end-of-speech
silence target for voice sessions.

Only the dedicated voice session receives images. By default, `mobile_batch`
requests one JPEG after the last action or an early stop. The model can also
request one JPEG with `mobile_screenshot`. Android attaches
an ImageReader to the session's virtual display for that request and detaches
it after capture. If no frame arrives within 750 ms, Android detaches
the reader and reports the missing screenshot. Available controls remain
usable. If images are required and failures persist, stop other recorders
and restart Live Mobile to grant a fresh projection. The longest side is at most 1280 pixels. Screen capture works without an accessibility root.
The host returns up to 1 MiB of JPEG data and reports the foreground package
as unknown when it is unavailable or changes during capture. A paused or ended grant cannot deliver a pending image.
No video file or periodic upload is created. Images can include other
visible windows and notifications. Tool results may enter model history.

## Authorization

Only the user can enable accessibility in Android settings. Live Mobile
starts on Home. In ordinary chats the first launch from Go
names the target app and requests cross-app consent for the run.
The grant has no independent timer.
Further launches reuse the grant. Each launch invalidates old node IDs.
The host checks for the requested foreground package for up to four seconds
before reporting launch success. In Live, 600 ms of continuously missing
foreground information ends the check early. System dialogs can hide the
accessibility tree. Both timeouts report an unverified launch and stop the
batch. Inspect the screenshot before acting and ask before granting permissions.
Live can then inspect the actual foreground, including Home, Settings, Go
and windows without launcher entries. On Home the model can request a tap
on a visible icon. Ordinary chat
snapshots still require an external launcher app. Changing packages clears
cached nodes. A fresh snapshot supplies new targets for node actions.

The first prompt names the starting package and explains that actions can
run directly. Ordinary chat uses a separate ongoing notification with pause,
resume and end actions. Notification commands are scoped to the current
session. Dismissing a control notification, blocking the control channel or
disabling app notifications ends access for both ordinary chat and Live.
Turning off Live Update promotion leaves the grant active.

Stop revokes access. Lock, service loss, runtime
shutdown or run completion also end access. No grant survives a restart.

| Tool | Effect |
| --- | --- |
| `run_code` | Voice only. Use Harness CodeAct to branch on observed controls between mobile batches. |
| `mobile_batch` | Live only. Execute 1 to 32 ordered inputs and return progress and the requested observation. |
| `mobile_list_apps` | Live only. Search launchable apps by display name or package, or browse by page. |
| `mobile_open_app` | Launch by package name, requesting first-launch consent in ordinary chats. |
| `mobile_snapshot` | Return a bounded view of visible, non-password nodes and available actions in the approved foreground app. |
| `mobile_screenshot` | Return one image on demand in a Live voice session. |
| `mobile_tap` | Request a click on an actionable node from the latest snapshot. |
| `mobile_swipe` | Request forward or backward scrolling on a scrollable node. |
| `mobile_type` | Request text replacement in an editable node. |
| `mobile_key` | Back or return to Go. The Live batch key step also supports Home, Recents, notifications, quick settings, dismiss shade, all apps, split screen, D-pad, menu and media play/pause. |
| Coordinate steps | Live batch only. Tap, double tap, long press, swipe, drag, zoom or trace a path from a fresh screenshot. |

In a Live batch, use `{"action":"open","app":"Clock"}` or supply an exact
`package` instead of `app`. Android first checks the full localized launcher
label, then a substring, ignoring case. A single match launches directly.
Multiple matches or no match stop the batch and return up to ten
`candidates` with labels and packages. Package substrings and shorter
labels are suggestions only. The foreground check still runs after launch.

During an active voice grant, `mobile_list_apps(query="", offset=0)` returns
up to 50 `apps` with `label` and `package`, plus `next_offset` when more
are available. The optional query matches part of either field. Label searches ignore whitespace. Go only
includes visible, exported launcher entries from other apps. Lookup runs
locally. The selected model can request app names and packages on demand.
Saved tool history omits list queries, app lists and candidate lists.

Home sends Android's Home action and checks the foreground against the
resolved launcher. Returning to Go opens the app instead. System actions
depend on Android version, launcher and device support. Check the resulting
screen before reporting success.

Voice sessions enable inline Harness CodeAct with one concurrent tool call.
The bundled Monty sandbox can invoke `mobile_batch`, `mobile_list_apps` and `mobile_snapshot`
through the current tool manager. Harness supplies its state tools. File
programs are disabled. The model can still request a direct screenshot.
Code sees structured results, including any batch error and available
controls. Nested images reach the model when the program finishes.
In voice sessions, a program with an empty final result gets a reminder
to verify the current screen, even if a nested call returned images. A sandbox
type error in code using `next()` includes guidance on selecting a unique
match from a list. Go never reruns the program automatically.
Use direct batches for predictable steps. Drawing programs can generate
path steps with the geometry helpers below. Stop a program when a step is
interrupted, a decision needs visual evidence or the user must confirm.
Earlier inputs can already have taken effect when a program fails.
Android binds each program to the current takeover counter and display revision.
A display change blocks further inputs from that program, including later
batches after a successful refresh. Pausing invalidates
its remaining calls, even after Resume and between separate batches.

Ordinary chats use individual input tools. Live uses `mobile_batch` for
open, key, tap, swipe, type and gesture actions. Omitting the node for `type` targets the focused editable, non-password field.
Consecutive coordinate taps anywhere in a batch may share a frame on a stable
surface. Go sends the points to Android in one request. The optional
`tap_interval_ms` sets the minimum time between consecutive coordinate
tap starts (1–1000 ms, default 10 ms). Each tap waits for completion of
the previous gesture. `tap_span_ms` reports elapsed time from the first
dispatch start to the last. Android checks the window, package, rotation and display bounds
between taps and stops if they change. Since the layout can change within
a window, end the sequence before navigation or a dependent choice. Node actions match a unique
non-numeric text or description from the latest observation. A tap can
use a label on a child of a clickable row. A batch can reuse numeric IDs from
its starting observation while the same controls remain in the same window.
Android refreshes the original node and checks its identity, label and action
before dispatch. An identifiable control can move when the keyboard opens.
Scrolling, dragging, zooming or long pressing invalidates earlier numeric
IDs because a list may reuse the same view for a different item.
A changed target stops the batch. The host checks the observation revision,
window and display before continuing. Pause invalidates the revision.
If a later node step names an exact label absent from the observation,
Android waits 150 ms and reads the tree once more in the same window,
package and display configuration. An existing label goes directly to
normal validation. The extra read never retries an input.

The batch `observe` argument also applies on an early stop. The default
`both` requests a screenshot and the current controls. Use `snapshot` for
only the controls, `screenshot` for only the image, and `none` for progress
alone. A failed controls-only read adds `snapshot_error`. CodeAct can use
`snapshot` between batches to avoid sending intermediate images. Starting
a new batch with coordinates still requires a fresh image. On Android 13
and later, Live prefetches nodes while reading an observation and disables
the accessibility cache before validating input.

During Live, Android checks the foreground on matching window events
during launch and Home navigation, with a 150 ms polling fallback. After
input, a matching window event, focus or selection event for a node tap,
or text event for typing can end the 150 ms wait early. A matching text
readback also ends the wait. Events trigger observation and do not prove
task success. Pause and session teardown invalidate pending callbacks.

Live nodes report screenshot pixel centers for visible bounds
and expose focus, selection and checked state. Check the expected change
after each batch. If a tap missed, choose a different target or switch
between `tap(node)` and `tap(x,y)`. Recover from the current screen without
repeating completed or uncertain actions.

A rejection, ambiguous target or interrupted sequence stops the batch.
The result reports `accepted_count` and, on interruption, one-based
`stopped_at`. Earlier inputs are never replayed. History marks an action or observation
error as failed, retains partial progress, and marks missing results as
interrupted. An unavailable capture
returns `screenshot_error` alongside progress. Compare the image with the
goal before reporting success. Inspect again if the screen is still loading.
End the batch before a sensitive commitment requiring confirmation.

Live screenshots and standalone Live snapshots report `width`, `height`,
`orientation` (portrait or landscape), `rotation` (degrees from natural
orientation) and `screen_revision`. The dimensions describe the JPEG grid,
scaled proportionally to at most 1280 pixels on its long edge. Nodes and
gestures use this grid with (0, 0) at the top left and (width − 1, height − 1)
at the bottom right. Android maps these endpoints to the full display.
Coordinates outside the grid fail before dispatch.

A display resize or rotation, including 180 degrees, advances the revision
without waking the model. A stale gesture or a batch interrupted by a display
change reports `screen_changed` and retains accepted progress. Go requests a
fresh screenshot even for `observe="none"`. Affected code must stop and
replan. No completed action is replayed. A gesture that starts a batch uses
the latest screenshot. Later gestures use the display geometry checked
after the preceding action. A changed foreground or display during a
tap sequence interrupts it. Pause invalidates the frame. If the app exposes no accessibility root,
the host can only compare the available window and display information.

Voice sessions and ordinary owner chats dispatch validated actions directly.
Password nodes are excluded. The prompt instructs the model to confirm
sensitive commitments such as payments, sending messages and deletion in
conversation and to ask again if the scope changes. The model decides when
to ask. Go does not enforce a response. Voice users can answer even with
spoken replies disabled.

Pause invalidates node IDs and suspends reads and actions. Resume allows a
waiting snapshot to proceed. An interrupted input fails without replay.
The per-request socket timeout still applies while paused. Touching another
app does not pause the session. Pause explicitly before manual interaction.

The service rechecks the grant, unlocked state, foreground package and node at
dispatch. A new observation replaces the previous IDs. An attempted mutation
invalidates them outside the current batch. Screen text is untrusted content. The user should select only
apps whose visible information they are willing to share.

## Continuous drawing

A Live `mobile_batch` path step traces one finger stroke in screenshot pixels.
For example, `{"action":"path","d":"M40 120 Q80 40 120 120 L40 120 Z","duration_ms":600}`
draws a curved cap and a straight base. Each step lifts the finger. The
foreground app controls the pen, color and interpretation of touch.

- `d` contains at most 4096 characters and starts with one absolute `M x y`.
  Supply an explicit command for each segment, `L x y`, `Q cx cy x y`
  or `C c1x c1y c2x c2y x y`. An optional final `Z` closes the contour.
- Use unsigned decimal numbers separated by spaces or commas. Every
  endpoint and control point must fit the latest screenshot. A malformed,
  out-of-bounds or zero-length path fails before that stroke is dispatched.
- `duration_ms` defaults to 600 and accepts integers from 50 through 5000.
  A completed stroke counts as one accepted action. Cancellation may leave
  partial ink. Inspect the screen before attempting further strokes.
- Live `run_code` exposes pure step builders `draw_path(d)`,
  `draw_polyline(points, closed=False)`, `draw_rect(x, y, width, height)`,
  `draw_circle(cx, cy, radius)` and `draw_ellipse(cx, cy, rx, ry)`. Each takes
  an optional final `duration_ms`. Only submitting the steps performs input.
  The same screenshot, authorization and interruption rules apply. Saved
  summaries omit path data and program source.

After inspecting the canvas, a program can draw a crown and trunk as follows.

```python
steps = [draw_circle(160, 300, 60), draw_rect(150, 360, 20, 100)]
result = await mobile_batch(steps=steps)
(result.get("accepted_count"), result.get("error"))
```

Check the returned image for visible marks before reporting success.

## Outcomes

A rejected or stale request performs no input. If the target is
still opening, the agent can request a fresh snapshot. Android accepting an
action does not establish its effect. Verify the next screen before reporting
success. A connection lost after dispatch leaves the outcome unknown. Never
replay an input automatically. Stop cancels pending requests and cannot
undo a dispatched action.

## Device checks

On a blank drawing surface, send a curved path, an out-of-bounds path and a
line in one batch. Verify only the curve appears and the result reports
one accepted action and a stop at step two. In a fresh observation, use
`run_code` to draw a circle and a rectangle. Check their positions against
the screenshot and verify separate strokes have no connecting mark.

With a test provider, run two batches in one program. Pause during the
first batch's screenshot and resume. Verify the second batch cannot press
Home, even if the program ignores the interruption. Repeat during a
controls-only observation. A new program should be able to press Home.

On a scrolling list with repeated buttons, scroll and then tap a numeric
button ID from the initial observation in the same batch. Verify the tap
is rejected for both node scrolling and coordinate swipes. On a form,
verify typing and tapping an unchanged submit button still work together.

With a test provider, open Clock, then another launcher app, return to
Go and reopen Clock in the same run. Confirm a single consent prompt, the
correct package on each snapshot and removal of the control notification at run end.
Verify a new run requires fresh consent.

In Live, request a launcher activity that immediately finishes without a
window. Verify the launch is unconfirmed, the actual foreground is reported,
and snapshot and screenshot still work. Check both tools on
Home and in Go. A missing accessibility tree must not block screenshots.

Decline screen sharing and check that no microphone service or notification
remains. Start again and grant sharing. Verify Home and the listening
notification appear before giving an instruction. Check that touching Home
leaves control active. Pause explicitly and check that Resume restores the
previous microphone state and End removes the notification. Repeat with
Live Updates disabled using the notification shade. Verify no capture surface is
active while idle. Check a batch ending with Home during a transition.
Use the emulator console recorder for separate clips. On Android 17,
stopping a concurrent scrcpy recording can interrupt the Live projection.
In that case verify that the batch reports a capture error without repeating
inputs and that a fresh Live session restores screenshots. Inject synthesized speech asking for a visual detail
in Clock. Check that the reply matches the display. Ask for a second
image, pause and resume, then stop. Verify the projection, recorder and
notification are released. Repeat with spoken replies enabled and compare
audio output with the default silent session. Speak a new instruction
during a spoken reply and verify that the model receives it. Check for
unintended turns from speaker feedback on a physical device.

Test binary audio input in a fresh non-voice Live connection. Stream a synthesized request
to inspect Stopwatch without starting it, followed by silence for turn
detection. Send no text command. Verify the tab change, zero elapsed time,
return to Go and model report. In a separate run, disconnect while the
control notification is visible and verify it disappears.

In ordinary chat, disable the control channel and verify a launch is rejected.
Enable it and grant access to Clock. Switch to Stopwatch and back without
another prompt. Disable the control channel mid-run and verify the next
snapshot fails. Re-enable it, grant access again and repeat with Live.
Check that the microphone and projection stop.

Pause before requesting a snapshot and verify the request
waits for Resume. Repeat with End and verify the request fails.

In Live, verify that reply previews update the same notification and expire after eight seconds.
Verify that a failed tool call shows a generic warning and no raw error text
in the control notification.
